package moe.yumeyuka.markdown.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.yumeyuka.markdown.core.HtmlDocument
import moe.yumeyuka.markdown.core.HtmlElement
import moe.yumeyuka.markdown.core.HtmlNode
import moe.yumeyuka.markdown.core.HtmlSemanticKind

/** 一个可独立虚拟化的顶层块切片，保留从纯结构容器继承的对齐、方向、类名与锚点归属。 */
@Immutable
data class NativeHtmlBlockSlice(
    val key: String,
    val nodes: List<HtmlNode>,
    val anchorKeys: Set<String>,
    val ancestorAlign: TextAlign? = null,
    val ancestorDirection: TextDirection? = null,
    val ancestorClasses: List<Set<String>> = emptyList(),
    val floatGroup: Boolean = false,
    val listContinuation: Boolean = false,
)

private val PureFlowContainerTags = setOf("div", "article", "section", "main", "center")
private val NonUnwrappableFlowClasses =
    setOf(
        "rounded",
        "tlb",
        "tlb-border",
        "tlb-rounded-header",
        "tlb-text",
        "d-flex",
        "highlight",
        "markdown-heading",
        "my-2",
    )

private fun HtmlElement.isUnwrappableFlowContainer(dark: Boolean): Boolean {
    if (semantic.kind != HtmlSemanticKind.GENERIC) return false
    if (tag !in PureFlowContainerTags) return false
    if (classes().any { it in NonUnwrappableFlowClasses } || cssProperty("display") == "flex") {
        return false
    }
    return children.any { it !is HtmlElement || !it.isHidden(dark) }
}

/** 将文档拆分为顶层可虚拟化切片；纯结构容器会展开，浮图上下文保持在同一切片内以维持图文绕排。 */
fun nativeHtmlBlockSlices(document: HtmlDocument, dark: Boolean): List<NativeHtmlBlockSlice> {
    val result = mutableListOf<NativeHtmlBlockSlice>()
    val pendingAnchors = linkedSetOf<String>()
    val targets = document.anchors.values.mapTo(hashSetOf()) { it.nodeKey }

    // Only id/name targets can be resolved. Plain paragraphs need no per-node index.
    fun sliceAnchors(nodes: List<HtmlNode>): Set<String> {
        if (targets.isEmpty()) return emptySet()
        fun collect(node: HtmlNode) {
            if (node !is HtmlElement) return
            if (node.key in targets) pendingAnchors.add(node.key)
            node.children.forEach { collect(it) }
        }
        nodes.forEach { collect(it) }
        val keys = pendingAnchors.toSet()
        pendingAnchors.clear()
        return keys
    }

    fun emit(
        nodes: List<HtmlNode>,
        align: TextAlign?,
        direction: TextDirection?,
        classes: List<Set<String>>,
    ) {
        val visible = nodes.filterNot { it is HtmlElement && it.isHidden(dark) }
        val groups = htmlFlowGroups(visible)
        if (groups.isEmpty()) return
        if (groups.any { nativeHtmlFloatImages(it, dark).isNotEmpty() }) {
            result +=
                NativeHtmlBlockSlice(
                    key = "float:${groups.first().first().key}",
                    nodes = visible,
                    anchorKeys = sliceAnchors(visible),
                    ancestorAlign = align,
                    ancestorDirection = direction,
                    ancestorClasses = classes,
                    floatGroup = true,
                )
            return
        }
        groups.forEach { group ->
            val element = group.singleOrNull() as? HtmlElement
            if (element != null && element.isUnwrappableFlowContainer(dark)) {
                if (element.key in targets) pendingAnchors.add(element.key)
                val nextAlign = nativeHtmlTextAlign(element) ?: align
                val nextDirection =
                    when (element.attr("dir")) {
                        "rtl" -> TextDirection.Rtl
                        "ltr" -> TextDirection.Ltr
                        else -> direction
                    }
                val nextClasses = classes.plusElement(element.classes())
                emit(element.children, nextAlign, nextDirection, nextClasses)
            } else {
                val chunks =
                    if (element?.tag == "ol" || element?.tag == "ul") element.listChunks(16)
                    else null
                fun appendSlice(nodes: List<HtmlNode>, continuation: Boolean) {
                    result +=
                        NativeHtmlBlockSlice(
                            key = nodes.first().key,
                            nodes = nodes,
                            anchorKeys = sliceAnchors(nodes),
                            ancestorAlign = align,
                            ancestorDirection = direction,
                            ancestorClasses = classes,
                            listContinuation = continuation,
                        )
                }
                if (chunks == null) appendSlice(group, false)
                else chunks.forEachIndexed { i, chunk -> appendSlice(listOf(chunk), i > 0) }
            }
        }
    }

    emit(document.children, null, null, emptyList())
    if (pendingAnchors.isNotEmpty() && result.isNotEmpty()) {
        val last = result.last()
        result[result.lastIndex] = last.copy(anchorKeys = last.anchorKeys + pendingAnchors)
    }
    return result
}

