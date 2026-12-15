package moe.yumeyuka.markdown.compose

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import moe.yumeyuka.markdown.core.GithubHtmlParser
import moe.yumeyuka.markdown.core.HtmlElement
import moe.yumeyuka.markdown.core.resolveSvgIntrinsicDimensions
import moe.yumeyuka.markdown.core.sanitizeSvgDocument

class NativeHtmlSvgMarkupTest {
    @Test
    fun svg2HrefWinsWithoutProducingDuplicateXmlAttributes() {
        val source =
            """<svg xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 20 20"><defs><path id="shape" d="M0 0H20V20Z"/></defs><use href="#shape" xlink:href="#old"/></svg>"""
        val element =
            GithubHtmlParser.parse(source).children.filterIsInstance<HtmlElement>().single()
        val document = assertNotNull(sanitizeSvgDocument(assertNotNull(element.svgMarkup())))
        assertTrue(document.markup.contains("href=\"#shape\""), document.markup)
    }

    @Test
    fun inlineSvgRetainsTextGeometryThroughHtmlAndXmlBoundaries() {
        val source =
            """<svg viewBox="0 0 200 40"><defs><path id="baseline" d="M0 20H200"/></defs><text textLength="180" lengthAdjust="spacingAndGlyphs"><tspan dx="2" dy="3">A &amp; B</tspan><textPath href="#baseline" startOffset="10">Path</textPath></text></svg>"""
        val element =
            GithubHtmlParser.parse(source).children.filterIsInstance<HtmlElement>().single()
        val document = assertNotNull(sanitizeSvgDocument(assertNotNull(element.svgMarkup())))
        assertEquals(200f to 40f, resolveSvgIntrinsicDimensions(document))
        for (attribute in
            listOf(
                "textLength=\"180\"",
                "lengthAdjust=\"spacingAndGlyphs\"",
                "dx=\"2\"",
                "dy=\"3\"",
                "href=\"#baseline\"",
                "startOffset=\"10\"",
            )) {
            assertTrue(document.markup.contains(attribute), "Lost $attribute: ${document.markup}")
        }
        assertTrue(document.markup.contains("A &amp; B"), document.markup)
    }

    @Test
    fun inlineStylesPreserveFontMetricsAndAnimationAcrossSerialization() {
        val source =
            """<svg width="200" height="40"><style>/* exported */ .label {font: bold 12px sans-serif; letter-spacing: 1px; } @keyframes pulse {from {opacity: 0} to {opacity: 1}} .label {animation: pulse 2s infinite}</style><text class="label" x="5" y="25">Label</text></svg>"""
        val element =
            GithubHtmlParser.parse(source).children.filterIsInstance<HtmlElement>().single()
        val document = assertNotNull(sanitizeSvgDocument(assertNotNull(element.svgMarkup())))
        assertTrue(document.markup.contains("12px"), document.markup)
        assertTrue(document.markup.contains("letter-spacing"), document.markup)
        assertTrue(document.markup.contains("@keyframes pulse"), document.markup)
        assertTrue(document.usesStaticSnapshot)
    }
}
