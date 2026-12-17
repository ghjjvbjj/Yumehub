package moe.yumeyuka.yumehub.feature.markdown

import moe.yumeyuka.markdown.compose.NativeHtmlHeading
import org.junit.Assert.*
import org.junit.Test

class MarkdownReadingPositionTest {
    private fun heading(title: String, block: Int, level: Int = 2) =
        NativeHtmlHeading(title, level, block, emptyList())

    @Test
    fun followsTheSameSectionAfterEarlierEditsAndDisambiguatesRepeatedHeadings() {
        val original = ReadingSections(listOf(heading("Build", 1), heading("Build", 9)))
        val saved = original.encode(11, 27)
        val moved = heading("Build", 13)
        val updated = ReadingSections(listOf(heading("Build", 0, 1), heading("Build", 5), moved))
        assertEquals(ReadingPosition(15, 27, moved), updated.restore(saved, 21))
        assertFalse(saved.contains("Build"))
    }

    @Test
    fun shortenedSectionStopsBeforeNextHeadingAndMissingHeadingFallsBackToBlock() {
        val first = heading("Build", 2)
        val saved = ReadingSections(listOf(first)).encode(6, 54)
        val updated = ReadingSections(listOf(first, heading("Run", 4)))
        assertEquals(ReadingPosition(3, 0, first), updated.restore(saved, 10))
        val plain = ReadingSections(emptyList())
        assertEquals(ReadingPosition(6, 54), plain.restore(saved, 8))
        assertEquals(ReadingPosition(1, 0), plain.restore(saved, 2))
        assertNull(plain.restore(saved, 0))
        assertNull(plain.restore("-1:10:0:", 8))
        assertNull(plain.restore("corrupt", 8))
    }

    @Test
    fun ignoresFragmentsButIsolatesSessionRefAndDocumentKind() {
        val url = "https://github.com/org/repo"
        val key = readingKey("session", url, "main", true)
        assertEquals(key, readingKey("session", "$url#usage", "main", true))
        assertNotEquals(key, readingKey("other", url, "main", true))
        assertNotEquals(key, readingKey("session", url, "dev", true))
        assertNotEquals(key, readingKey("session", url, "main", false))
        assertFalse(key.contains(url))
    }
}
