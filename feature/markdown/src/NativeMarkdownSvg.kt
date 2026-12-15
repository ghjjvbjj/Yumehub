package moe.yumeyuka.yumehub.feature.markdown

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.hashsequence.coilresvg.SvgRenderer
import io.github.neoruaa.glasmio.core.GlasmioTheme
import java.nio.ByteBuffer
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import moe.yumeyuka.markdown.compose.NativeHtmlImageRequest
import moe.yumeyuka.markdown.compose.NativeSvgMotion
import moe.yumeyuka.markdown.compose.NativeSvgRectAnimation
import moe.yumeyuka.markdown.compose.NativeSvgScene
import moe.yumeyuka.markdown.compose.NativeSvgTyping
import moe.yumeyuka.markdown.core.SvgTimeline
import moe.yumeyuka.markdown.core.resolveSvgIntrinsicDimensions
import moe.yumeyuka.yumehub.locale.LocalAppStrings

internal object SvgBitmapCache {
    private val bitmaps =
        object : LruCache<String, ImageBitmap>(20 * 1024 * 1024) {
            override fun sizeOf(key: String, value: ImageBitmap): Int =
                value.width * value.height * 4
        }

    fun get(key: String): ImageBitmap? = bitmaps.get(key)

    // Prefetch and display may request the same bitmap concurrently. Bound peak native memory
    // and recheck the LRU after acquiring a stripe. No per-document jobs survive cancellation.
    private val renders = Semaphore(2)
    private val locks = Array(32) { Mutex() }

    suspend fun load(source: NativeMarkdownImageSource.Svg, pixels: SvgPixelSize): ImageBitmap? {
        return load(
            svgCacheKeyFromHash(source.contentHash, pixels),
            source.document.rasterMarkup,
            pixels,
        )
    }

    suspend fun background(hash: String, markup: String, pixels: SvgPixelSize) =
        load("bg:" + svgCacheKeyFromHash(hash, pixels), markup, pixels)

    private suspend fun load(key: String, markup: String, pixels: SvgPixelSize): ImageBitmap? {
        get(key)?.let {
            return it
        }
        return locks[key.hashCode() and locks.lastIndex].withLock {
            get(key)
                ?: renders.withPermit {
                    withContext(Dispatchers.Default) {
                        render(markup, pixels)?.also {
                            it.prepareToDraw()
                            bitmaps.put(key, it)
                        }
                    }
                }
        }
    }

    suspend fun frame(timeline: SvgTimeline, elapsed: Long, pixels: SvgPixelSize): ImageBitmap? =
        renders.withPermit {
            withContext(Dispatchers.Default) { render(timeline.markupAt(elapsed), pixels) }
        }

