package moe.yumeyuka.markdown.compose

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import moe.yumeyuka.markdown.core.GithubHtmlParser
import moe.yumeyuka.markdown.core.HtmlElement

class NativeHtmlImageParagraphTest {
    private val styles =
        HtmlStyles(
            palette =
                HtmlPalette(
                    textPrimary = Color.Black,
                    textSecondary = Color.Gray,
                    background = Color.White,
                    link = Color.Blue,
                    border = Color.Gray,
                    codeBackground = Color.LightGray,
                ),
        )

    private val context =
        NativeHtmlRenderContext(
            style = styles,
            actions = NativeHtmlActions(),
            slots = NativeHtmlSlots(),
            expandedDetails = mutableMapOf(),
            anchorRequesters = mutableMapOf(),
            textStyle = styles.bodyStyle(),
            onOpenAnchor = {},
            viewportWidthCssPx = 400f,
            cssTypography = HtmlCssTypography(styles, Density(1f)),
        )

    @Test
    fun prefetchLimitCountsOnlyDistinctVisibleImagesInReadingOrder() {
        val doc =
            GithubHtmlParser.parse(
                """
                <div><img src="https://example.org/dark.png#gh-dark-mode-only">
                <img src="https://example.org/a"><img src="https://example.org/a">
                <p><img src="https://example.org/b"><img src="https://example.org/c"></p></div>
                <img src="https://example.org/d">
                """
                    .trimIndent(),
            )
        fun urls(limit: Int) =
            collectNativeHtmlImageCandidates(doc, false, 1f, 400f, limit).map { it.url }
        assertTrue(urls(0).isEmpty())
        assertEquals(listOf("https://example.org/a", "https://example.org/b"), urls(2))
        assertEquals(4, urls(Int.MAX_VALUE).size)
    }

    @Test
    fun githubCodeWrappedIconsRespectAutomaticHeightLimit() {
        val html =
            """<p><code><img src="https://example.org/a.png" height="20" style="max-width:100%;height:auto;max-height:20px"></code> <code><img src="https://example.org/b.png" height="20"></code></p>"""
        val paragraph = GithubHtmlParser.parse(html).children.single() as HtmlElement
        val images =
            assertNotNull(
                nativeHtmlImageParagraphLines(paragraph.children, context)?.single()?.images,
            )
        assertEquals(2, images.size)
        for (img in images) assertEquals(
            20.dp,
            img.element.nativeHtmlCssLength(
                "height",
                400.dp,
                context.textStyle.fontSize,
                Density(3f),
            ),
        )
    }

    @Test
    fun animatedSvgKeepsIntrinsicAspectRatio() {
        // 动画 SVG 没有固有尺寸，必须由外层宽高比给出高度。
        val box =
            nativeHtmlImageBox(
                widthAttribute = null,
                heightAttribute = null,
                intrinsic = IntSize(400, 100),
                availableWidth = 240.dp,
            )

        assertEquals(240.dp, box.width)
        assertNull(box.height)
        assertEquals(4f, box.aspectRatio)
    }

    @Test
    fun explicitHeightBeatsAspectRatio() {
        val box =
            nativeHtmlImageBox(
                widthAttribute = 100.dp,
                heightAttribute = 20.dp,
                intrinsic = IntSize(400, 100),
                availableWidth = 240.dp,
            )

        assertEquals(100.dp, box.width)
        assertEquals(20.dp, box.height)
        assertNull(box.aspectRatio)
    }

    @Test
    fun heightOnlyAttributeUsesIntrinsicRatioForWidth() {
        val box =
            nativeHtmlImageBox(
                widthAttribute = null,
                heightAttribute = 50.dp,
                intrinsic = IntSize(400, 100),
                availableWidth = 240.dp,
            )

        assertEquals(200.dp, box.width)
        assertEquals(50.dp, box.height)
    }

    @Test
    fun unknownIntrinsicKeepsThePlaceholderWidth() {
        val box =
            nativeHtmlImageBox(
                widthAttribute = null,
                heightAttribute = null,
                intrinsic = null,
                availableWidth = 240.dp,
            )

        assertEquals(16.dp, box.width)
        assertNull(box.height)
        assertNull(box.aspectRatio)
    }

    @Test
    fun badgeLinesSeparatedBySoftWrapsStayOnOneLine() {
        val paragraph =
            GithubHtmlParser.parse(
                    """
                    <p>
                    <a href="https://example.com/one"><img src="https://example.com/one.svg" alt="one"></a>
                    <a href="https://example.com/two"><img src="https://example.com/two.svg" alt="two"></a>
                    <a href="https://example.com/three"><img src="https://example.com/three.svg" alt="three"></a>
                    </p>
                    """,
                )
                .children
                .filterIsInstance<HtmlElement>()
                .single()

        val lines = assertNotNull(nativeHtmlImageParagraphLines(paragraph.children, context))

        assertEquals(1, lines.size)
        assertEquals(3, assertNotNull(lines.single().images).size)
    }

    @Test
    fun pictureLineCarriesItsSources() {
        val paragraph =
            GithubHtmlParser.parse(
                    """
                    <p><a href="https://example.com"><picture><source srcset="https://example.com/dark.svg" media="(prefers-color-scheme: dark)"><img src="https://example.com/light.svg" width="400"></picture></a></p>
                    """,
                )
                .children
                .filterIsInstance<HtmlElement>()
                .single()

        val images =
            assertNotNull(
                assertNotNull(nativeHtmlImageParagraphLines(paragraph.children, context))
                    .single()
                    .images,
            )

        val image = images.single()
        assertEquals("https://example.com/light.svg", image.element.attr("src"))
        assertEquals(
            "https://example.com/dark.svg 1x",
            image.picture?.children?.filterIsInstance<HtmlElement>()?.first()?.attr("srcset"),
        )
        assertTrue(image.picture != null)
    }

    @Test
    fun collectCandidatesFollowsThemeVisibilityAndDocumentOrder() {
        val document =
            GithubHtmlParser.parse(
                """
                <p><picture>
                    <source srcset="https://example.com/dark.png" media="(prefers-color-scheme: dark)">
                    <img src="https://example.com/light.png">
                </picture></p>
                <p>
                    <img src="https://example.com/only-dark.png#gh-dark-mode-only">
                    <img src="https://example.com/only-light.png#gh-light-mode-only">
                    <img src="https://example.com/dark.png">
                </p>
                """,
            )

        val darkCandidates =
            collectNativeHtmlImageCandidates(
                document,
                dark = true,
                pixelRatio = 3f,
                viewportWidthCssPx = 400f,
            )
        assertEquals(
            listOf(
                "https://example.com/dark.png",
                "https://example.com/only-dark.png#gh-dark-mode-only",
            ),
            darkCandidates.map { it.url },
        )

        val lightCandidates =
            collectNativeHtmlImageCandidates(
                document,
                dark = false,
                pixelRatio = 3f,
                viewportWidthCssPx = 400f,
            )
        assertEquals(
            listOf(
                "https://example.com/light.png",
                "https://example.com/only-light.png#gh-light-mode-only",
                "https://example.com/dark.png",
            ),
            lightCandidates.map { it.url },
        )
    }

    @Test
    fun fixedDimensionsScaleTogetherOnNarrowScreens() {
        val box = nativeHtmlImageBox(800.dp, 200.dp, null, 320.dp)
        assertEquals(320.dp, box.width)
        assertEquals(80.dp, box.height)
        assertEquals(80.dp, nativeHtmlImageBox(null, 200.dp, IntSize(800, 200), 320.dp).height)
    }
}
