package moe.yumeyuka.markdown.compose

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntSize
import moe.yumeyuka.markdown.core.HtmlDocument
import moe.yumeyuka.markdown.core.HtmlElement

/** 正文拥有自己的选择容器；页面宿主负责纵向滚动，渲染器不再嵌套滚动。 */
@Composable
fun NativeHtmlDocument(
    content: HtmlDocument,
    style: HtmlStyles,
    modifier: Modifier = Modifier,
    actions: NativeHtmlActions = NativeHtmlActions(),
    slots: NativeHtmlSlots = NativeHtmlSlots(),
    scrollToAnchor: String? = null,
    maxViewportHeightPx: Int = Int.MAX_VALUE,
    documentRevision: Any? = null,
    hostedSelection: Boolean = false,
) {
    require(maxViewportHeightPx > 0)
    val documentModifier =
        if (maxViewportHeightPx < Int.MAX_VALUE) {
            val maxHeight = with(LocalDensity.current) { maxViewportHeightPx.toDp() }
            modifier.heightIn(max = maxHeight)
        } else {
            modifier
        }
    NativeHtmlContainer(
        content = content,
        style = style,
        modifier = documentModifier,
        actions = actions,
        slots = slots,
        scrollToAnchor = scrollToAnchor,
        contentPadding = PaddingValues(),
        documentRevision = documentRevision,
        hostedSelection = hostedSelection,
    )
}

/** 预览的高度由宿主固定，正文在视口内按顶层块虚拟化滚动，避免长文档触及单节点高度限制。 */
@Composable
fun NativeHtmlViewport(
    content: HtmlDocument,
    style: HtmlStyles,
    modifier: Modifier = Modifier,
    actions: NativeHtmlActions = NativeHtmlActions(),
    slots: NativeHtmlSlots = NativeHtmlSlots(),
    contentPadding: PaddingValues = PaddingValues(),
    scrollToAnchor: String? = null,
    documentRevision: Any? = null,
    listState: LazyListState = rememberLazyListState(),
    tools: (@Composable (NativeHtmlBlocksState) -> Unit)? = null,
) {
    val latestActions by rememberUpdatedState(actions)
    var ready by remember(content, documentRevision) { mutableStateOf(false) }
    var requestedAnchor by
        remember(content, documentRevision, scrollToAnchor) { mutableStateOf(scrollToAnchor) }
    var anchorRequestVersion by remember { mutableIntStateOf(0) }
    val openAnchor: (String) -> Unit =
        remember(content, documentRevision, scrollToAnchor) {
            { anchor ->
                requestedAnchor = anchor
                anchorRequestVersion++
            }
        }
    val blocksState =
        rememberNativeHtmlBlocksState(
            content = content,
            style = style,
            actions = actions,
            slots = slots,
            onOpenAnchor = openAnchor,
            documentRevision = documentRevision,
        )
    LaunchedEffect(
        content,
        documentRevision,
        scrollToAnchor,
        requestedAnchor,
        anchorRequestVersion,
    ) {
        val anchor = requestedAnchor ?: return@LaunchedEffect
        blocksState.expandAncestorsForAnchor(anchor)
        val index = blocksState.resolveAnchorIndex(anchor) ?: return@LaunchedEffect
        listState.animateScrollToItem(index)
    }
    tools?.invoke(blocksState)
    SelectionContainer(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = contentPadding,
            modifier =
                Modifier.fillMaxSize()
                    .testTag("native-html:viewport-scroll")
                    .onGloballyPositioned { coordinates ->
                        if (!ready && coordinates.size.width > 0 && coordinates.size.height > 0) {
                            ready = true
                            latestActions.onReady?.invoke()
                        }
                    },
        ) {
            items(
                count = blocksState.slices.size,
                key = { blocksState.slices[it].key },
                contentType = { blocksState.contentType(it) },
            ) { index ->
                NativeHtmlBlockItem(blocksState, index, hostedSelection = true)
            }
        }
    }
}

