package moe.yumeyuka.yumehub.feature.markdown

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import moe.yumeyuka.markdown.compose.HtmlPalette
import moe.yumeyuka.markdown.compose.HtmlStrings
import moe.yumeyuka.markdown.compose.HtmlStyles
import moe.yumeyuka.markdown.compose.NativeHtmlDocument
import moe.yumeyuka.markdown.core.GithubHtmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class NativeMarkdownBlocksTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val style =
        HtmlStyles(
            HtmlPalette(Color.Black, Color.Gray, Color.White, Color.Blue, Color.Gray, Color.White),
            strings = HtmlStrings(copyCode = "Copy", wrapCode = "Wrap", unwrapCode = "Unwrap"),
        )

    @Test
    fun wrappingIsPerBlockAndReversible() {
        val line = "val sample = " + "1234567890".repeat(6)
        val content =
            GithubHtmlParser.parse(
                """<pre><code class="language-kotlin">$line</code></pre><pre>separate</pre>""",
            )
        compose.setContent { NativeHtmlDocument(content, style, Modifier.width(220.dp)) }
        compose.onNodeWithText("kotlin").assertExists()
        fun height() = compose.onNodeWithText(line).fetchSemanticsNode().size.height
        val previous = height()
        compose.onAllNodesWithContentDescription("Wrap")[0].performClick()
        compose.onAllNodesWithContentDescription("Wrap").assertCountEquals(1)
        assertTrue(height() > previous)
        compose.onNodeWithContentDescription("Unwrap").performClick()
        assertEquals(previous, height())
    }

    @Test
    fun wideTableExposesHorizontalScrollRange() {
        val cells = (1..10).joinToString("") { "<td>Column $it</td>" }
        val content = GithubHtmlParser.parse("<table><tr>$cells</tr></table>")
        compose.setContent { NativeHtmlDocument(content, style, Modifier.width(220.dp)) }
        val key = SemanticsProperties.HorizontalScrollAxisRange
        val table = compose.onNode(SemanticsMatcher.keyIsDefined(key))
        assertTrue(table.fetchSemanticsNode().config[key].maxValue() > 0f)
        table.performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertTrue(table.fetchSemanticsNode().config[key].value() > 0f)
    }
}
