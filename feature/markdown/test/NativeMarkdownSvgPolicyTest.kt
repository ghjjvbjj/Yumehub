package moe.yumeyuka.yumehub.feature.markdown

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.*
import org.junit.Test

class NativeMarkdownSvgPolicyTest {
    @Test
    fun zoomOnlyPansWhereFittedImageOverflowsViewport() {
        val viewport = IntSize(400, 800)
        val pan = Offset(1000f, -1000f)
        assertEquals(Offset(200f, 0f), imagePanOffset(viewport, 5f, 2f, pan))
        assertEquals(Offset(0f, -400f), imagePanOffset(viewport, 0.2f, 2f, pan))
        assertEquals(Offset.Zero, imagePanOffset(viewport, 1f, 1f, pan))
    }

    @Test
    fun densityAndCapApplyToBothAxesWithoutReplacingCssDimensions() {
        assertEquals(SvgPixelSize(301, 100), svgPixelSize(100.25f, 33.25f, 3f))
        assertEquals(SvgPixelSize(2048, 512), svgPixelSize(800f, 200f, 4f))
        assertEquals(SvgPixelSize(1, 1), svgPixelSize(0.1f, 0.2f, 1f))
        assertEquals(SvgPixelSize(1080, 378), svgPixelSize(1200f, 420f, 3f, 1080))
        assertEquals(100, svgBoundarySize(100.25f))
        assertEquals(1, svgBoundarySize(0.2f))
    }

    @Test
    fun cacheSeparatesEqualLengthHashCollisionsAndActualPixelTargets() {
        val first = "<svg>Aa</svg>"
        val second = "<svg>BB</svg>"
        assertEquals(first.hashCode(), second.hashCode())
        val pixels = SvgPixelSize(200, 100)
        assertNotEquals(svgCacheKey(first, pixels), svgCacheKey(second, pixels))
        assertNotEquals(svgCacheKey(first, pixels), svgCacheKey(first, SvgPixelSize(201, 100)))
        // Capped render dimensions, not arbitrary density buckets, determine reuse.
        assertEquals(
            svgCacheKey(first, svgPixelSize(2048f, 1024f, 2f)),
            svgCacheKey(first, svgPixelSize(2048f, 1024f, 4f)),
        )
    }

    @Test
    fun bitmapExtensionCheckExcludesDynamicSvgEndpoints() {
        assertTrue(isKnownBitmapImageUrl("https://example.com/banner.png?raw=true"))
        assertTrue(isKnownBitmapImageUrl("https://example.com/photo.WEBP#hash"))
        assertTrue(isKnownBitmapImageUrl("https://avatars.githubusercontent.com/u/12345?v=4"))
        assertTrue(isKnownBitmapImageUrl("https://user-images.githubusercontent.com/123/456"))
        assertFalse(isKnownBitmapImageUrl("https://example.com/anim.svg"))
        assertFalse(isKnownBitmapImageUrl("https://avatars.githubusercontent.com/u/12345.svg"))
        assertFalse(isKnownBitmapImageUrl("https://camo.githubusercontent.com/abc/68747470"))
        assertFalse(isKnownBitmapImageUrl("https://readme-typing-svg.demolab.com?lines=Hi"))
    }
}
