package moe.yumeyuka.yumehub.feature.markdown

import android.content.Context
import android.util.LruCache
import androidx.compose.ui.unit.IntSize
import com.github.panpf.sketch.SingletonSketch
import com.github.panpf.sketch.request.ImageResult
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.yumeyuka.markdown.compose.NativeHtmlImageCandidate
import moe.yumeyuka.markdown.compose.collectNativeHtmlImageCandidates
import moe.yumeyuka.markdown.core.HtmlDocument
import moe.yumeyuka.markdown.core.resolveSvgIntrinsicDimensions
import okhttp3.OkHttpClient

internal object NativeMarkdownImageMetaCache {
    // Charge at least 32 KiB per entry to retain the 256-entry upper bound for small images.
    private val sources =
        object : LruCache<String, NativeMarkdownImageSource>(8 * 1024 * 1024) {
            override fun sizeOf(key: String, value: NativeMarkdownImageSource): Int {
                val doc = (value as? NativeMarkdownImageSource.Svg)?.document ?: return 32 * 1024
                val poster = if (doc.rasterMarkup === doc.markup) 0 else doc.rasterMarkup.length * 2
                val grid = doc.rectAnimation?.rects?.sumOf { 128 + it.frames.size * 48 } ?: 0
                return maxOf(
                    32 * 1024,
                    doc.markup.length * 2 + poster + grid + (doc.timeline?.estimatedBytes ?: 0),
                )
            }
        }
    private val resolvedUrls = LruCache<String, String>(256)
    private val bitmapSizes = LruCache<String, IntSize>(512)

    fun remoteSourceKey(namespace: String, url: String): String = "remote:$namespace:$url"

    fun inlineSourceKey(namespace: String, svgMarkup: String): String =
        "inline:$namespace:${svgContentHash(svgMarkup)}"

    fun getSource(key: String): NativeMarkdownImageSource? = sources.get(key)

    fun putSource(key: String, source: NativeMarkdownImageSource) {
        if (
            source is NativeMarkdownImageSource.Svg || source === NativeMarkdownImageSource.Bitmap
        ) {
            sources.put(key, source)
        }
    }

    fun getResolvedUrl(namespace: String, primaryUrl: String): String? =
        resolvedUrls.get(remoteSourceKey(namespace, primaryUrl))

    fun putResolvedUrl(namespace: String, primaryUrl: String, resolvedUrl: String) {
        if (resolvedUrl != primaryUrl) {
            resolvedUrls.put(remoteSourceKey(namespace, primaryUrl), resolvedUrl)
        }
    }

    fun getBitmapSize(namespace: String, url: String): IntSize? = bitmapSizes.get("$namespace:$url")

    fun putBitmapSize(namespace: String, url: String, size: IntSize) {
        if (size.width > 0 && size.height > 0) bitmapSizes.put("$namespace:$url", size)
    }

    /** 供排版层在首帧同步读取已知固有尺寸，消除 0px → 实际高度的二次排位跳动。 */
    fun peekIntrinsicSize(namespace: String, url: String): IntSize? {
        fun peekDirect(target: String): IntSize? {
            getBitmapSize(namespace, target)?.let {
                return it
            }
            val cachedSource = getSource(remoteSourceKey(namespace, target))
            if (cachedSource is NativeMarkdownImageSource.Svg) {
                return resolveSvgIntrinsicDimensions(cachedSource.document)?.let { (w, h) ->
                    IntSize(svgBoundarySize(w), svgBoundarySize(h))
                }
            }
            return null
        }
        peekDirect(url)?.let {
            return it
        }
        val resolved = resolvedUrls.get(remoteSourceKey(namespace, url)) ?: return null
        return peekDirect(resolved)
    }
}

private class InFlightImageProbe(val deferred: Deferred<NativeMarkdownImageSource>) {
    val waiters = AtomicInteger(0)
}

/** 单飞探测协调器：并发的预取任务与正文节点共享同一次网络请求；全部等待者取消时取消底层调用。 */
internal object NativeMarkdownImageCoordinator {
    private val probeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = ConcurrentHashMap<String, InFlightImageProbe>()

