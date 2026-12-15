package moe.yumeyuka.markdown.compose

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import moe.yumeyuka.markdown.core.HtmlElement
import moe.yumeyuka.markdown.core.HtmlSemanticKind
import moe.yumeyuka.markdown.core.HtmlText

/** Read the scroll position only during drawing. Long lines never force recomposition. */
internal fun Modifier.markdownScrollIndicator(state: ScrollState, color: Color) = drawWithContent {
    drawContent()
    val max = state.maxValue
    if (max <= 0 || max == Int.MAX_VALUE || size.width <= 0f) return@drawWithContent
    val width =
        (size.width * size.width / (size.width + max))
            .coerceAtLeast(20.dp.toPx())
            .coerceAtMost(size.width)
    val fraction = state.value.toFloat() / max
    val start =
        (size.width - width) *
            if (layoutDirection == LayoutDirection.Rtl) 1 - fraction else fraction
    drawRoundRect(
        color.copy(alpha = .48f),
        Offset(start, size.height - 3.dp.toPx()),
        Size(width, 2.dp.toPx()),
        CornerRadius(1.dp.toPx()),
    )
}

private val languageClass =
    Regex("(?:highlight-source-|highlight-text-|language-|lang-)([a-zA-Z0-9_+#.-]{1,32})")

internal fun codeLanguage(element: HtmlElement, ancestors: List<Set<String>>): String? {
    when (element.semantic.kind) {
        HtmlSemanticKind.MERMAID -> return "Mermaid"
        HtmlSemanticKind.MATH -> return "LaTeX"
        else -> Unit
    }
    val code = element.children.filterIsInstance<HtmlElement>().firstOrNull { it.tag == "code" }
    val classes =
        sequenceOf(code?.classes().orEmpty(), element.classes()) +
            ancestors.asReversed().asSequence()
    return classes.flatten().firstNotNullOfOrNull {
        languageClass.matchEntire(it)?.groupValues?.get(1)
    }
}

@Composable
internal fun NativeHtmlCode(
    element: HtmlElement,
    context: NativeHtmlRenderContext,
    modifier: Modifier,
    source: String? = null,
) {
    val style = context.style
    val palette = style.palette
    val strings = style.strings
    val scroll = context.layoutCache.scrollState("code:${element.key}")
    var wrapped by context.layoutCache.wrapCode(element.key)
    val code =
        context.copy(
            textStyle = context.cssTypography.codeStyle(),
            inCode = true,
            wrapCode = wrapped,
        )
    val children =
        remember(element, source) {
            if (source == null) element.children else listOf(HtmlText("${element.key}.src", source))
        }
    val raw = remember(element, source) { (source ?: element.textContent()).trimEnd('\n') }
    val language =
        remember(element, context.ancestorClasses) {
            codeLanguage(element, context.ancestorClasses)
        }
    val androidContext = LocalContext.current
    var copied by remember(element.key) { mutableIntStateOf(0) }
    LaunchedEffect(copied) {
        if (copied > 0) {
            delay(1600)
            copied = 0
        }
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(style.spacing.codeRadius))
            .background(palette.codeBackground),
    ) {
        if (strings.copyCode.isNotBlank() && raw.isNotBlank())
            DisableSelection {
                Row(
                    Modifier.fillMaxWidth()
                        .background(palette.textSecondary.copy(alpha = .065f))
                        .padding(start = style.spacing.codePadding, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        language.orEmpty(),
                        Modifier.weight(1f),
                        style = code.textStyle.copy(color = palette.textSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (strings.wrapCode.isNotBlank())
                        CodeAction(
                            context,
                            "text-wrap",
                            if (wrapped) strings.unwrapCode else strings.wrapCode,
                            wrapped,
                        ) {
                            wrapped = !wrapped
                        }
                    CodeAction(
                        context,
                        if (copied > 0) "check" else "copy",
                        if (copied > 0) strings.copiedCode.ifBlank { strings.copyCode }
                        else strings.copyCode,
                        copied > 0,
                    ) {
                        val manager = androidContext.getSystemService(ClipboardManager::class.java)
                        manager?.setPrimaryClip(ClipData.newPlainText(strings.copyCode, raw))
                        copied++
                    }
                }
            }
        val scrolling =
            if (wrapped) Modifier
            else
                Modifier.markdownScrollIndicator(scroll, palette.textSecondary)
                    .horizontalScroll(scroll)
        Box(Modifier.fillMaxWidth().then(scrolling)) {
            NativeHtmlText(
                children,
                code,
                Modifier.padding(style.spacing.codePadding),
                preserveWhitespace = true,
            )
        }
    }
}

@Composable
private fun CodeAction(
    context: NativeHtmlRenderContext,
    icon: String,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val palette = context.style.palette
    val tint = if (active) palette.link else palette.textSecondary
    Box(
        Modifier.size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val slot = context.slots.icon
        if (slot != null)
            slot(
                NativeHtmlIconRequest(name = icon, tint = tint, size = 17.dp),
                Modifier.size(17.dp),
            )
        else
            BasicText(
                when (icon) {
                    "text-wrap" -> "↵"
                    "check" -> "✓"
                    else -> "⧉"
                },
                style = context.textStyle.copy(color = tint),
            )
    }
}
