package moe.yumeyuka.markdown.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SvgTimelineTest {
    private fun svg(body: String) =
        assertNotNull(sanitizeSvgDocument("""<svg viewBox="0 0 400 100">$body</svg>"""))

    @Test
    fun lineAndPointsHaveSeparateClocksAndExplicitBaseStyles() {
        val doc =
            svg(
                """<style>
            .line {stroke-dashoffset:400;animation:draw 4s linear forwards}
            .dot {animation:fade 1s linear forwards}
            @keyframes draw{to{stroke-dashoffset:0}}
            @keyframes fade{from{opacity:0;transform:translateX(-20px)}to{opacity:1;transform:translateX(0)}}
            </style><path class="line" d="M0 10H400"/><circle class="dot" style="animation-delay:250ms"/>""",
            )
        val timeline = assertNotNull(doc.timeline)
        val scene = assertNotNull(timeline.scene)
        assertFalse("<path" in scene.background)
        assertEquals(2, scene.layers.single().children.size)
        assertEquals(4000L, timeline.durationMillis)
        assertTrue("opacity:0.0" in timeline.markupAt(200))
        val mid = timeline.markupAt(750)
        assertTrue("stroke-dashoffset:325.0" in mid, mid)
        assertTrue("opacity:0.5;transform:translate(-10.0 0.0)" in mid, mid)
        assertTrue("opacity:1.0" in timeline.markupAt(2500))
        assertFalse("@keyframes" in mid)
        assertEquals(doc, sanitizeSvgDocument(doc.markup))
    }

    @Test
    fun smilGeometryAndRadarInterpolateTogether() {
        val doc =
            svg(
                """<g transform="translate(60 20)"><animateTransform attributeName="transform" type="translate" values="60 30;60 20" dur="3s" repeatCount="1"/>
            <rect height="12"><animate attributeName="height" values="2;12" dur="3s"/></rect></g>
            <polygon points="0,1 2,3 4,5"><animate attributeName="points" values="0,0 0,0 0,0;0,1 2,3 4,5" dur="3s"/></polygon>
            <path><animate attributeName="fill-opacity" values="0;0;1" keyTimes="0;0.25;1" dur="3s"/></path>""",
            )
        val timeline = assertNotNull(doc.timeline)
        val scene = assertNotNull(timeline.scene)
        assertFalse("<polygon" in scene.background)
        val mid = timeline.markupAt(1500)
        assertTrue("translate(60.0 25.0)" in mid, mid)
        assertTrue("height=\"7.0\"" in mid, mid)
        assertTrue("points=\"0.0,0.5 1.0,1.5 2.0,2.5\"" in mid, mid)
        assertTrue("fill-opacity=\"0.5\"" in timeline.markupAt(1875))
        assertFalse("<animate" in doc.rasterMarkup)
    }

    @Test
    fun cssMaskAndTextKeepTheirDimensionsAndFont() {
        val doc =
            svg(
                """<style>#bar rect{animation:grow 1s linear forwards}
            @keyframes grow {from{width:0}to{width:calc(100%-100px)}}
            @keyframes size {0%{font-size:3px}80%{font-size:34px}100%{font-size:28px}}
            .title{font:600 18px 'Segoe UI', Ubuntu, Sans-Serif;animation:size 1s linear forwards}</style>
            <mask id="bar"><rect width="300"/></mask><text class="title">中文</text>""",
            )
        val mid = assertNotNull(doc.timeline).markupAt(800)
        assertTrue("width=\"240.0\"" in mid, mid)
        assertTrue("font-size:34.0px" in mid, mid)
        assertTrue("font-family: sans-serif" in mid, mid)
        assertTrue("font-weight: 600" in mid, mid)
    }

    @Test
    fun repeatDirectionColorAndUnsafeInputs() {
        val timeline =
            assertNotNull(
                svg(
                        """<style>@keyframes pulse{from{fill:#000}to{fill:#ffffff}}</style><circle style="animation:pulse 1s linear infinite alternate"/>""",
                    )
                    .timeline,
            )
        assertEquals(Long.MAX_VALUE, timeline.durationMillis)
        assertTrue("rgb(128,128,128)" in timeline.markupAt(500))
        assertEquals(timeline.markupAt(250), timeline.markupAt(1750))
        for (to in listOf("NaN", "Infinity", "&quot; onclick=&quot;bad()", "100%", "url(#paint)")) {
            assertNull(
                svg("""<rect><animate attributeName="height" from="1" to="$to" dur="1s"/></rect>""")
                    .timeline,
            )
        }
    }

    @Test
    fun visibleTitleSurvivesAnUnpaintedParent() {
        val doc =
            assertNotNull(
                sanitizeSvgDocument(
                    """<svg viewBox="0 0 400 100" fill="none"><style>.header{color:#434D56;text-align:center}</style><foreignObject width="400" height="40"><h1 class="header">贡献记录</h1></foreignObject></svg>""",
                ),
            )
        assertTrue("fill=\"#434D56\"" in doc.rasterMarkup, doc.rasterMarkup)
        assertTrue("text-anchor=\"middle\"" in doc.rasterMarkup)
        assertTrue("贡献记录" in doc.rasterMarkup)
    }
}
