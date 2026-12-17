package moe.yumeyuka.yumehub.feature.markdown

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import moe.yumeyuka.markdown.compose.HtmlPalette
import moe.yumeyuka.markdown.compose.HtmlStrings
import moe.yumeyuka.markdown.compose.HtmlStyles
import moe.yumeyuka.markdown.compose.NativeHtmlActions
import moe.yumeyuka.markdown.compose.NativeHtmlDocument
import moe.yumeyuka.markdown.compose.NativeHtmlSlots
import moe.yumeyuka.markdown.compose.NativeHtmlViewport
import moe.yumeyuka.markdown.compose.nativeHtmlHeadings
import moe.yumeyuka.markdown.core.GithubHtmlParser
import moe.yumeyuka.yumehub.ui.component.MarkdownContent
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
    fun restoresEditedPageByHeadingAndDoesNotReplayAnchorOnStyleChange() {
        val namespace = "test-" + System.nanoTime()
        val url = "https://github.com/example/repo"
        val key = readingKey(namespace, url, "main", true)
        val prefs = compose.activity.getSharedPreferences("markdown-reading", Context.MODE_PRIVATE)
        val html = "<p>New</p>".repeat(6) + "<h2 id='usage'>Usage</h2>" + "<p>Body</p>".repeat(100)
        val request = MarkdownContent("", html = html, pageUrl = url, ref = "main", readme = true)
        val doc = GithubHtmlParser.parse(html)
        val original =
            ReadingSections(
                listOf(moe.yumeyuka.markdown.compose.NativeHtmlHeading("Usage", 2, 1, emptyList())),
            )
        prefs.edit().putString(key, original.encode(4, 7)).apply()
        val list = LazyListState()
        val anchor = mutableStateOf<String?>(null)
        val enabled = mutableStateOf(true)
        val color = mutableStateOf(Color.Blue)
        compose.setContent {
            if (enabled.value) {
                NativeHtmlViewport(
                    doc,
                    style.copy(palette = style.palette.copy(link = color.value)),
                    listState = list,
                    scrollToAnchor = anchor.value,
                    tools = { blocks ->
                        val sections =
                            remember(blocks.slices) {
                                ReadingSections(nativeHtmlHeadings(blocks.slices, false))
                            }
                        MarkdownReadingPositionEffect(
                            blocks,
                            sections,
                            request,
                            namespace,
                            list,
                            0,
                            anchor.value,
                        ) {
                            true
                        }
                    },
                )
            }
        }
        try {
            compose.waitUntil(5000) { list.firstVisibleItemIndex == 9 }
            compose.runOnIdle {
                assertEquals(7, list.firstVisibleItemScrollOffset)
                anchor.value = "#usage"
            }
            compose.waitForIdle()
            compose.runOnIdle {
                assertEquals(6, list.firstVisibleItemIndex)
                list.requestScrollToItem(20)
            }
            compose.runOnIdle { color.value = Color.Red }
            compose.runOnIdle { assertEquals(20, list.firstVisibleItemIndex) }
        } finally {
            compose.runOnIdle { enabled.value = false }
            compose.waitForIdle()
            prefs.edit().remove(key).apply()
        }
    }

    @Test
    fun linkedImageTapOpensLinkAndLongPressOpensViewerOnly() {
        val content =
            GithubHtmlParser.parse(
                """<p>Before</p><p><a href="https://github.com/example"><img src="https://example.org/a.svg" width="120" height="64"></a></p><p>After</p>""",
            )
        var links = 0
        compose.setContent {
            NativeHtmlDocument(
                content,
                style,
                actions = NativeHtmlActions(onOpenLink = { links++ }),
                slots =
                    NativeHtmlSlots(
                        image = { _, modifier ->
                            var open by remember { mutableStateOf(false) }
                            Box(
                                modifier
                                    .testTag("linked-image")
                                    .background(Color.Blue)
                                    .openImageOnLongPress("view") { open = true },
                            )
                            if (open)
                                MarkdownImageViewer({ open = false }, { true }) { target, size ->
                                    LaunchedEffect(Unit) { size(120, 64) }
                                    Box(target.testTag("full-image").background(Color.Blue))
                                }
                        },
                    ),
            )
        }
        val image = compose.onNodeWithTag("linked-image", useUnmergedTree = true)
        image.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, links) }
        image.performTouchInput { longClick() }
        compose.onNodeWithTag("full-image").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, links) }
    }

    @Test
    fun githubHighlightAndMathProduceNativeGraphics() {
        val content =
            GithubHtmlParser.parse(
                """<p><math-renderer class="js-display-math">\frac{a}{b}</math-renderer></p>
            <div class="highlight highlight-source-mermaid"><pre><span>graph</span> LR
A--&gt;B</pre></div>
            <pre class="mermaid">sequenceDiagram
A-&gt;&gt;B: Request</pre>""",
            )
        compose.setContent { NativeHtmlDocument(content, style, Modifier.width(320.dp)) }
        for (label in listOf("\\frac{a}{b}", "graph LR", "sequenceDiagram")) {
            compose
                .onNodeWithContentDescription(label, substring = true, useUnmergedTree = true)
                .assertIsDisplayed()
        }
    }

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
