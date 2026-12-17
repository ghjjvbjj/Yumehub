package moe.yumeyuka.yumehub.feature.markdown

import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.neoruaa.glasmio.core.GlasmioTheme
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import moe.yumeyuka.markdown.compose.HtmlPalette
import moe.yumeyuka.markdown.compose.HtmlStyles
import moe.yumeyuka.markdown.compose.NativeHtmlDocument
import moe.yumeyuka.markdown.compose.NativeHtmlImageRequest
import moe.yumeyuka.markdown.compose.NativeHtmlSlots
import moe.yumeyuka.markdown.core.GithubHtmlParser
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.compose.KoinIsolatedContext
import org.koin.dsl.koinApplication
import org.koin.dsl.module

@RunWith(AndroidJUnit4::class)
class NativeMarkdownSvgRenderingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun staticClassStyledTextUsesNativeBitmapAtOriginalFontSize() {
        val intrinsic = AtomicInteger()
        val failures = AtomicInteger()
        showFixture(fixture(), 240, 60, intrinsic, failures)
        compose.waitUntil(10_000) { intrinsic.get() == 1 }
        compose.runOnIdle { assertTrue(webViews(compose.activity.window.decorView).isEmpty()) }
        assertTextAndCorner(capture(), 400f, 100f)
        assertEquals(0, failures.get())
    }

    @Test
    fun snapshotWithoutViewBoxFitsWholeViewportInWideAndPortraitConstraints() {
        val intrinsic = AtomicInteger()
        val failures = AtomicInteger()
        val portrait = mutableStateOf(false)
        val source = fixture("<set attributeName=\"opacity\" to=\"1\" begin=\"0s\"/>")
        showFixture(source, 240, 60, intrinsic, failures, portrait = portrait)
        compose.waitUntil(10_000) { intrinsic.get() == 1 }
        waitForPaint()
        assertTextAndCorner(capture(), 400f, 100f)
        compose.runOnIdle {
            assertTrue(webViews(compose.activity.window.decorView).isEmpty())
            portrait.value = true
        }
        compose.waitForIdle()
        waitForPaint()
        assertTextAndCorner(capture(), 400f, 100f)
        assertEquals(1, intrinsic.get())
        assertEquals(0, failures.get())
    }

    @Test
    fun cssGridMovesOnCanvasAndPausesWhenInactive() {
        val intrinsic = AtomicInteger()
        val failures = AtomicInteger()
        val media = mutableStateOf(true)
        val grid =
            """<svg viewBox="-10 -10 400 100"><style>
             :root{--fg:#0000ff}.tile{width:20px;height:20px;fill:var(--fg);animation:none linear 4000ms infinite}
             .tile.move{animation-name:slide}@keyframes slide{0%{transform:translate(0px,0px)}100%{transform:translate(350px,0px)}}
             </style><rect class="tile move" x="1" y="1"/></svg>"""
        compose.mainClock.autoAdvance = false
        showFixture(grid, 240, 60, intrinsic, failures, mediaActive = media)
        compose.waitUntil(10_000) {
            compose.mainClock.advanceTimeByFrame()
            intrinsic.get() == 1
        }
        fun position() = colorBounds(capture()) { r, g, b -> b > .7f && r < .3f && g < .3f }!!.left
        compose.mainClock.advanceTimeBy(500)
        val first = position()
        compose.mainClock.advanceTimeBy(500)
        assertTrue(position() > first)
        compose.runOnIdle {
            assertTrue(webViews(compose.activity.window.decorView).isEmpty())
            media.value = false
        }
        compose.mainClock.advanceTimeBy(64)
        val paused = position()
        compose.mainClock.advanceTimeBy(500)
        assertEquals(paused, position())
        compose.runOnIdle { media.value = true }
        compose.mainClock.advanceTimeBy(500)
        assertTrue(position() > paused)
        compose.mainClock.autoAdvance = true
        assertEquals(0, failures.get())
    }

    @Test
    fun simpleMotionUsesOneNativeLayerAcrossRecomposition() {
        val intrinsic = AtomicInteger()
        val failures = AtomicInteger()
        val revision = mutableIntStateOf(0)
        val active = mutableStateOf(true)
        val moving =
            """<svg xmlns="http://www.w3.org/2000/svg" width="400" height="100"><rect x="0" y="20" width="20" height="20" fill="#0000ff"><animate attributeName="x" from="0" to="350" dur="8s" repeatCount="indefinite"/></rect></svg>"""
        compose.mainClock.autoAdvance = false
        showFixture(moving, 240, 60, intrinsic, failures, revision = revision, active = active)
        compose.waitUntil(10_000) {
            compose.mainClock.advanceTimeByFrame()
            intrinsic.get() == 1
        }
        compose.mainClock.advanceTimeBy(1500)
        val before = colorBounds(capture()) { r, g, b -> b > .7f && r < .3f && g < .3f }
        assertNotNull(before)
        assertTrue(before!!.left > capture().width / 8)
        compose.runOnIdle {
            assertTrue(webViews(compose.activity.window.decorView).isEmpty())
            revision.intValue++
        }
        compose.mainClock.advanceTimeBy(500)
        val after = colorBounds(capture()) { r, g, b -> b > .7f && r < .3f && g < .3f }
        assertTrue(after!!.left > before.left)
        compose.runOnIdle { active.value = false }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.autoAdvance = true
        assertEquals(1, intrinsic.get())
        assertEquals(0, failures.get())
    }

    @Test
    fun dashOffsetDrawsProgressivelyAndResumesFromPausedFrame() {
        val media = mutableStateOf(true)
        val intrinsic = AtomicInteger()
        val failures = AtomicInteger()
        val chart =
            fixture(
                """<style>.line { stroke: #0000ff; stroke-width: 8; stroke-dasharray: 400; stroke-dashoffset: 400; animation: draw 4s linear forwards } @keyframes draw { to { stroke-dashoffset:0 } }</style><path class="line" d="M0 20 H400"/>""",
            )
        compose.mainClock.autoAdvance = false
        showFixture(chart, 240, 60, intrinsic, failures, mediaActive = media)
        compose.waitUntil(10000) {
            compose.mainClock.advanceTimeByFrame()
            intrinsic.get() == 1
        }
        fun right() =
            colorBounds(capture()) { r, g, b -> b > .7f && r < .3f && g < .3f }?.right ?: 0
        val w = capture().width
        compose.mainClock.advanceTimeBy(1000)
        compose.waitUntil(5000) {
            compose.mainClock.advanceTimeByFrame()
            right() in w / 5..w / 2
        }
        compose.runOnIdle { media.value = false }
        compose.mainClock.advanceTimeByFrame()
        val paused = right()
        compose.mainClock.advanceTimeBy(1400)
        assertEquals(paused, right())
        compose.runOnIdle { media.value = true }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(1100)
        compose.waitUntil(5000) {
            compose.mainClock.advanceTimeByFrame()
            right() in (paused + w / 5)..(w * 4 / 5)
        }
        compose.mainClock.advanceTimeBy(4000)
        compose.waitUntil(5000) {
            compose.mainClock.advanceTimeByFrame()
            right() > w * 9 / 10
        }
        compose.mainClock.autoAdvance = true
        compose.runOnIdle { assertTrue(webViews(compose.activity.window.decorView).isEmpty()) }
        assertEquals(0, failures.get())
    }

    @Test
    fun animatedMarkerAndEmbeddedFontKeepReadableNativeTextAtSourceSize() {
        val intrinsic = AtomicInteger()
        val failures = AtomicInteger()
        val font =
            InstrumentationRegistry.getInstrumentation()
                .context
                .assets
                .open("jetbrains_mono_regular.woff")
                .use { it.readBytes() }
        val encoded = Base64.encodeToString(font, Base64.NO_WRAP)
        val style =
            """<style>@font-face{font-family:FixtureMono;src:url(data:font/woff;base64,$encoded)}.label{font-family:FixtureMono;font-size:40px;fill:#00aa00}.marker{animation:slide 8s linear infinite}@keyframes slide{from{transform:translateX(0px)}to{transform:translateX(350px)}}</style>"""
        val source =
            """<svg xmlns="http://www.w3.org/2000/svg" width="400" height="100">$style<text class="label" x="300" y="70">II</text><rect class="marker" x="0" y="0" width="20" height="20" fill="#0000ff"/><rect x="380" y="80" width="20" height="20" fill="#ff0000"/></svg>"""
        val media = mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        showFixture(source, 240, 60, intrinsic, failures, mediaActive = media)
        compose.waitUntil(10_000) {
            compose.mainClock.advanceTimeByFrame()
            intrinsic.get() == 1 &&
                colorBounds(capture()) { r, g, b -> g > .45f && r < .3f && b < .3f } != null
        }
        compose.runOnIdle { media.value = false }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.autoAdvance = true
        val image = capture()
        assertTextAndCorner(image, 400f, 100f)
        compose.runOnIdle { assertTrue(webViews(compose.activity.window.decorView).isEmpty()) }
        assertNotNull(colorBounds(image) { r, g, b -> b > .7f && r < .3f && g < .3f })
        assertEquals(0, failures.get())
    }

    @Test
    fun inlineSvgDocumentUsesConstrainedIntrinsicViewportRatherThanUnboundedHeight() {
        val intrinsic = AtomicInteger()
        val failures = AtomicInteger()
        val content =
            GithubHtmlParser.parse(
                fixture("<set attributeName=\"opacity\" to=\"1\" begin=\"0s\"/>"),
            )
        val client = OkHttpClient()
        compose.setContent {
            KoinIsolatedContext(
                remember { koinApplication { modules(module { single { client } }) } },
            ) {
                GlasmioTheme {
                    val real =
                        rememberNativeMarkdownSlots({ true }, { true }, true, "inline-document")
                    val slots =
                        NativeHtmlSlots(
                            image = { request, modifier ->
                                real.image!!.invoke(
                                    request.copy(
                                        onIntrinsicSize = { w, h ->
                                            request.onIntrinsicSize?.invoke(w, h)
                                            intrinsic.incrementAndGet()
                                        },
                                        onError = { failures.incrementAndGet() },
                                    ),
                                    modifier.testTag("inline-image"),
                                )
                            },
                        )
                    NativeHtmlDocument(
                        content = content,
                        style =
                            HtmlStyles(
                                HtmlPalette(
                                    Color.Black,
                                    Color.Gray,
                                    Color.White,
                                    Color.Blue,
                                    Color.Gray,
                                    Color.White,
                                ),
                            ),
                        slots = slots,
                        modifier =
                            Modifier.width(240.dp).background(Color.White).testTag("document"),
                    )
                }
            }
        }
        compose.waitUntil(10_000) { intrinsic.get() == 1 }
        compose.waitUntil(10_000) {
            colorBounds(compose.onNodeWithTag("inline-image").captureToImage()) { r, g, b ->
                g > .45f && r < .3f && b < .3f
            } != null
        }
        val image = compose.onNodeWithTag("inline-image").captureToImage()
        assertEquals(
            "Inline SVG lost its aspect ratio",
            image.width / 4f,
            image.height.toFloat(),
            2f,
        )
        assertTextAndCorner(image, 400f, 100f)
        val document = compose.onNodeWithTag("document").fetchSemanticsNode().size
        assertTrue(
            "Inline SVG expanded into an unbounded-height document",
            document.height <= document.width / 2,
        )
        assertEquals(0, failures.get())
    }

    @Test
    fun paragraphNativeSvgPaintsWithNonZeroHeight() {
        val intrinsic = AtomicInteger()
        val failures = AtomicInteger()
        val client =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            fixture("""<set attributeName="opacity" to="1" begin="0s"/>""")
                                .toResponseBody("image/svg+xml".toMediaType()),
                        )
                        .build()
                }
                .build()
        compose.setContent {
            KoinIsolatedContext(
                remember { koinApplication { modules(module { single { client } }) } },
            ) {
                GlasmioTheme {
                    val real =
                        rememberNativeMarkdownSlots({ true }, { true }, true, "paragraph-native")
                    val slots =
                        NativeHtmlSlots(
                            image = { request, modifier ->
                                real.image!!.invoke(
                                    request.copy(
                                        onIntrinsicSize = { w, h ->
                                            request.onIntrinsicSize?.invoke(w, h)
                                            intrinsic.incrementAndGet()
                                        },
                                        onError = { failures.incrementAndGet() },
                                    ),
                                    modifier,
                                )
                            },
                        )
                    NativeHtmlDocument(
                        content =
                            GithubHtmlParser.parse(
                                """<p><img src="https://fixture.invalid/anim.svg" alt="anim"></p>""",
                            ),
                        style =
                            HtmlStyles(
                                HtmlPalette(
                                    Color.Black,
                                    Color.Gray,
                                    Color.White,
                                    Color.Blue,
                                    Color.Gray,
                                    Color.White,
                                ),
                            ),
                        slots = slots,
                        modifier =
                            Modifier.width(240.dp).background(Color.White).testTag("document"),
                    )
                }
            }
        }
        compose.waitUntil(10_000) { intrinsic.get() >= 1 }
        compose.waitUntil(10_000) {
            colorBounds(compose.onNodeWithTag("document").captureToImage()) { r, g, b ->
                g > .45f && r < .3f && b < .3f
            } != null
        }
        assertEquals(0, failures.get())
    }

    @Test
    fun sharedProbeContinuesForVisibleImageAndOnlyCancelsAfterLastWaiterLeaves() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val canceled = CountDownLatch(1)
        val requests = AtomicInteger()
        val client =
            OkHttpClient.Builder()
                .eventListener(
                    object : EventListener() {
                        override fun canceled(call: Call) {
                            canceled.countDown()
                        }
                    },
                )
                .addInterceptor { chain ->
                    requests.incrementAndGet()
                    entered.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(fixture().toResponseBody("image/svg+xml".toMediaType()))
                        .build()
                }
                .build()
        val namespace = "shared-" + System.nanoTime()
        fun subscribe() =
            async(start = CoroutineStart.UNDISPATCHED) {
                NativeMarkdownImageCoordinator.resolveRemoteSource(
                    client,
                    namespace,
                    "https://fixture.invalid/probe",
                )
            }
        val prefetch = subscribe()
        try {
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            val visible = subscribe()
            prefetch.cancelAndJoin()
            assertEquals(1L, canceled.count)
            visible.cancelAndJoin()
            assertTrue(canceled.await(2, TimeUnit.SECONDS))
            val retry = subscribe()
            val alsoVisible = subscribe()
            retry.cancelAndJoin()
            release.countDown()
            assertTrue(alsoVisible.await() is NativeMarkdownImageSource.Svg)
            assertEquals(2, requests.get())
        } finally {
            prefetch.cancel()
            release.countDown()
        }
    }

    @Test
    fun disposingPendingSourceCancelsTheUnderlyingOkHttpCall() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val canceled = CountDownLatch(1)
        val client =
            OkHttpClient.Builder()
                .eventListener(
                    object : EventListener() {
                        override fun canceled(call: Call) {
                            canceled.countDown()
                        }
                    },
                )
                .addInterceptor { chain ->
                    entered.countDown()
                    release.await(3, TimeUnit.SECONDS)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(fixture().toResponseBody("image/svg+xml".toMediaType()))
                        .build()
                }
                .build()
        val pending =
            async(Dispatchers.Default) {
                loadNativeMarkdownImageSource(client, "https://fixture.invalid/image")
            }
        try {
            assertTrue("Request never started", entered.await(2, TimeUnit.SECONDS))
            pending.cancelAndJoin()
            assertTrue("Disposal left the network call alive", canceled.await(1, TimeUnit.SECONDS))
        } finally {
            pending.cancel()
            release.countDown()
        }
    }

    @Test
    fun extensionlessSvgUsesSingleBoundedResponseAndRealImageSlot() {
        val requests = AtomicInteger()
        val intrinsic = AtomicInteger()
        val failures = AtomicInteger()
        val client =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    requests.incrementAndGet()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(fixture().toResponseBody("image/svg+xml".toMediaType()))
                        .build()
                }
                .build()
        showFixture(
            null,
            240,
            60,
            intrinsic,
            failures,
            client = client,
            url = "https://fixture.invalid/image",
        )
        compose.waitUntil(10_000) { intrinsic.get() > 0 || failures.get() > 0 }
        assertEquals("requests=${requests.get()}, failures=${failures.get()}", 1, intrinsic.get())
        assertTextAndCorner(capture(), 400f, 100f)
        assertEquals(1, requests.get())
        assertEquals(0, failures.get())
    }

    @Test
    fun sourceRoutingRejectsMalformedAndOversizedSvgWithoutConsumingBitmapBody() = runBlocking {
        suspend fun load(mime: String, source: String, code: Int = 200): NativeMarkdownImageSource {
            val client =
                OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(code)
                            .message("fixture")
                            .body(source.toResponseBody(mime.toMediaType()))
                            .build()
                    }
                    .build()
            return loadNativeMarkdownImageSource(client, "https://fixture.invalid/extensionless")
        }
        assertTrue(load("application/octet-stream", fixture()) is NativeMarkdownImageSource.Svg)
        assertSame(NativeMarkdownImageSource.Bitmap, load("image/png", "PNG"))
        assertSame(NativeMarkdownImageSource.Bitmap, load("image/png", "x".repeat(1_000_001)))
        assertSame(NativeMarkdownImageSource.Failed, load("image/svg+xml", "<svg>"))
        assertSame(NativeMarkdownImageSource.Failed, load("image/svg+xml", "x".repeat(1_000_001)))
        assertSame(NativeMarkdownImageSource.Failed, load("image/svg+xml", fixture(), 500))
    }

    private fun showFixture(
        source: String?,
        width: Int,
        height: Int,
        intrinsic: AtomicInteger,
        failures: AtomicInteger,
        client: OkHttpClient = OkHttpClient(),
        url: String = "",
        portrait: androidx.compose.runtime.MutableState<Boolean> = mutableStateOf(false),
        revision: androidx.compose.runtime.MutableIntState = mutableIntStateOf(0),
        active: androidx.compose.runtime.MutableState<Boolean> = mutableStateOf(true),
        mediaActive: androidx.compose.runtime.MutableState<Boolean> = mutableStateOf(true),
    ) {
        compose.setContent {
            KoinIsolatedContext(
                remember { koinApplication { modules(module { single { client } }) } },
            ) {
                GlasmioTheme {
                    // Deliberately not a resource revision: this redraw must retain animation
                    // state.
                    val redraw = revision.intValue
                    val slots =
                        rememberNativeMarkdownSlots(
                            { active.value },
                            { true },
                            mediaActive.value,
                            "fixture-document",
                        )
                    Box(Modifier.background(Color.White)) {
                        slots.image!!.invoke(
                            NativeHtmlImageRequest(
                                url = url,
                                svg = source,
                                alt = "fixture-$redraw",
                                nodeKey = "fixture-node",
                                onIntrinsicSize = { w, h ->
                                    assertEquals(400, w)
                                    assertEquals(100, h)
                                    intrinsic.incrementAndGet()
                                },
                                onError = { failures.incrementAndGet() },
                            ),
                            Modifier.size(
                                    if (portrait.value) 160.dp else width.dp,
                                    if (portrait.value) 160.dp else height.dp,
                                )
                                .testTag("fixture"),
                        )
                    }
                }
            }
        }
    }

    private fun fixture(animation: String = ""): String =
        """<svg xmlns="http://www.w3.org/2000/svg" width="400" height="100"><style>.label{font-family:sans-serif;font-size:40px;fill:#00aa00}</style><text class="label" x="300" y="70">HI</text><rect x="380" y="80" width="20" height="20" fill="#ff0000"/>$animation</svg>"""

    private fun capture(): ImageBitmap = compose.onNodeWithTag("fixture").captureToImage()

    private fun waitForPaint() {
        compose.waitUntil(10_000) {
            colorBounds(capture()) { r, g, b -> g > .45f && r < .3f && b < .3f } != null
        }
    }

    private fun assertTextAndCorner(image: ImageBitmap, cssWidth: Float, cssHeight: Float) {
        val scale = minOf(image.width / cssWidth, image.height / cssHeight)
        val offsetX = (image.width - cssWidth * scale) / 2
        val offsetY = (image.height - cssHeight * scale) / 2
        val green = colorBounds(image) { r, g, b -> g > .45f && r < .3f && b < .3f }
        assertNotNull("SVG text was clipped or not rendered", green)
        green!!
        assertTrue(
            "Text x coordinate changed: $green",
            green.left in (offsetX + 298 * scale).toInt()..(offsetX + 312 * scale).toInt(),
        )
        assertTrue("Text font size changed: $green", green.height / scale in 22f..38f)
        assertTrue(
            "Text baseline changed: $green",
            green.bottom / scale - offsetY / scale in 65f..73f,
        )
        val red = colorBounds(image) { r, g, b -> r > .7f && g < .3f && b < .3f }
        assertNotNull("Far viewport corner was clipped", red)
        red!!
        assertTrue(
            "Viewport stretched horizontally: $red",
            kotlin.math.abs(red.left - (offsetX + 380 * scale)) <= 2 * scale + 2,
        )
        assertTrue(
            "Viewport stretched vertically: $red",
            kotlin.math.abs(red.top - (offsetY + 80 * scale)) <= 2 * scale + 2,
        )
    }

    private data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val height
            get() = bottom - top + 1
    }

    private fun colorBounds(
        image: ImageBitmap,
        matches: (Float, Float, Float) -> Boolean,
    ): Bounds? {
        val pixels = image.toPixelMap()
        var left = image.width
        var top = image.height
        var right = -1
        var bottom = -1
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val color = pixels[x, y]
            if (matches(color.red, color.green, color.blue)) {
                left = minOf(left, x)
                top = minOf(top, y)
                right = maxOf(right, x)
                bottom = maxOf(bottom, y)
            }
        }
        return if (right < 0) null else Bounds(left, top, right, bottom)
    }

    private fun webViews(view: View): List<WebView> =
        when (view) {
            is WebView -> listOf(view)
            is ViewGroup -> (0 until view.childCount).flatMap { webViews(view.getChildAt(it)) }
            else -> emptyList()
        }
}