    suspend fun resolveRemoteSource(
        client: OkHttpClient,
        namespace: String,
        primaryUrl: String,
        fallbackUrl: String? = null,
    ): NativeMarkdownImageSource {
        val primaryKey = NativeMarkdownImageMetaCache.remoteSourceKey(namespace, primaryUrl)
        NativeMarkdownImageMetaCache.getSource(primaryKey)?.let {
            return it
        }
        val resolved =
            awaitSingleFlight(primaryKey) {
                if (nativeMarkdownHttpsUri(primaryUrl) == null) {
                    NativeMarkdownImageSource.Failed
                } else {
                    val primaryResult = probeNativeMarkdownImageSource(client, primaryUrl)
                    if (primaryResult !== NativeMarkdownImageSource.Failed) {
                        NativeMarkdownImageMetaCache.putSource(primaryKey, primaryResult)
                        primaryResult
                    } else {
                        val fallback = fallbackUrl?.takeIf {
                            it != primaryUrl && nativeMarkdownHttpsUri(it) != null
                        }
                        if (fallback != null) {
                            val fallbackKey =
                                NativeMarkdownImageMetaCache.remoteSourceKey(namespace, fallback)
                            val fallbackResult =
                                NativeMarkdownImageMetaCache.getSource(fallbackKey)
                                    ?: probeNativeMarkdownImageSource(client, fallback)
                            if (fallbackResult !== NativeMarkdownImageSource.Failed) {
                                NativeMarkdownImageMetaCache.putSource(fallbackKey, fallbackResult)
                                NativeMarkdownImageMetaCache.putSource(primaryKey, fallbackResult)
                                NativeMarkdownImageMetaCache.putResolvedUrl(
                                    namespace,
                                    primaryUrl,
                                    fallback,
                                )
                            }
                            fallbackResult
                        } else {
                            NativeMarkdownImageSource.Failed
                        }
                    }
                }
            }
        return resolved
    }

    private suspend fun awaitSingleFlight(
        key: String,
        loader: suspend () -> NativeMarkdownImageSource,
    ): NativeMarkdownImageSource {
        while (true) {
            val existing = inFlight[key]
            val entry =
                if (existing != null) {
                    existing
                } else {
                    val created =
                        InFlightImageProbe(
                            probeScope.async(start = CoroutineStart.LAZY) {
                                try {
                                    loader()
                                } finally {
                                    inFlight.remove(key)
                                }
                            },
                        )
                    val winner = inFlight.putIfAbsent(key, created)
                    if (winner != null) {
                        created.deferred.cancel()
                        winner
                    } else {
                        created
                    }
                }
            if (entry.waiters.incrementAndGet() <= 0) {
                // 极小竞态窗口内该条目刚被取消，重试获取新条目。
                inFlight.remove(key, entry)
                continue
            }
            if (entry.deferred.isCancelled) {
                entry.waiters.decrementAndGet()
                inFlight.remove(key, entry)
                continue
            }
            var released = false
            return try {
                entry.deferred.await()
            } catch (cancelled: CancellationException) {
                released = true
                if (entry.waiters.decrementAndGet() == 0 && !entry.deferred.isCompleted) {
                    inFlight.remove(key, entry)
                    entry.deferred.cancel()
                }
                throw cancelled
            } finally {
                if (!released) entry.waiters.decrementAndGet()
            }
        }
    }
}

private const val InitialImagePrefetchCount = 8
private const val BackgroundImagePrefetchCount = 24
private const val InitialImageWaitTimeoutMs = 350L
private const val PriorityPrefetchConcurrency = 6
private const val BackgroundPrefetchConcurrency = 3

/** 预取首屏关键图片并等待有限时间，确保正文首帧已有固有尺寸与内存缓存， 避免正文先按 0px/16dp 排版再被异步图片顶开重组；超时后不取消进行中的下载，立即放行正文显示。 */
internal suspend fun prefetchInitialMarkdownImages(
    context: Context,
    client: OkHttpClient,
    cacheNamespace: String,
    document: HtmlDocument,
    dark: Boolean,
    density: Float,
    viewportWidthCssPx: Float,
    backgroundScope: CoroutineScope,
) {
    val candidates =
        collectNativeHtmlImageCandidates(document, dark, density, viewportWidthCssPx)
            .take(InitialImagePrefetchCount)
    if (candidates.isEmpty()) return
    val appContext = context.applicationContext
    val semaphore = Semaphore(PriorityPrefetchConcurrency)
    val jobs = candidates.map { candidate ->
        backgroundScope.launch(Dispatchers.IO) {
            semaphore.withPermit {
                prefetchOneMarkdownImage(appContext, client, cacheNamespace, candidate, density)
            }
        }
    }
    withTimeoutOrNull(InitialImageWaitTimeoutMs) { jobs.joinAll() }
}

