package moe.yumeyuka.markdown.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import moe.yumeyuka.markdown.core.HtmlElement
import moe.yumeyuka.markdown.core.MermaidDiagram.Direction
import moe.yumeyuka.markdown.core.MermaidDiagram.Shape
import moe.yumeyuka.markdown.core.parseMermaidDiagram

@Composable
internal fun NativeMermaid(
    element: HtmlElement,
    context: NativeHtmlRenderContext,
    modifier: Modifier,
) {
    val source = element.semantic.mermaid?.source.orEmpty()
    val diagram = remember(source) { parseMermaidDiagram(source) }
    if (diagram == null) {
        NativeHtmlCode(element = element, context = context, modifier = modifier, source = source)
        return
    }
    val palette = context.style.palette
    val density = LocalDensity.current
    val unit = density.density
    val measurer = rememberTextMeasurer()
    val labels =
        remember(diagram, measurer, palette) {
            (diagram.nodes.map { it.label } + diagram.edges.map { it.label })
                .distinct()
                .associateWith {
                    measurer.measure(
                        it,
                        TextStyle(color = palette.textPrimary, fontSize = 14.sp),
                        softWrap = false,
                    )
                }
        }
    val sequence = diagram.direction == Direction.SEQUENCE
    val horizontal = diagram.direction in setOf(Direction.LR, Direction.RL)
    val reverse = diagram.direction in setOf(Direction.RL, Direction.BT)
    val layers = diagram.nodes.groupBy { it.rank }
    val lanes = layers.values.maxOf { it.size }
    val width =
        diagram.nodes.maxOf {
            labels.getValue(it.label).size.width * (if (it.shape == Shape.DECISION) 2f else 1f)
        } + unit * 32
    val height =
        labels.values.maxOf { it.size.height } *
            (if (diagram.nodes.any { it.shape == Shape.DECISION }) 2f else 1f) + unit * 20
    val edgeWidth = diagram.edges.maxOfOrNull { labels.getValue(it.label).size.width } ?: 0
    val stepX =
        if (sequence) maxOf(width, edgeWidth.toFloat()) + unit * 32
        else width + edgeWidth + unit * 40
    val stepY = height + unit * 44
    val canvasWidth = if (horizontal) layers.size * stepX else lanes * stepX
    val canvasHeight =
        when {
            sequence -> height + (diagram.edges.size + 1) * stepY
            horizontal -> lanes * stepY
            else -> layers.size * stepY
        }
    if (canvasWidth > 24000 || canvasHeight > 16000) {
        NativeHtmlCode(element = element, context = context, modifier = modifier, source = source)
        return
    }
    val centers =
        diagram.nodes.associate { node ->
            val layer = layers.getValue(node.rank)
            val rank = (if (reverse) layers.size - 1 - node.rank else node.rank) + .5f
            val lane = layer.indexOf(node) + .5f + (lanes - layer.size) / 2f
            node.id to
                when {
                    sequence -> Offset(lane * stepX, height / 2 + unit * 6)
                    horizontal -> Offset(rank * stepX, lane * stepY)
                    else -> Offset(lane * stepX, rank * stepY)
                }
        }
    Box(modifier.horizontalScroll(rememberScrollState())) {
        Canvas(
            Modifier.size(
                    with(density) { canvasWidth.toDp() },
                    with(density) { canvasHeight.toDp() },
                )
                .semantics { contentDescription = source },
        ) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(unit * 5, unit * 4))
            val stroke = unit * 1.5f
            val half = Offset(width / 2, height / 2)
            for (node in diagram.nodes) {
                val center = centers.getValue(node.id)
                if (sequence)
                    drawLine(
                        palette.textSecondary,
                        center,
                        Offset(center.x, size.height),
                        stroke,
                        pathEffect = dash,
                    )
                if (node.shape == Shape.DECISION) {
                    val diamond =
                        Path().apply {
                            moveTo(center.x - width / 2, center.y)
                            lineTo(center.x, center.y - height / 2)
                            lineTo(center.x + width / 2, center.y)
                            lineTo(center.x, center.y + height / 2)
                            close()
                        }
                    drawPath(diamond, palette.codeBackground)
                    drawPath(diamond, palette.link, style = Stroke(stroke))
                } else {
                    val radius =
                        CornerRadius(if (node.shape == Shape.ROUND) height / 2 else unit * 4)
                    drawRoundRect(
                        palette.codeBackground,
                        center - half,
                        Size(width, height),
                        radius,
                    )
                    drawRoundRect(
                        palette.link,
                        center - half,
                        Size(width, height),
                        radius,
                        style = Stroke(stroke),
                    )
                }
                val label = labels.getValue(node.label)
                drawText(
                    label,
                    topLeft = center - Offset(label.size.width / 2f, label.size.height / 2f),
                )
            }
            diagram.edges.forEachIndexed { index, edge ->
                val from = centers.getValue(edge.from)
                val to = centers.getValue(edge.to)
                val shift =
                    (if (horizontal) Offset(width / 2, 0f) else Offset(0f, height / 2)) *
                        (if (reverse) -1f else 1f)
                val y = height + (index + 1) * stepY
                val a = if (sequence) Offset(from.x, y) else from + shift
                val b = if (sequence) Offset(to.x, y) else to - shift
                drawLine(
                    palette.textSecondary,
                    a,
                    b,
                    stroke,
                    pathEffect = if (edge.dashed) dash else null,
                )
                if (edge.arrow) {
                    val tip = (b - a) / (b - a).getDistance() * (unit * 9)
                    val wing = Offset(tip.y, -tip.x) * .5f
                    drawLine(palette.textSecondary, b, b - tip + wing, stroke)
                    drawLine(palette.textSecondary, b, b - tip - wing, stroke)
                }
                if (edge.label.isNotEmpty()) {
                    val label = labels.getValue(edge.label)
                    val pos =
                        (a + b) * .5f -
                            Offset(
                                label.size.width / 2f,
                                if (sequence) label.size.height + 4 * unit
                                else label.size.height / 2f,
                            )
                    drawRect(
                        palette.background,
                        pos,
                        Size(label.size.width.toFloat(), label.size.height.toFloat()),
                    )
                    drawText(label, topLeft = pos)
                }
            }
        }
    }
}
