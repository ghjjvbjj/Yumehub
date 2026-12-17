package moe.yumeyuka.markdown.compose

import androidx.compose.ui.text.style.TextAlign
import moe.yumeyuka.markdown.core.GithubHtmlParser
import moe.yumeyuka.markdown.core.HtmlElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeHtmlBlockSlicesTest {
    @Test
    fun displaySourcesAreBlocksAndInlineMathStaysInTheSentence() {
        val html =
            """A <span class="math-inline">x</span> B<math-renderer data-type="display" data-math="a+b"></math-renderer><span class="mermaid">graph LR</span>"""
        val slices = nativeHtmlBlockSlices(GithubHtmlParser.parse(html), false)
        assertEquals(3, slices.size)
        assertEquals(3, slices[0].nodes.size)
        assertEquals("LaTeX", codeLanguage(slices[1].nodes.single() as HtmlElement, emptyList()))
        assertEquals("Mermaid", codeLanguage(slices[2].nodes.single() as HtmlElement, emptyList()))
    }

    @Test
    fun unwrapsReadmeFlowContainersAndResolvesAnchorsAcrossSlices() {
        val html =
            """
            <div id="readme" class="md">
              <article class="markdown-body">
                <div align="center">
                  <h1 id="title">Yumehub</h1>
                  <p>Intro paragraph</p>
                </div>
                <div class="highlight"><pre><code>val x = 1</code></pre></div>
                <table><thead><tr><th>A</th><th>B</th></tr></thead><tbody><tr><td>1</td><td>2</td></tr></tbody></table>
                <div class="markdown-alert markdown-alert-note"><p>Alert body</p></div>
              </article>
            </div>
            """
                .trimIndent()
        val document = GithubHtmlParser.parse(html)
        val slices = nativeHtmlBlockSlices(document, dark = false)
        assertEquals(5, slices.size)
        assertEquals(TextAlign.Center, slices[0].ancestorAlign)
        assertEquals(TextAlign.Center, slices[1].ancestorAlign)
        assertFalse(slices.any { it.floatGroup })
        assertEquals(0, resolveNativeHtmlAnchorSliceIndex(document, slices, "#readme"))
        assertEquals(0, resolveNativeHtmlAnchorSliceIndex(document, slices, "#title"))
    }

    @Test
    fun longDocumentsOnlyIndexAnchorTargetsIncludingInlineAndUnwrappedNodes() {
        val paragraphs = "<p>Some <em>styled</em> text.</p>".repeat(1000)
        val doc =
            GithubHtmlParser.parse(
                "<article id='top'>$paragraphs<p><a name='end'>End</a></p></article>",
            )
        val slices = nativeHtmlBlockSlices(doc, false)
        assertEquals(1001, slices.size)
        assertEquals(2, slices.sumOf { it.anchorKeys.size })
        assertEquals(0, resolveNativeHtmlAnchorSliceIndex(doc, slices, "top"))
        assertEquals(1000, resolveNativeHtmlAnchorSliceIndex(doc, slices, "end"))
        val plain = GithubHtmlParser.parse("<div><p>Hello</p><p>World</p></div>")
        assertTrue(nativeHtmlBlockSlices(plain, false).all { it.anchorKeys.isEmpty() })
    }

    @Test
    fun keepsFloatContextTogetherInSingleSlice() {
        val html =
            """
            <article class="markdown-body">
              <p><img src="https://example.com/a.png" align="right" width="120"/>Wrapped text</p>
              <p>Following paragraph</p>
            </article>
            """
                .trimIndent()
        val document = GithubHtmlParser.parse(html)
        val slices = nativeHtmlBlockSlices(document, dark = false)
        assertEquals(1, slices.size)
        assertTrue(slices.single().floatGroup)
        assertNotNull(slices.single().key)
    }

    @Test
    fun splitsLongListsWithoutLosingNumberingOrAnchors() {
        val items =
            (1..65).joinToString("") { i ->
                "<li id='row$i' ${if (i == 15) "value='50'" else ""}>$i</li>"
            }
        val doc = GithubHtmlParser.parse("<ol id='list' start='7'>$items</ol><p>After</p>")
        val slices = nativeHtmlBlockSlices(doc, false)
        assertEquals(6, slices.size)
        assertEquals(6, slices.map { it.key }.distinct().size)
        assertEquals(0, resolveNativeHtmlAnchorSliceIndex(doc, slices, "list"))
        assertEquals(4, resolveNativeHtmlAnchorSliceIndex(doc, slices, "row65"))
        assertEquals("52", (slices[1].nodes.single() as HtmlElement).attr("start"))
        assertFalse(slices[0].listContinuation)
        assertTrue(slices[4].listContinuation)
        assertFalse(slices[5].listContinuation)
        val reversed = GithubHtmlParser.parse("<ol reversed>$items</ol>")
        val chunks = nativeHtmlBlockSlices(reversed, false)
        assertEquals("65", (chunks[0].nodes.single() as HtmlElement).attr("start"))
        assertEquals("48", (chunks[1].nodes.single() as HtmlElement).attr("start"))
    }

    @Test
    fun codeLabelsUseGithubAndFencedClasses() {
        val plain = GithubHtmlParser.parse("<pre>hello</pre>").children.single() as HtmlElement
        assertEquals("kotlin", codeLanguage(plain, listOf(setOf("highlight-source-kotlin"))))
        val fenced =
            GithubHtmlParser.parse("<pre><code class='language-c++'>hi</code></pre>")
                .children
                .single() as HtmlElement
        assertEquals("c++", codeLanguage(fenced, emptyList()))
    }
}