fun resolveNativeHtmlAnchorSliceIndex(
    document: HtmlDocument,
    slices: List<NativeHtmlBlockSlice>,
    anchor: String,
): Int? {
    val target = document.resolveAnchor(anchor) ?: return null
    val index = slices.indexOfFirst { target.nodeKey in it.anchorKeys }
    return index.takeIf { it >= 0 }
}

/** 供宿主 LazyColumn 复用的已解析块级渲染状态。 */
@Stable
class NativeHtmlBlocksState
internal constructor(
    val document: HtmlDocument,
    val style: HtmlStyles,
    val slices: List<NativeHtmlBlockSlice>,
    internal val baseContext: NativeHtmlRenderContext,
    internal val expandedDetails: MutableMap<String, Boolean>,
) {
    fun resolveAnchorIndex(anchor: String): Int? =
        resolveNativeHtmlAnchorSliceIndex(document, slices, anchor)

    fun expandHeading(heading: NativeHtmlHeading) {
        heading.details.forEach { expandedDetails[it] = true }
    }

    fun expandAncestorsForAnchor(anchor: String) {
        val target = document.resolveAnchor(anchor) ?: return
        target.ancestorKeys.forEach { expandedDetails[it] = true }
    }

    fun contentType(index: Int): String {
        val slice = slices.getOrNull(index) ?: return "markdown-empty"
        if (slice.floatGroup) return "markdown-float"
        val element = slice.nodes.singleOrNull() as? HtmlElement ?: return "markdown-text"
        return when {
            element.semantic.kind != HtmlSemanticKind.GENERIC ->
                "markdown-${element.semantic.kind.name}"
            element.isNativeBlock() -> "markdown-${element.tag}"
            else -> "markdown-text"
        }
    }
}

@Composable
fun rememberNativeHtmlBlocksState(
    content: HtmlDocument,
    style: HtmlStyles,
    actions: NativeHtmlActions = NativeHtmlActions(),
    slots: NativeHtmlSlots = NativeHtmlSlots(),
    onOpenAnchor: (String) -> Unit = {},
    documentRevision: Any? = null,
): NativeHtmlBlocksState {
    val density = LocalDensity.current
    val viewportWidthCssPx = LocalConfiguration.current.screenWidthDp.toFloat().coerceAtLeast(1f)
    val expanded = remember(content, documentRevision) { mutableStateMapOf<String, Boolean>() }
    val requesters =
        remember(content, documentRevision) { mutableMapOf<String, BringIntoViewRequester>() }
    val layoutCache = remember(content, documentRevision) { NativeHtmlLayoutCache() }
    val cssTypography =
        remember(style, density.density, density.fontScale) { HtmlCssTypography(style, density) }
    val slices =
        remember(content, style.palette.isDark) {
            nativeHtmlBlockSlices(content, style.palette.isDark)
        }
    val baseContext =
        remember(
            style,
            actions,
            slots,
            expanded,
            requesters,
            layoutCache,
            cssTypography,
            onOpenAnchor,
            viewportWidthCssPx,
        ) {
            NativeHtmlRenderContext(
                style = style,
                actions = actions,
                slots = slots,
                expandedDetails = expanded,
                anchorRequesters = requesters,
                textStyle = cssTypography.bodyStyle(),
                onOpenAnchor = onOpenAnchor,
                viewportWidthCssPx = viewportWidthCssPx,
                cssTypography = cssTypography,
                layoutCache = layoutCache,
            )
        }
    return remember(content, style, slices, baseContext, expanded) {
        NativeHtmlBlocksState(
            document = content,
            style = style,
            slices = slices,
            baseContext = baseContext,
            expandedDetails = expanded,
        )
    }
}

