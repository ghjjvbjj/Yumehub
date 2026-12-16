package moe.yumeyuka.markdown.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import moe.yumeyuka.markdown.core.HtmlElement
import moe.yumeyuka.markdown.core.MathExpression
import moe.yumeyuka.markdown.core.parseMathExpression

/** Each child is positioned relative to its mathematical axis, not the top of its parent. */
internal class FormulaBox(
    val width: Float,
    val above: Float,
    val below: Float,
    val paint: DrawScope.(Float, Float) -> Unit,
) {
    val height
        get() = above + below
}

private class FormulaLayout(val measurer: TextMeasurer, val color: Color, val pxPerSp: Float) {
    fun layout(term: MathExpression, size: Float): FormulaBox {
        val em = size * pxPerSp
        val gap = em * .12f
        val small = (size * .72f).coerceAtLeast(9f)
        return when (term) {
            is MathExpression.Text -> {
                val result =
                    measurer.measure(
                        term.value,
                        TextStyle(color = color, fontSize = size.sp, fontFamily = FontFamily.Serif),
                        softWrap = false,
                    )
                val axis = result.firstBaseline - em * .28f
                FormulaBox(result.size.width.toFloat(), axis, result.size.height - axis) { x, y ->
                    drawText(result, topLeft = Offset(x, y - axis))
                }
            }
            is MathExpression.Row -> {
                val parts = term.items.map { layout(it, size) }
                FormulaBox(
                    parts.sumOf { it.width.toDouble() }.toFloat(),
                    parts.maxOf { it.above },
                    parts.maxOf { it.below },
                ) { x, y ->
                    var left = x
                    for (part in parts) {
                        part.paint(this, left, y)
                        left += part.width
                    }
                }
            }
            is MathExpression.Scripts -> {
                val base = layout(term.base, size)
                val upper = term.upper?.let { layout(it, small) }
                val lower = term.lower?.let { layout(it, small) }
                val rise = maxOf(base.above * .7f, (upper?.below ?: 0f) + gap)
                val drop = maxOf(base.below * .7f, (lower?.above ?: 0f) + gap)
                FormulaBox(
                    base.width + maxOf(upper?.width ?: 0f, lower?.width ?: 0f),
                    maxOf(base.above, upper?.let { rise + it.above } ?: 0f),
                    maxOf(base.below, lower?.let { drop + it.below } ?: 0f),
                ) { x, y ->
                    base.paint(this, x, y)
                    upper?.paint?.invoke(this, x + base.width, y - rise)
                    lower?.paint?.invoke(this, x + base.width, y + drop)
                }
            }
            is MathExpression.Fraction -> {
                val top = layout(term.top, maxOf(10f, size * .9f))
                val bottom = layout(term.bottom, maxOf(10f, size * .9f))
                val w = maxOf(top.width, bottom.width) + 4 * gap
                FormulaBox(w, top.height + gap, bottom.height + gap) { x, y ->
                    top.paint(this, x + (w - top.width) / 2, y - gap - top.below)
                    bottom.paint(this, x + (w - bottom.width) / 2, y + gap + bottom.above)
                    drawLine(color, Offset(x + gap, y), Offset(x + w - gap, y), em * .055f)
                }
            }
            is MathExpression.Root -> {
                val body = layout(term.body, size)
                val width = body.width + em
                FormulaBox(width, body.above + gap * 2, body.below) { x, y ->
                    val top = y - body.above - gap
                    val path =
                        listOf(
                            Offset(x, y),
                            Offset(x + em * .18f, y - gap),
                            Offset(x + em * .42f, y + body.below - gap),
                            Offset(x + em * .75f, top),
                            Offset(x + width, top),
                        )
                    path.zipWithNext { a, b -> drawLine(color, a, b, em * .06f) }
                    body.paint(this, x + em * .85f, y)
                }
            }
        }
    }
}

@Composable
internal fun rememberFormula(source: String, context: NativeHtmlRenderContext): FormulaBox? {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val color = context.style.palette.textPrimary
    val size = context.textStyle.fontSize.value.takeIf { it.isFinite() }?.coerceIn(12f, 32f) ?: 16f
    return remember(source, measurer, density, color, size) {
        parseMathExpression(source)?.let {
            FormulaLayout(measurer, color, with(density) { 1.sp.toPx() }).layout(it, size)
        }
    }
}

@Composable
internal fun FormulaCanvas(source: String, box: FormulaBox, modifier: Modifier) {
    Canvas(modifier.semantics { contentDescription = source }) {
        scale(minOf(size.width / box.width, size.height / box.height), pivot = Offset.Zero) {
            box.paint(this, 0f, box.above)
        }
    }
}

@Composable
internal fun NativeMath(
    element: HtmlElement,
    context: NativeHtmlRenderContext,
    modifier: Modifier,
) {
    val source = element.semantic.math?.source.orEmpty()
    val box = rememberFormula(source, context)
    if (box == null || box.width > 24000 || box.height > 10000) {
        NativeHtmlCode(element = element, context = context, modifier = modifier, source = source)
        return
    }
    Box(modifier.horizontalScroll(rememberScrollState())) {
        with(LocalDensity.current) {
            FormulaCanvas(source, box, Modifier.size(box.width.toDp(), box.height.toDp()))
        }
    }
}
