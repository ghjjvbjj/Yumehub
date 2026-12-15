package moe.yumeyuka.yumehub.feature.markdown

import java.io.IOException
import java.util.WeakHashMap
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import moe.yumeyuka.markdown.core.SanitizedSvgDocument
import moe.yumeyuka.markdown.core.SvgResponseKind
import moe.yumeyuka.markdown.core.classifySvgResponse
import moe.yumeyuka.markdown.core.sanitizeSvgDocument
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal sealed interface NativeMarkdownImageSource {
    data object Loading : NativeMarkdownImageSource

    data object Bitmap : NativeMarkdownImageSource

    data object Failed : NativeMarkdownImageSource

    data class Svg(val document: SanitizedSvgDocument) : NativeMarkdownImageSource {
        // Computed once on the parser worker, not for every composition of this image.
        val contentHash = svgContentHash(document.markup)
    }
}

internal fun isKnownBitmapImageUrl(url: String): Boolean {
    val path = url.substringBefore('?').substringBefore('#')
    val dot = path.lastIndexOf('.')
    if (dot >= 0 && dot > path.lastIndexOf('/')) {
        val ext = path.substring(dot + 1).lowercase()
        if (ext == "svg") return false
        if (ext in BitmapExtensions) return true
    }
    val host = nativeMarkdownHttpsUri(url)?.host?.lowercase() ?: return false
    return host in KnownBitmapHosts
}

/**
 * 已知位图地址直接交给 Sketch 单次下载；无后缀或 .svg 地址直接走单次受限 GET， 避免额外 HEAD 往返以及 S3 签名地址（如 user-attachments）对 HEAD
 * 返回 403/405。
 */
internal suspend fun probeNativeMarkdownImageSource(
    client: OkHttpClient,
    url: String,
): NativeMarkdownImageSource {
    if (isKnownBitmapImageUrl(url)) return NativeMarkdownImageSource.Bitmap
    return loadNativeMarkdownImageSource(client, url)
}

private val BitmapExtensions =
    setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "avif", "ico", "apng")
private val KnownBitmapHosts =
    setOf(
        "avatars.githubusercontent.com",
        "user-images.githubusercontent.com",
        "private-user-images.githubusercontent.com",
    )

private val noSslRedirectClients = WeakHashMap<OkHttpClient, OkHttpClient>()

private fun noSslRedirectClient(base: OkHttpClient): OkHttpClient =
    synchronized(noSslRedirectClients) {
        noSslRedirectClients.getOrPut(base) {
            base.newBuilder().followSslRedirects(false).build()
        }
    }

/** The probe owns the same call/body that supplies an SVG; no second SVG request or URL cache. */
internal suspend fun loadNativeMarkdownImageSource(
    client: OkHttpClient,
    url: String,
): NativeMarkdownImageSource {
    val call =
        noSslRedirectClient(client)
            .newCall(
                Request.Builder()
                    .url(url)
                    .header("Accept", "image/svg+xml, image/*;q=0.9, */*;q=0.8")
                    .build(),
            )
    return suspendCancellableCoroutine { continuation ->
        // This remains installed while onResponse reads the bounded body, not just until headers.
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resume(NativeMarkdownImageSource.Failed)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result =
                        try {
                            response.use {
                                if (
                                    !it.isSuccessful ||
                                        nativeMarkdownHttpsUri(it.request.url.toString()) == null
                                ) {
                                    return@use NativeMarkdownImageSource.Failed
                                }
                                val body = it.body
                                val source = body.source()
                                source.request(8192)
                                val prefix =
                                    source.buffer
                                        .snapshot(minOf(source.buffer.size, 8192).toInt())
                                        .utf8()
                                when (
                                    classifySvgResponse(
                                        true,
                                        it.header("Content-Type") ?: body.contentType()?.toString(),
                                        prefix,
                                        body.contentLength(),
                                    )
                                ) {
                                    SvgResponseKind.FAILURE -> NativeMarkdownImageSource.Failed
                                    SvgResponseKind.BITMAP -> NativeMarkdownImageSource.Bitmap
                                    SvgResponseKind.SVG -> {
                                        source.request(1_000_001)
                                        if (source.buffer.size > 1_000_000)
                                            return@use NativeMarkdownImageSource.Failed
                                        val markup =
                                            source.readString(
                                                body.contentType()?.charset(Charsets.UTF_8)
                                                    ?: Charsets.UTF_8,
                                            )
                                        sanitizeSvgDocument(markup)
                                            ?.let(NativeMarkdownImageSource::Svg)
                                            ?: NativeMarkdownImageSource.Failed
                                    }
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: IOException) {
                            NativeMarkdownImageSource.Failed
                        }
                    if (continuation.isActive) continuation.resume(result)
                }
            },
        )
    }
}

internal suspend fun parseNativeMarkdownSvg(source: String): NativeMarkdownImageSource =
    withContext(Dispatchers.Default) {
        sanitizeSvgDocument(source)?.let(NativeMarkdownImageSource::Svg)
            ?: NativeMarkdownImageSource.Failed
    }
