package moe.yumeyuka.yumehub.feature.editor

import androidx.compose.ui.text.TextRange
import moe.yumeyuka.yumehub.core.model.*
import org.junit.Assert.*
import org.junit.Test

class CodeLinesTest {
    @Test
    fun reverseSelectionAndTrailingNewline() {
        val text = "😀\nabc\ndef"
        assertEquals(1..1, selectedLines(text, TextRange(0, 3)))
        assertEquals(2..3, selectedLines(text, TextRange(9, 3)))
        assertEquals(2..2, selectedLines(text, TextRange(3)))
        assertEquals(7, codeLineOffset(text, 3))
        assertNull(codeLineOffset(text, Int.MAX_VALUE))
    }

    @Test
    fun permalinkRoundTrip() {
        val anchor = githubLineAnchor(12..33)
        val target =
            parseGithubLink("https://github.com/a/b/blob/main/main.kt#$anchor")
                as GithubLinkTarget.Repository
        val location = target.location as GithubRepositoryLocation.GitObject
        assertEquals(12..33, githubLineRange(location.anchor))
        assertEquals(1..1, githubLineRange("L1"))
        assertNull(githubLineRange("L0"))
        assertNull(githubLineRange("L12-L4"))
        assertNull(githubLineRange("L99999999999999"))
        assertNull(parseGithubLink("https://github.com/a/b/tree/main#L55"))
    }
}
