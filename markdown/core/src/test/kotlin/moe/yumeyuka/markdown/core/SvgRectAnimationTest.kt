package moe.yumeyuka.markdown.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SvgRectAnimationTest {
    private val grid =
        """<svg viewBox="-16 -32 880 192"><style>
        :root{--fg:purple;--bg:#ebedf0;--border:#1b1f230a}
        .cell{fill:var(--fg);stroke:var(--border);width:12px;height:12px;animation:none 44700ms linear infinite}
        .cell.active{animation-name:clear}
        @keyframes clear{20%{fill:var(--fg)}21%,100%{fill:var(--bg)}}
        .bar{fill:var(--fg);transform:scale(0,1);animation:none linear 44700ms infinite}
        .bar.progress{transform-origin:12px 0;animation-name:grow}
        @keyframes grow{10%{transform:scale(0,1)}20%,100%{transform:scale(1,1)}}
        .head{fill:var(--fg);animation:none linear 44700ms infinite}
        .head.move{animation-name:slide;transform:translate(0px,-16px)}
        @keyframes slide{0%,90%{transform:translate(0px,-16px)}25%{transform:translate(32px,16px)}}
        </style><rect class="cell active" x="4" y="4"/><rect class="bar progress" x="12" width="60" height="12"/>
        <rect class="head move" width="12" height="12"/></svg>"""

    @Test
    fun sharedClockUsesOrderedKeyframesAndViewBoxCoordinates() {
        val doc = assertNotNull(sanitizeSvgDocument(grid))
        assertFalse(doc.usesStaticSnapshot)
        val scene = assertNotNull(doc.rectAnimation)
        assertEquals(-16f, scene.viewport.x)
        assertEquals(44700L, scene.durationMillis)
        val (cell, bar, head) = scene.rects
        assertEquals(0x0a1b1f23, cell.stroke)
        assertEquals(0xffebedf0.toInt(), cell.frames[cell.frameIndex(.3f)].argb)
        assertEquals(1f, bar.frames[bar.frameIndex(.5f)].scaleX)
        assertEquals(listOf(0f, .25f, .9f, 1f), head.frames.map { it.time })
        assertEquals(32f, head.frames[head.frameIndex(.25f)].dx)
        assertEquals(-16f, head.frames.last().dy)
    }

    @Test
    fun unsupportedFeaturesKeepTheEntireAnimationAsANativeSnapshot() {
        for (svg in
            listOf(
                grid.replace("linear", "ease"),
                grid.replace("</svg>", "<path d='M0 0H5'/></svg>"),
                grid.replace("32px", "50%"),
                grid.replace("12px 0;", "8px 0;"),
                grid.replaceFirst("44700ms", "44000ms"),
            )) {
            assertTrue(assertNotNull(sanitizeSvgDocument(svg)).usesStaticSnapshot)
        }
    }
}