/** 后台预取文档中其余图片，滑动浏览长 README 时直接命中尺寸与解码缓存。 */
internal suspend fun prefetchRemainingMarkdownImages(
    context: Context,
    client: OkHttpClient,
    cacheNamespace: String,
    document: HtmlDocument,
    dark: Boolean,
    density: Float,
    viewportWidthCssPx: Float,
) =
    withContext(Dispatchers.IO) {
        val candidates =
            collectNativeHtmlImageCandidates(document, dark, density, viewportWidthCssPx)
                .take(InitialImagePrefetchCount + BackgroundImagePrefetchCount)
        if (candidates.isEmpty()) return@withContext
        val appContext = context.applicationContext
        val semaphore = Semaphore(BackgroundPrefetchConcurrency)
        val jobs = candidates.map { candidate ->
            launch {
                semaphore.withPermit {
                    prefetchOneMarkdownImage(
                        appContext,
                        client,
                        cacheNamespace,
                        candidate,
                        density,
                    )
                }
            }
        }
        jobs.joinAll()
    }

private suspend fun prefetchOneMarkdownImage(
    appContext: Context,
    client: OkHttpClient,
    cacheNamespace: String,
    candidate: NativeHtmlImageCandidate,
    density: Float,
) {
    val primaryUrl = candidate.url.takeIf { nativeMarkdownHttpsUri(it) != null } ?: return
    val fallbackUrl = candidate.fallbackUrl?.takeIf { nativeMarkdownHttpsUri(it) != null }
    val source =
        try {
            NativeMarkdownImageCoordinator.resolveRemoteSource(
                client,
                cacheNamespace,
                primaryUrl,
                fallbackUrl,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return
        }
    when (source) {
        is NativeMarkdownImageSource.Svg -> {
            if (source.document.typing == null && source.document.rectAnimation == null) {
                val dimensions = resolveSvgIntrinsicDimensions(source.document) ?: return
                val pixels =
                    svgPixelSize(
                        dimensions.first,
                        dimensions.second,
                        density,
                        appContext.resources.displayMetrics.widthPixels,
                    )
                SvgBitmapCache.load(source, pixels)
                source.document.timeline?.scene?.let { scene ->
                    SvgBitmapCache.background(source.contentHash, scene.background, pixels)
                }
            }
        }
        NativeMarkdownImageSource.Bitmap -> {
            val resolvedUrl =
                NativeMarkdownImageMetaCache.getResolvedUrl(cacheNamespace, primaryUrl)
                    ?: primaryUrl
            if (NativeMarkdownImageMetaCache.getBitmapSize(cacheNamespace, resolvedUrl) != null) {
                return
            }
            val sketch = SingletonSketch.get(appContext)
            val result =
                sketch.execute(nativeMarkdownImageRequest(appContext, resolvedUrl, cacheNamespace))
            when (result) {
                is ImageResult.Success -> {
                    val size = IntSize(result.imageInfo.width, result.imageInfo.height)
                    NativeMarkdownImageMetaCache.putBitmapSize(cacheNamespace, resolvedUrl, size)
                    if (resolvedUrl != primaryUrl) {
                        NativeMarkdownImageMetaCache.putBitmapSize(cacheNamespace, primaryUrl, size)
                    }
                }
                is ImageResult.Error -> {
                    if (
                        resolvedUrl == primaryUrl &&
                            fallbackUrl != null &&
                            fallbackUrl != primaryUrl
                    ) {
                        val retryResult =
                            sketch.execute(
                                nativeMarkdownImageRequest(appContext, fallbackUrl, cacheNamespace),
                            )
                        if (retryResult is ImageResult.Success) {
                            val size =
                                IntSize(retryResult.imageInfo.width, retryResult.imageInfo.height)
                            NativeMarkdownImageMetaCache.putResolvedUrl(
                                cacheNamespace,
                                primaryUrl,
                                fallbackUrl,
                            )
                            NativeMarkdownImageMetaCache.putBitmapSize(
                                cacheNamespace,
                                fallbackUrl,
                                size,
                            )
                            NativeMarkdownImageMetaCache.putBitmapSize(
                                cacheNamespace,
                                primaryUrl,
                                size,
                            )
                        }
                    }
                }
            }
        }
        NativeMarkdownImageSource.Loading,
        NativeMarkdownImageSource.Failed -> Unit
    }
}
