package moe.yumeyuka.markdown.core

import org.jsoup.nodes.Element

/** A single animated layer. Values for translation and pivot are fractions of the viewport. */
data class SvgMotion
internal constructor(
    val durationMillis: Long,
    val dx: Float = 0f,
    val dy: Float = 0f,
    val rotation: Float = 0f,
    val pivotX: Float = .5f,
    val pivotY: Float = .5f,
    val startAlpha: Float = 1f,
    val endAlpha: Float = 1f,
)

// Only promote a whole, untransformed foreground layer. A bitmap cannot reconstruct clipped
// geometry, independent timelines, or a static background behind a moving element.
internal fun nativeSvgMotion(
    root: Element,
    width: Float?,
    height: Float?,
    viewBox: SvgViewBox?,
): SvgMotion? {
    val box = viewBox ?: SvgViewBox(0f, 0f, width ?: return null, height ?: return null)
    if (box.width <= 0 || box.height <= 0 || box.x != 0f || box.y != 0f) return null
    if (
        width != null &&
            height != null &&
            kotlin.math.abs(width / height - box.width / box.height) > .001f
    )
        return null
    val layer = root.children().singleOrNull() ?: return null
    if (layer.normalName() !in setOf("rect", "circle", "ellipse", "path", "g", "polygon", "line"))
        return null
    if (
        root.hasAttr("style") ||
            root.hasAttr("transform") ||
            layer.hasAttr("transform") ||
            layer.hasAttr("style")
    )
        return null
    val animation =
        layer.children().singleOrNull { it.normalName() in setOf("animate", "animatetransform") }
            ?: return null
    if (
        layer.getAllElements().any {
            it !== animation && (it.normalName() !in staticTags || it.hasAttr("style"))
        }
    )
        return null
    if (
        animation.attributes().any { it.key.lowercase() !in linearAttributes } ||
            animation.attr("repeatCount") != "indefinite" ||
            animation.attr("begin") !in setOf("", "0", "0s", "0ms") ||
            animation.attr("calcMode") !in setOf("", "linear")
    )
        return null
    val duration = animation.attr("dur")
    val millis =
        when {
                duration.endsWith("ms") -> duration.dropLast(2).toDoubleOrNull()
                duration.endsWith("s") -> duration.dropLast(1).toDoubleOrNull()?.times(1000)
                else -> null
            }
            ?.takeIf { it in 16.0..86_400_000.0 }
            ?.toLong() ?: return null
    fun numbers(name: String) =
        animation.attr(name).trim().split(separator).map {
            it.toFloatOrNull()?.takeIf(Float::isFinite)
        }
    val from = numbers("from").map { it ?: return null }
    val to = numbers("to").map { it ?: return null }
    if (from.size != to.size) return null
    val attribute = animation.attr("attributeName")
    if (animation.normalName() == "animatetransform") {
        if (attribute != "transform" || from.first() != 0f) return null
        return when (animation.attr("type")) {
            "rotate" -> {
                if (from.size != 3 || from.drop(1) != to.drop(1)) return null
                val pivotX = from[1] / box.width
                val pivotY = from[2] / box.height
                if (pivotX !in 0f..1f || pivotY !in 0f..1f || to[0] !in -36000f..36000f) return null
                SvgMotion(millis, rotation = to[0], pivotX = pivotX, pivotY = pivotY)
            }
            "translate" ->
                if (from.size in 1..2 && from.all { it == 0f }) {
                    SvgMotion(
                            millis,
                            dx = to[0] / box.width,
                            dy = (to.getOrNull(1) ?: 0f) / box.height,
                        )
                        .takeIf { it.dx in -1f..1f && it.dy in -1f..1f }
                } else null
            else -> null
        }
    }
    val a = from.singleOrNull() ?: return null
    val b = to.singleOrNull() ?: return null
    if (attribute == "opacity" && a in 0f..1f && b in 0f..1f && !layer.hasAttr("opacity")) {
        return SvgMotion(millis, startAlpha = a, endAlpha = b)
    }
    if (layer.normalName() != "rect" || attribute !in setOf("x", "y")) return null
    val original = layer.attr(attribute).ifEmpty { "0" }.toFloatOrNull() ?: return null
    if (a != original) return null
    val length = if (attribute == "x") box.width else box.height
    val extent =
        layer.attr(if (attribute == "x") "width" else "height").toFloatOrNull() ?: return null
    if (a < 0 || extent <= 0 || a + extent > length || b !in -length..length) return null
    return if (attribute == "x") SvgMotion(millis, dx = (b - a) / length)
    else SvgMotion(millis, dy = (b - a) / length)
}

private val staticTags =
    setOf("rect", "circle", "ellipse", "path", "g", "polygon", "polyline", "line")
private val linearAttributes =
    setOf("attributename", "repeatcount", "dur", "from", "to", "begin", "calcmode", "type")
private val separator = Regex("[ ,\\s]+")