@Composable
private fun NativeHtmlBlockSlice.sliceMargins(context: NativeHtmlRenderContext): Pair<Dp, Dp> {
    if (floatGroup) return 0.dp to 0.dp
    val element = nodes.singleOrNull() as? HtmlElement
    return element?.takeIf(HtmlElement::isNativeBlock)?.nativeMargins(context) ?: (0.dp to 0.dp)
}

/** 渲染单个顶层块切片；外层已托管 SelectionContainer 时直接参与跨块连续划选。 */
@Composable
fun NativeHtmlBlockItem(
    state: NativeHtmlBlocksState,
    index: Int,
    modifier: Modifier = Modifier,
    hostedSelection: Boolean = false,
) {
    val slice = state.slices.getOrNull(index) ?: return
    val baseContext = state.baseContext
    val sliceContext =
        remember(baseContext, slice) {
            var ctx = baseContext
            var accumulatedAncestors = emptyList<Set<String>>()
            slice.ancestorClasses.forEach { classSet ->
                ctx =
                    ctx.withInlineStyle(
                        state.style.inlineStyleForClasses(classSet, accumulatedAncestors),
                    )
                accumulatedAncestors = accumulatedAncestors.plusElement(classSet)
            }
            ctx.copy(
                textStyle =
                    ctx.textStyle.copy(
                        textAlign = slice.ancestorAlign ?: ctx.textStyle.textAlign,
                        textDirection = slice.ancestorDirection ?: ctx.textStyle.textDirection,
                    ),
                ancestorClasses = slice.ancestorClasses,
            )
        }
    val topGap =
        if (index == 0) 0.dp
        else if (slice.listContinuation) {
            sliceContext.cssTypography.emSpacing(
                sliceContext.textStyle.fontSize,
                state.style.spacing.listItemGapEm,
            )
        } else {
            val previousBottom = state.slices[index - 1].sliceMargins(baseContext).second
            val currentTop = slice.sliceMargins(sliceContext).first
            maxOf(previousBottom, currentTop)
        }
    val blockContent: @Composable (Modifier) -> Unit = { columnModifier ->
        Column(columnModifier.fillMaxWidth()) {
            if (topGap > 0.dp) Spacer(Modifier.height(topGap))
            if (slice.floatGroup) {
                val floatGroups = remember(slice.nodes) { htmlFlowGroups(slice.nodes) }
                NativeHtmlFloatFlow(
                    groups = floatGroups,
                    context = sliceContext,
                    modifier = Modifier.fillMaxWidth(),
                    trimEdges = true,
                )
            } else {
                val element = slice.nodes.singleOrNull() as? HtmlElement
                if (element != null && element.isNativeBlock()) {
                    NativeHtmlBlock(element, sliceContext)
                } else {
                    NativeHtmlText(slice.nodes, sliceContext, Modifier.fillMaxWidth())
                }
            }
        }
    }
    if (hostedSelection) {
        blockContent(modifier)
    } else {
        SelectionContainer(modifier = modifier.fillMaxWidth()) { blockContent(Modifier) }
    }
}

/** Positions use actual viewport slices, including headings without an explicit HTML anchor. */
@Immutable
data class NativeHtmlHeading(
    val title: String,
    val level: Int,
    val block: Int,
    val details: List<String>,
)

fun nativeHtmlHeadings(slices: List<NativeHtmlBlockSlice>, dark: Boolean): List<NativeHtmlHeading> =
    buildList {
        fun visit(node: HtmlNode, block: Int, details: List<String>) {
            if (
                node !is HtmlElement ||
                    node.isHidden(dark) ||
                    node.tag == "pre" ||
                    node.tag == "code" ||
                    node.tag == "svg"
            )
                return
            if (node.tag.length == 2 && node.tag[0] == 'h' && node.tag[1] in '1'..'6') {
                val title = node.textContent().trim().take(240)
                if (title.isNotBlank())
                    add(NativeHtmlHeading(title, node.tag[1].digitToInt(), block, details))
                return
            }
            val parents = if (node.tag == "details") details + node.key else details
            node.children.forEach { visit(it, block, parents) }
        }
        slices.forEachIndexed { index, slice ->
            slice.nodes.forEach { visit(it, index, emptyList()) }
        }
    }