@Composable
private fun NativeHtmlContainer(
    content: HtmlDocument,
    style: HtmlStyles,
    modifier: Modifier,
    actions: NativeHtmlActions,
    slots: NativeHtmlSlots,
    scrollToAnchor: String?,
    contentPadding: PaddingValues,
    documentRevision: Any?,
    hostedSelection: Boolean,
) {
    val expanded = remember(content, documentRevision) { mutableStateMapOf<String, Boolean>() }
    val requesters =
        remember(content, documentRevision) { mutableMapOf<String, BringIntoViewRequester>() }
    val layoutCache = remember(content, documentRevision) { NativeHtmlLayoutCache() }
    val density = LocalDensity.current
    val cssTypography =
        remember(style, density.density, density.fontScale) { HtmlCssTypography(style, density) }
    val minimumHeight = with(density) { 1.toDp() }
    val latestActions by rememberUpdatedState(actions)
    var ready by remember(content, documentRevision) { mutableStateOf(false) }
    var requestedAnchor by
        remember(content, documentRevision, scrollToAnchor) { mutableStateOf(scrollToAnchor) }
    var anchorRequestVersion by remember { mutableIntStateOf(0) }
    val openAnchor: (String) -> Unit =
        remember(content, documentRevision, scrollToAnchor) {
            { anchor ->
                requestedAnchor = anchor
                anchorRequestVersion++
            }
        }
    LaunchedEffect(
        content,
        documentRevision,
        scrollToAnchor,
        requestedAnchor,
        anchorRequestVersion,
    ) {
        val target = requestedAnchor?.let(content::resolveAnchor) ?: return@LaunchedEffect
        // 锚点位于折叠内容时先展开祖先；等实际布局完成后再向父容器请求可见。
        target.ancestorKeys.forEach { expanded[it] = true }
        withFrameNanos {}
        withFrameNanos {}
        requesters[target.nodeKey]?.bringIntoView()
    }
    BoxWithConstraints(
        modifier =
            modifier.fillMaxWidth().heightIn(min = minimumHeight).onGloballyPositioned { coordinates
                ->
                if (!ready && coordinates.size.width > 0 && coordinates.size.height > 0) {
                    ready = true
                    latestActions.onReady?.invoke()
                }
            },
        propagateMinConstraints = true,
    ) {
        val viewportWidthCssPx = maxWidth.value
        val context =
            remember(
                style,
                actions,
                slots,
                expanded,
                requesters,
                openAnchor,
                viewportWidthCssPx,
                cssTypography,
                layoutCache,
            ) {
                NativeHtmlRenderContext(
                    style,
                    actions,
                    slots,
                    expanded,
                    requesters,
                    cssTypography.bodyStyle(),
                    openAnchor,
                    viewportWidthCssPx = viewportWidthCssPx,
                    cssTypography = cssTypography,
                    layoutCache = layoutCache,
                )
            }
        val documentBody: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().padding(contentPadding)) {
                NativeHtmlChildren(content.children, context)
            }
        }
        if (hostedSelection) documentBody() else SelectionContainer { documentBody() }
    }
}

/** 文档级缓存：跨 LazyColumn 回收保留图片固有尺寸、横滑位置与制表符宽度，且按 key 隔离状态通知。 */
@Stable
internal class NativeHtmlLayoutCache {
    private val imageSizes = HashMap<String, MutableState<IntSize?>>()
    private val wrappedCode = HashMap<String, MutableState<Boolean>>()

    fun wrapCode(key: String) = wrappedCode.getOrPut(key) { mutableStateOf(false) }

    private val scrollStates = HashMap<String, ScrollState>()
    private val tabWidthMaps = HashMap<String, SnapshotStateMap<String, Float>>()

    fun imageSizeState(key: String, initial: IntSize? = null): MutableState<IntSize?> =
        imageSizes.getOrPut(key) { mutableStateOf(initial) }

    fun scrollState(key: String): ScrollState = scrollStates.getOrPut(key) { ScrollState(0) }

    fun tabWidths(key: String): SnapshotStateMap<String, Float> =
        tabWidthMaps.getOrPut(key) { mutableStateMapOf() }
}

