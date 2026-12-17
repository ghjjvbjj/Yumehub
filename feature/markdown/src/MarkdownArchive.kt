package moe.yumeyuka.yumehub.feature.markdown

import android.graphics.BitmapFactory
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import moe.yumeyuka.markdown.compose.NativeHtmlImageCandidate
import moe.yumeyuka.markdown.core.SvgResponseKind
import moe.yumeyuka.markdown.core.classifySvgResponse
import moe.yumeyuka.markdown.core.sanitizeSvgDocument
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal data class ArchivePage(
    val url: String,
    val root: String?,
    val ref: String?,
    val readme: Boolean,
    val html: String,
)

internal data class ArchiveEntry(val file: File, val title: String, val saved: Int, val total: Int)

internal data class ArchiveAsset(val svg: Boolean, val bytes: ByteArray)

private const val MaxResourceBytes = 2_000_000
private const val MaxPageBytes = 4 * 1024 * 1024
private const val MaxImagesBytes = 12 * 1024 * 1024
private const val MaxLibraryBytes = 80L * 1024 * 1024
private val archiveLock = Any()

/**
 * Private archives use digest entry names, never file paths supplied by the document. IO thread
 * only.
 */
internal class MarkdownArchive(private val root: File, private val namespace: String) {
    init {
        require(namespace.matches(Regex("[0-9a-f]{64}")))
    }

    private val dir = File(root, namespace)

    private fun files() =
        dir.listFiles()
            ?.filter { it.extension == "zip" }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    fun list(): List<ArchiveEntry> =
        synchronized(archiveLock) {
            files().mapNotNull { file ->
                try {
                    ZipFile(file).use { zip ->
                        val entry = zip.getEntry("meta") ?: return@mapNotNull null
                        if (zip.getEntry("page") == null) return@mapNotNull null
                        val meta = DataInputStream(zip.getInputStream(entry))
                        ArchiveEntry(file, meta.readUTF(), meta.readInt(), meta.readInt())
                    }
                } catch (_: IOException) {
                    null
                }
            }
        }

    fun remove(entry: ArchiveEntry): Boolean =
        synchronized(archiveLock) {
            entry.file.parentFile == dir && entry.file.delete()
        }

    fun read(entry: ArchiveEntry): ArchivePage {
        require(entry.file.parentFile == dir)
        return ZipFile(entry.file).use { zip ->
            val entry = zip.getEntry("page") ?: throw IOException("Missing archive page")
            val info = DataInputStream(zip.getInputStream(entry))
            val url = info.readUTF()
            val rootUrl = info.readUTF().ifEmpty { null }
            val ref = info.readUTF().ifEmpty { null }
            val readme = info.readBoolean()
            val html = ByteArray(info.readInt().also { require(it in 1..MaxPageBytes) })
            info.readFully(html)
            ArchivePage(url, rootUrl, ref, readme, html.decodeToString())
        }
    }

    fun asset(entry: ArchiveEntry, url: String): ArchiveAsset? {
        require(entry.file.parentFile == dir)
        return ZipFile(entry.file).use { zip ->
            val key = svgContentHash(url)
            val item = zip.getEntry("img/$key") ?: return null
            require(item.size in 2L..(MaxResourceBytes + 1L))
            val data = DataInputStream(zip.getInputStream(item))
            ArchiveAsset(data.readBoolean(), ByteArray(item.size.toInt() - 1).also(data::readFully))
        }
    }

