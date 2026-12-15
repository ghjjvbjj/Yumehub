package moe.yumeyuka.markdown.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import moe.yumeyuka.markdown.core.HtmlElement
import moe.yumeyuka.markdown.core.resolveSvgIntrinsicDimensions

/**
 * 内联 SVG 交给宿主的图片槽位解码：库只序列化已清洗的标记，不依赖具体图片客户端。
 *
 * 尺寸优先取 `width`/`height`，其次按 `viewBox` 比例推导，没有固有尺寸时由调用方的占位约束决定。
 */
@Composable
internal fun NativeHtmlSvg(
    element: HtmlElement,
    context: NativeHtmlRenderContext,
    modifier: Modifier = Modifier,
    inline: Boolean = true,
    onIntrinsicSize: ((width: Int, height: Int) -> Unit)? = null,
) {
    val slot = context.slots.image
    val markup = remember(element) { element.svgMarkup() }
    val intrinsic = remember(element) { resolveSvgIntrinsicDimensions(element) }
    if (slot == null || markup == null) {
        NativeHtmlFailure(
            element.key,
            if (slot == null) "SVG_SLOT_REQUIRED" else "SVG_MARKUP_UNSUPPORTED",
            "The host must provide an image slot that can decode inline SVG",
            context,
            modifier,
        )
        return
    }
    val request =
        NativeHtmlImageRequest(
            url = "",
            alt = element.attr("aria-label") ?: element.attr("title"),
            title = element.attr("title"),
            width = intrinsic?.first,
            height = intrinsic?.second,
            inline = inline,
            svg = markup,
            onIntrinsicSize = onIntrinsicSize,
            onError = { message ->
                context.actions.onError?.invoke(
                    HtmlRenderIssue(element.key, "SVG_LOAD_FAILED", message),
                )
            },
            nodeKey = element.key,
        )
    if (inline) {
        Box(modifier, propagateMinConstraints = true) { slot(request, Modifier.fillMaxSize()) }
    } else if (intrinsic == null) {
        Box(modifier, propagateMinConstraints = true) { slot(request, Modifier) }
    } else {
        val cssWidth = intrinsic.first
        val cssHeight = intrinsic.second
        val renderSvg:
            @Composable
            (androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp) -> Unit =
            { minWidth, maxWidth ->
                val density = LocalDensity.current
                val maxWidthLimit =
                    element
                        .nativeHtmlCssLength(
                            "max-width",
                            maxWidth,
                            context.textStyle.fontSize,
                            density,
                        )
                        ?.let { minOf(it, maxWidth) } ?: maxWidth
                val requestedWidth =
                    element.nativeHtmlCssLength(
                        "width",
                        maxWidth,
                        context.textStyle.fontSize,
                        density,
                    )
                        ?: element
                            .nativeHtmlCssLength(
                                "height",
                                maxWidth,
                                context.textStyle.fontSize,
                                density,
                            )
                            ?.times(cssWidth / cssHeight)
                        ?: cssWidth.dp
                val width = requestedWidth.coerceIn(minWidth, maxOf(minWidth, maxWidthLimit))
                slot(request, Modifier.size(width, width * (cssHeight / cssWidth)))
            }
        if (context.allowSubcompose) {
            BoxWithConstraints(modifier, propagateMinConstraints = true) {
                renderSvg(minWidth, maxWidth)
            }
        } else {
            val fallbackWidth =
                context.viewportWidthCssPx.takeIf { it.isFinite() && it > 0f }?.dp ?: 320.dp
            Box(modifier, propagateMinConstraints = true) { renderSvg(0.dp, fallbackWidth) }
        }
    }
}

@Composable
internal fun NativeHtmlFailure(
    nodeKey: String,
    code: String,
    message: String,
    context: NativeHtmlRenderContext,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(nodeKey, code, message) {
        context.actions.onError?.invoke(HtmlRenderIssue(nodeKey, code, message))
    }
    DisableSelection {
        BasicText(
            context.style.strings.renderingFailed.ifBlank {
                context.style.strings.unsupportedContent
            },
            modifier
                .heightIn(min = 1.dp)
                .background(context.style.palette.codeBackground)
                .testTag("html-engine:$nodeKey:failed"),
            style = context.textStyle.copy(color = context.style.palette.textSecondary),
        )
    }
}