internal data class NativeHtmlRenderContext(
    val style: HtmlStyles,
    val actions: NativeHtmlActions,
    val slots: NativeHtmlSlots,
    val expandedDetails: MutableMap<String, Boolean>,
    val anchorRequesters: MutableMap<String, BringIntoViewRequester>,
    val textStyle: TextStyle,
    val onOpenAnchor: (String) -> Unit,
    val viewportWidthCssPx: Float,
    val cssTypography: HtmlCssTypography,
    val ancestorClasses: List<Set<String>> = emptyList(),
    val alertKind: String? = null,
    val listDepth: Int = 0,
    val inCode: Boolean = false,
    val wrapCode: Boolean = false,
    val inHeading: Boolean = false,
    val excludedImageKeys: Set<String> = emptySet(),
    val textExclusion: NativeHtmlTextExclusion? = null,
    val allowSubcompose: Boolean = true,
    val layoutCache: NativeHtmlLayoutCache = NativeHtmlLayoutCache(),
)

@Composable
internal fun nativeHtmlNodeModifier(
    element: HtmlElement,
    context: NativeHtmlRenderContext,
    modifier: Modifier = Modifier,
): Modifier {
    val id = element.attr("data-fixture-id") ?: element.attr("id") ?: element.key
    val tagged = modifier.testTag("html:$id")
    if (element.semantic.anchorNames.isEmpty()) return tagged
    val requester = remember(element.key) { BringIntoViewRequester() }
    DisposableEffect(element.key, context.anchorRequesters) {
        context.anchorRequesters[element.key] = requester
        onDispose {
            if (context.anchorRequesters[element.key] === requester) {
                context.anchorRequesters.remove(element.key)
            }
        }
    }
    return tagged.bringIntoViewRequester(requester)
}

internal fun HtmlElement.classes(): Set<String> {
    val raw = attr("class") ?: return emptySet()
    val len = raw.length
    var i = 0
    while (i < len && raw[i].isAsciiSpace()) i++
    if (i >= len) return emptySet()
    val result = LinkedHashSet<String>()
    while (i < len) {
        val start = i
        while (i < len && !raw[i].isAsciiSpace()) i++
        result.add(raw.substring(start, i))
        while (i < len && raw[i].isAsciiSpace()) i++
    }
    return result
}

internal fun HtmlElement.cssProperty(name: String): String? {
    val raw = attr("style") ?: return null
    val targetLen = name.length
    val len = raw.length
    var matched: String? = null
    var pos = 0
    while (pos < len) {
        val semi = raw.indexOf(';', pos).let { if (it < 0) len else it }
        val colon = raw.indexOf(':', pos)
        if (colon in pos until semi) {
            var kStart = pos
            var kEnd = colon
            while (kStart < kEnd && raw[kStart].isWhitespace()) kStart++
            while (kEnd > kStart && raw[kEnd - 1].isWhitespace()) kEnd--
            if (
                kEnd - kStart == targetLen &&
                    raw.regionMatches(kStart, name, 0, targetLen, ignoreCase = true)
            ) {
                var vStart = colon + 1
                var vEnd = semi
                while (vStart < vEnd && raw[vStart].isWhitespace()) vStart++
                while (vEnd > vStart && raw[vEnd - 1].isWhitespace()) vEnd--
                matched = raw.substring(vStart, vEnd)
            }
        }
        pos = semi + 1
    }
    return matched
}

internal fun HtmlElement.cssDimension(name: String): Float? =
    (cssProperty(name) ?: attr(name))?.trim()?.removeSuffix("px")?.toFloatOrNull()

internal fun HtmlElement.isHidden(dark: Boolean): Boolean {
    if (attr("hidden") != null) return true
    if (cssProperty("display") == "none" || cssProperty("visibility") == "hidden") return true
    if (hasClass("anchor") || hasClass("email-hidden-toggle") || hasClass("email-hidden-reply")) {
        return true
    }
    val target = attr("href") ?: attr("src")
    if (dark && target?.endsWith("#gh-light-mode-only") == true) return true
    if (!dark && target?.endsWith("#gh-dark-mode-only") == true) return true
    return false
}

private fun Char.isAsciiSpace(): Boolean =
    this == ' ' || this == '\t' || this == '\r' || this == '\n'