    suspend fun save(
        page: ArchivePage,
        images: List<NativeHtmlImageCandidate>,
        current: () -> Boolean,
        fetch: suspend (String) -> ArchiveAsset?,
    ): ArchiveEntry {
        val html = page.html.toByteArray()
        require(html.size in 1..MaxPageBytes)
        val title =
            page.url
                .substringBefore('?')
                .substringBefore('#')
                .removePrefix("https://github.com/")
                .take(500)
        val id = svgContentHash("${page.url}\n${page.ref}\n${page.readme}")
        dir.mkdirs()
        val file = File(dir, "$id.zip")
        val uniqueImages = images.distinctBy { it.url }
        val temp = File.createTempFile("copy-", ".tmp", dir)
        var count = 0
        var remaining = MaxImagesBytes
        try {
            ZipOutputStream(temp.outputStream().buffered()).use { zip ->
                val data = DataOutputStream(zip)
                zip.putNextEntry(ZipEntry("page"))
                data.writeUTF(page.url)
                data.writeUTF(page.root.orEmpty())
                data.writeUTF(page.ref.orEmpty())
                data.writeBoolean(page.readme)
                data.writeInt(html.size)
                data.write(html)
                zip.closeEntry()
                // Bound resident bytes to three downloads and serialize ZIP writes in reading
                // order.
                for (batch in uniqueImages.take(32).chunked(3)) {
                    currentCoroutineContext().ensureActive()
                    if (!current()) throw CancellationException()
                    if (remaining <= 0) break
                    coroutineScope {
                        val downloads = batch.map { image ->
                            async(Dispatchers.IO) {
                                if (!current()) throw CancellationException()
                                fetch(image.url)
                                    ?: image.fallbackUrl
                                        ?.takeIf { it != image.url }
                                        ?.let {
                                            if (!current()) throw CancellationException()
                                            fetch(it)
                                        }
                            }
                        }
                        for ((index, download) in downloads.withIndex()) {
                            val asset = download.await() ?: continue
                            if (asset.bytes.size !in 1..minOf(remaining, MaxResourceBytes)) continue
                            zip.putNextEntry(ZipEntry("img/${svgContentHash(batch[index].url)}"))
                            data.writeBoolean(asset.svg)
                            data.write(asset.bytes)
                            zip.closeEntry()
                            remaining -= asset.bytes.size
                            count++
                        }
                    }
                }
                zip.putNextEntry(ZipEntry("meta"))
                data.writeUTF(title)
                data.writeInt(count)
                data.writeInt(uniqueImages.size)
                zip.closeEntry()
            }
            currentCoroutineContext().ensureActive()
            synchronized(archiveLock) {
                if (!current()) throw CancellationException()
                check(temp.renameTo(file))
                var used = file.length()
                files()
                    .filter { it != file }
                    .forEachIndexed { index, old ->
                        if (index >= 19 || used + old.length() > MaxLibraryBytes) old.delete()
                        else used += old.length()
                    }
                root
                    .listFiles()
                    ?.filter { it != dir && it.isDirectory }
                    ?.forEach { it.deleteRecursively() }
            }
            return ArchiveEntry(file, title, count, uniqueImages.size)
        } finally {
            temp.delete()
        }
    }
}

/** Public image requests only, no GitHub credentials, cookies or HTTP downgrade. */
private val imageClient by lazy {
    OkHttpClient.Builder().followSslRedirects(false).callTimeout(8, TimeUnit.SECONDS).build()
}

internal suspend fun downloadArchiveImage(url: String): ArchiveAsset? {
    if (nativeMarkdownHttpsUri(url) == null) return null
    val call =
        try {
            imageClient.newCall(Request.Builder().url(url).build())
        } catch (_: IllegalArgumentException) {
            return null
        }
    return suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val asset =
                        try {
                            response.use { readArchiveImage(it) }
                        } catch (_: IOException) {
                            null
                        } catch (_: IllegalArgumentException) {
                            null
                        }
                    continuation.resume(asset)
                }
            },
        )
    }
}

private fun readArchiveImage(response: Response): ArchiveAsset? {
    if (!response.isSuccessful) return null
    val body = response.body
    if (body.contentLength() > MaxResourceBytes || body.source().request(MaxResourceBytes + 1L))
        return null
    val bytes = body.source().readByteArray()
    val prefix = bytes.decodeToString(endIndex = minOf(bytes.size, 8192))
    return when (
        classifySvgResponse(
            true,
            body.contentType()?.toString(),
            prefix,
            bytes.size.toLong(),
        )
    ) {
        SvgResponseKind.SVG ->
            if (bytes.size <= 1_000_000 && sanitizeSvgDocument(bytes.decodeToString()) != null)
                ArchiveAsset(true, bytes)
            else null
        SvgResponseKind.BITMAP -> {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth in 1..16384 && options.outHeight in 1..16384)
                ArchiveAsset(false, bytes)
            else null
        }
        SvgResponseKind.FAILURE -> null
    }
}