    private fun render(markup: String, pixels: SvgPixelSize): ImageBitmap? =
        try {
            SvgRenderer.fromData(markup.toByteArray(Charsets.UTF_8)).use { renderer ->
                // render(w,h) scales the parsed tree to exactly these pixels, not by a density
                // factor.
                // resvg loads Android's /system/fonts itself and returns premultiplied RGBA bytes.
                val result = renderer.render(pixels.width.toUInt(), pixels.height.toUInt())
                Bitmap.createBitmap(pixels.width, pixels.height, Bitmap.Config.ARGB_8888)
                    .apply {
                        copyPixelsFromBuffer(ByteBuffer.wrap(result.pixels))
                    }
                    .asImageBitmap()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
}

private sealed interface SvgRenderState {
    data object Loading : SvgRenderState

    data object Failed : SvgRenderState

    data class Ready(val bitmap: ImageBitmap) : SvgRenderState
}

@Composable
internal fun NativeMarkdownSvgImage(
    request: NativeHtmlImageRequest,
    modifier: Modifier,
    source: NativeMarkdownImageSource.Svg,
    isCurrentDocument: () -> Boolean,
    mediaActive: () -> Boolean,
) {
    val document = source.document
    if (!isCurrentDocument()) return
    val strings = LocalAppStrings.current
    val currentDocument by rememberUpdatedState(isCurrentDocument)
    val latestRequest by rememberUpdatedState(request)
    val dimensions =
        remember(document, request.width, request.height) {
            resolveSvgIntrinsicDimensions(document)
                ?: run {
                    val width = request.width?.takeIf { it.isFinite() && it > 0f }
                    val height = request.height?.takeIf { it.isFinite() && it > 0f }
                    when {
                        width != null && height != null -> width to height
                        width != null -> width to width
                        height != null -> height to height
                        else -> null
                    }
                }
        }
    if (dimensions == null) {
        LaunchedEffect(document) {
            if (currentDocument()) latestRequest.onError?.invoke(strings.Markdown.ImageLoadFailed)
        }
        SvgFallbackText(request, modifier, strings.Markdown.ImageLoadFailed)
        return
    }
    var intrinsicReported by remember(document) { mutableStateOf(false) }
    if (document.rectAnimation != null || document.typing != null) {
        LaunchedEffect(document) {
            if (currentDocument())
                latestRequest.onIntrinsicSize?.invoke(
                    svgBoundarySize(dimensions.first),
                    svgBoundarySize(dimensions.second),
                )
        }
        document.rectAnimation?.let {
            NativeSvgRectAnimation(it, request.alt, mediaActive(), modifier)
        }
        document.typing?.let { NativeSvgTyping(it, request.alt, mediaActive(), modifier) }
        return
    }
    val density = LocalDensity.current.density
    val windowWidth = LocalWindowInfo.current.containerSize.width
    val pixels =
        remember(dimensions, density, windowWidth) {
            svgPixelSize(dimensions.first, dimensions.second, density, windowWidth)
        }
    val contentHash = source.contentHash
    val cacheKey = remember(contentHash, pixels) { svgCacheKeyFromHash(contentHash, pixels) }
    // A new pixel target must not briefly expose the previous document's bitmap or failure.
    key(cacheKey) {
        val initialRender =
            remember(cacheKey) {
                SvgBitmapCache.get(cacheKey)?.let(SvgRenderState::Ready) ?: SvgRenderState.Loading
            }
        val rendered by
            produceState<SvgRenderState>(initialRender, cacheKey) {
                if (initialRender is SvgRenderState.Ready) {
                    value = initialRender
                    return@produceState
                }
                val bitmap = SvgBitmapCache.load(source, pixels)
                value = bitmap?.let(SvgRenderState::Ready) ?: SvgRenderState.Failed
            }
        LaunchedEffect(rendered) {
            if (!currentDocument()) return@LaunchedEffect
            when (rendered) {
                is SvgRenderState.Ready ->
                    if (!intrinsicReported) {
                        intrinsicReported = true
                        latestRequest.onIntrinsicSize?.invoke(
                            svgBoundarySize(dimensions.first),
                            svgBoundarySize(dimensions.second),
                        )
                    }
                SvgRenderState.Failed ->
                    latestRequest.onError?.invoke(strings.Markdown.ImageLoadFailed)
                SvgRenderState.Loading -> Unit
            }
        }
        when (val image = rendered) {
            is SvgRenderState.Ready -> {
                val motion = document.motion
                val timeline = document.timeline
                if (timeline != null) {
                    TimelineImage(
                        timeline,
                        contentHash,
                        image.bitmap,
                        request.alt,
                        mediaActive(),
                        modifier.aspectRatio(dimensions.first / dimensions.second),
                    )
                } else if (motion == null)
                    Image(
                        image.bitmap,
                        request.alt,
                        modifier.aspectRatio(dimensions.first / dimensions.second),
                        contentScale = ContentScale.Fit,
                    )
                else NativeSvgMotion(image.bitmap, request.alt, motion, mediaActive(), modifier)
            }
            SvgRenderState.Failed ->
                SvgFallbackText(request, modifier, strings.Markdown.ImageLoadFailed)
            SvgRenderState.Loading ->
                Box(modifier.aspectRatio(dimensions.first / dimensions.second))
        }
    }
}

@Composable
private fun SvgFallbackText(request: NativeHtmlImageRequest, modifier: Modifier, failure: String) {
    BasicText(
        request.alt?.takeIf { it.isNotBlank() } ?: failure,
        modifier,
        style = GlasmioTheme.textStyles.footnote,
    )
}

/**
 * Keep one transient frame per visible image. Skip missed ticks and reuse the full-size poster at
 * rest.
 */
@Composable
private fun TimelineImage(
    timeline: SvgTimeline,
    hash: String,
    poster: ImageBitmap,
    alt: String?,
    active: Boolean,
    modifier: Modifier,
) {
    var visible by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var finished by remember { mutableStateOf(false) }
    var vector by remember { mutableStateOf<NativeSvgScene?>(null) }
    LaunchedEffect(active, visible) {
        if (!active || !visible || finished) return@LaunchedEffect
        val w = poster.width.toFloat()
        val h = poster.height.toFloat()
        val target = svgPixelSize(w, h, minOf(1f, 1024f / maxOf(w, h)))
        val scene = timeline.scene
        if (scene != null && vector == null) {
            val prepared = withContext(Dispatchers.Default) { NativeSvgScene.prepare(scene) }
            if (prepared != null) {
                val background =
                    SvgBitmapCache.background(
                        hash,
                        scene.background,
                        SvgPixelSize(poster.width, poster.height),
                    )
                if (background != null) {
                    frame = background
                    vector = prepared
                }
            }
        }
        val start = withFrameMillis { it } - elapsed
        while (elapsed < timeline.durationMillis) {
            if (vector == null) frame = SvgBitmapCache.frame(timeline, elapsed, target) ?: break
            elapsed = withFrameMillis { it } - start
        }
        finished = true
        frame = null
        vector = null
    }
    Image(
        poster,
        alt,
        modifier
            .clipToBounds()
            .onGloballyPositioned { visible = !it.boundsInWindow().isEmpty }
            .drawWithContent {
                val current = frame
                if (current != null) {
                    val scale = minOf(size.width / current.width, size.height / current.height)
                    val w = (current.width * scale).roundToInt()
                    val h = (current.height * scale).roundToInt()
                    drawImage(
                        current,
                        dstOffset =
                            IntOffset(
                                ((size.width - w) / 2).roundToInt(),
                                ((size.height - h) / 2).roundToInt(),
                            ),
                        dstSize = IntSize(w, h),
                    )
                    val commands = vector
                    val box = timeline.scene?.viewport
                    if (commands != null && box != null)
                        drawIntoCanvas { c ->
                            val canvas = c.nativeCanvas
                            val saved = canvas.save()
                            val factor = minOf(size.width / box.width, size.height / box.height)
                            canvas.translate(
                                (size.width - box.width * factor) / 2,
                                (size.height - box.height * factor) / 2,
                            )
                            canvas.scale(factor, factor)
                            canvas.translate(-box.x, -box.y)
                            canvas.clipRect(box.x, box.y, box.x + box.width, box.y + box.height)
                            commands.draw(canvas, elapsed)
                            canvas.restoreToCount(saved)
                        }
                } else if (finished || !active) drawContent()
            },
        contentScale = ContentScale.Fit,
    )
}
