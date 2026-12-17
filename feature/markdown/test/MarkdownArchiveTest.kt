package moe.yumeyuka.yumehub.feature.markdown

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import moe.yumeyuka.markdown.compose.NativeHtmlImageCandidate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MarkdownArchiveTest {
    @get:Rule val folder = TemporaryFolder()
    private val namespace = "a".repeat(64)
    private val page = ArchivePage("https://github.com/test/repo", null, "main", true, "<p>v1</p>")

    @Test
    fun limitsConcurrencyDeduplicatesAndStoresFallbackUnderOriginalUrl() = runBlocking {
        val store = MarkdownArchive(folder.root, namespace)
        val images =
            listOf("a", "b", "a", "c", "d", "e").map {
                NativeHtmlImageCandidate(it, if (it == "d") "fallback" else null)
            }
        val inFlight = AtomicInteger()
        val peak = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val requests = ConcurrentLinkedQueue<String>()
        val entry =
            withTimeout(5000) {
                store.save(page, images, { true }) { url ->
                    requests.add(url)
                    val active = inFlight.incrementAndGet()
                    peak.updateAndGet { maxOf(it, active) }
                    if (active == 3) started.complete(Unit)
                    started.await()
                    inFlight.decrementAndGet()
                    if (url == "d" || url == "e") null else ArchiveAsset(true, url.toByteArray())
                }
            }
        assertEquals(3, peak.get())
        assertEquals(1, requests.count { it == "a" })
        assertEquals(4, entry.saved)
        assertEquals(5, entry.total)
        assertEquals(page, store.read(store.list().single()))
        assertEquals("fallback", store.asset(entry, "d")?.bytes?.decodeToString())
        assertNull(store.asset(entry, "e"))
    }

    @Test
    fun cancellationKeepsPreviousCopyAndRemovesUnfinishedArchive() = runBlocking {
        val store = MarkdownArchive(folder.root, namespace)
        val original = store.save(page, emptyList(), { true }) { null }
        val started = CompletableDeferred<Unit>()
        val saving = launch {
            store.save(page.copy(html = "v2"), listOf(NativeHtmlImageCandidate("a")), { true }) {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        withTimeout(5000) { started.await() }
        saving.cancelAndJoin()
        assertEquals(listOf(original.file), original.file.parentFile!!.listFiles()!!.toList())
        assertEquals(page, store.read(original))
    }

    @Test
    fun skipsIncompleteZipInLibrary() = runBlocking {
        val store = MarkdownArchive(folder.root, namespace)
        val valid = store.save(page, emptyList(), { true }) { null }
        ZipOutputStream(valid.file.resolveSibling("incomplete.zip").outputStream()).use {}
        assertEquals(listOf(valid), store.list())
    }
}
