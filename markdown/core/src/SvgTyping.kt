package moe.yumeyuka.markdown.core

import org.jsoup.nodes.Element

/** Horizontal text-path reveal, hold and erase cycles, in document order. */
class SvgTyping
internal constructor(val viewport: SvgViewBox, val lines: List<SvgTypingLine>, val lineMillis: Long)

class SvgTypingLine
internal constructor(
    val text: String,
    val size: Float,
    val color: Int,
    val y: Float,
    val centered: Boolean,
    val reveal: Float,
    val erase: Float,
)

private val horizontalPath = Regex("""[mM]0[ ,]+([\d.]+)\s+h([\d.]+)""")

internal fun nativeSvgTyping(root: Element, box: SvgViewBox?): SvgTyping? {
    if (box == null || box.x != 0f || box.y != 0f || root.childrenSize() !in 2..68) return null
    if (root.children().any { it.normalName() !in setOf("path", "text", "style", "title", "desc") })
        return null
    val paths = root.children().filter { it.normalName() == "path" }
    val texts = root.children().filter { it.normalName() == "text" }
    if (paths.isEmpty() || paths.size != texts.size) return null
    var millis = 0L
    val lines = texts.mapIndexed { i, text ->
        val link =
            text.children().singleOrNull()?.takeIf { it.normalName() == "textpath" } ?: return null
        val path = paths[i]
        if (
            path.id().isBlank() ||
                link.attr("href").ifEmpty { link.attr("xlink:href") } != "#${path.id()}"
        )
            return null
        val animation =
            path.children().singleOrNull()?.takeIf {
                it.normalName() == "animate" && it.attr("attributeName") == "d"
            } ?: return null
        val duration =
            animation.attr("dur").removeSuffix("ms").toLongOrNull()?.takeIf { it in 100..600000 }
                ?: return null
        if (millis != 0L && duration != millis) return null
        millis = duration
        val values =
            animation.attr("values").split(';').map {
                horizontalPath.matchEntire(it.trim())?.groupValues ?: return null
            }
        if (
            values.size != 4 ||
                values.map { it[2].toFloatOrNull() } != listOf(0f, box.width, box.width, 0f)
        )
            return null
        val y = values[0][1].toFloatOrNull()?.takeIf { it in 0f..box.height } ?: return null
        val times =
            animation.attr("keyTimes").split(';').map { it.trim().toFloatOrNull() ?: return null }
        if (
            times.size != 4 ||
                times[0] != 0f ||
                times[3] != 1f ||
                times[1] !in .001f..1f ||
                times[2] !in times[1]..1f
        )
            return null
        val fill =
            text.attr("fill").removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)
                ?: return null
        val size =
            text.attr("font-size").removeSuffix("px").toFloatOrNull()?.takeIf { it in 1f..512f }
                ?: return null
        val label = link.text().takeIf { it.length in 1..2048 } ?: return null
        SvgTypingLine(
            label,
            size,
            fill or 0xff000000.toInt(),
            y,
            text.attr("text-anchor") == "middle",
            times[1],
            times[2],
        )
    }
    return SvgTyping(box, lines, millis)
}
