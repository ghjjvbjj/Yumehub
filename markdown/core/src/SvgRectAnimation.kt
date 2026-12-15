package moe.yumeyuka.markdown.core

import org.jsoup.nodes.Element

/** A shared linear CSS timeline for rectangle-only SVGs, including contribution grids. */
class SvgRectAnimation
internal constructor(
    val viewport: SvgViewBox,
    val durationMillis: Long,
    val rects: List<SvgAnimatedRect>,
)

class SvgAnimatedRect
internal constructor(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val rx: Float,
    val ry: Float,
    val stroke: Int?,
    val strokeWidth: Float,
    val frames: List<SvgRectFrame>,
) {
    /** The caller interpolates between this frame and the next, without allocating per tick. */
    fun frameIndex(t: Float): Int {
        var low = 0
        var high = frames.lastIndex
        while (low < high) {
            val mid = (low + high + 1) ushr 1
            if (frames[mid].time <= t) low = mid else high = mid - 1
        }
        return low
    }
}

class SvgRectFrame
internal constructor(
    val time: Float,
    val argb: Int,
    val dx: Float,
    val dy: Float,
    val scaleX: Float,
)

private val classSelector = Regex("""\.[\w-]+(?:\.[\w-]+)?""")
private val rectAttributes = setOf("x", "y", "width", "height", "rx", "ry", "class")
private val rectStyles =
    setOf(
        "fill",
        "stroke",
        "stroke-width",
        "width",
        "height",
        "transform",
        "transform-origin",
        "animation",
        "animation-name",
        "shape-rendering",
    )

private fun String.coord() = removeSuffix("px").toFloatOrNull()?.takeIf { it in -100000f..100000f }

private fun String.declarations() =
    splitSvgDeclarations(this).associate {
        it.substringBefore(':').trim() to it.substringAfter(':').trim()
    }

private fun color(value: String, vars: Map<String, String>): Int? {
    val raw =
        if (value.startsWith("var(") && value.endsWith(')'))
            vars[value.substring(4, value.lastIndex)] ?: return null
        else value
    return when (raw.lowercase()) {
        "purple" -> 0xff800080.toInt()
        "white" -> -1
        "black" -> 0xff000000.toInt()
        "transparent",
        "none" -> 0
        else -> {
            if (!raw.startsWith('#')) return null
            val hex = raw.drop(1)
            val rgba = hex.toUIntOrNull(16)?.toInt() ?: return null
            when (hex.length) {
                6 -> rgba or 0xff000000.toInt()
                8 -> rgba.rotateRight(8)
                else -> null
            }
        }
    }
}

private fun frame(time: Float, fill: Int, transform: String): SvgRectFrame? {
    val args = transform.substringAfter('(').removeSuffix(")").split(',')
    if (transform == "none") return SvgRectFrame(time, fill, 0f, 0f, 1f)
    if (args.size != 2 || !transform.endsWith(')')) return null
    val a = args[0].trim().coord() ?: return null
    val b = args[1].trim().coord() ?: return null
    return when {
        transform.startsWith("translate(") -> SvgRectFrame(time, fill, a, b, 1f)
        transform.startsWith("scale(") && b == 1f && a in 0f..1f ->
            SvgRectFrame(time, fill, 0f, 0f, a)
        else -> null
    }
}

/** Only accept the complete supported subset. Other selectors, timings or geometry stay intact. */
internal fun nativeRectAnimation(root: Element, viewport: SvgViewBox?): SvgRectAnimation? {
    if (
        viewport == null ||
            viewport.width < 1 ||
            viewport.height < 1 ||
            root.childrenSize() !in 2..1024
    )
        return null
    if (
        root.attributes().any {
            it.key.lowercase() !in setOf("viewbox", "width", "height", "xmlns", "xmlns:xlink")
        }
    )
        return null
    val children = root.children()
    if (
        children.any {
            it.normalName() !in setOf("desc", "style", "rect", "title") || it.childrenSize() > 0
        }
    )
        return null
    val css = children.singleOrNull { it.normalName() == "style" }?.wholeText() ?: return null
    if (css.length > 256 * 1024 || "@keyframes" !in css) return null
    val styles = mutableMapOf<String, Map<String, String>>()
    val tracks = mutableMapOf<String, String>()
    for ((selector, body) in svgCssBlocks(css)) {
        when {
            selector.startsWith("@keyframes ") -> tracks[selector.substringAfter(' ')] = body
            selector == ":root" ->
                styles[selector] =
                    body.declarations().also {
                        if (it.keys.any { key -> !key.startsWith("--") }) return null
                    }
            selector.matches(classSelector) ->
                styles[selector] =
                    body.declarations().also { if (!rectStyles.containsAll(it.keys)) return null }
            else -> return null
        }
    }
    val vars = styles[":root"].orEmpty()
    var duration = 0L
    var remaining = 8192
    val rects = mutableListOf<SvgAnimatedRect>()
    for (rect in children) {
        if (rect.normalName() != "rect") continue
        if (rect.attributes().any { it.key !in rectAttributes }) return null
        val classes = rect.classNames().toList()
        if (classes.size !in 1..2) return null
        val base = styles[".${classes.first()}"] ?: return null
        val style =
            if (classes.size == 1) base
            else {
                if (".${classes.last()}" in styles) return null
                base + (styles[".${classes.first()}.${classes.last()}"] ?: return null)
            }
        val timing = style["animation"]?.split(' ') ?: return null
        if (timing.size != 4 || !timing.containsAll(listOf("linear", "infinite", "none")))
            return null
        val millis =
            timing.singleOrNull { it.endsWith("ms") }?.dropLast(2)?.toLongOrNull() ?: return null
        if (millis !in 16L..86400000L || (duration != 0L && millis != duration)) return null
        duration = millis
        fun dimension(key: String, fallback: String = "0") =
            (style[key] ?: rect.attr(key).ifEmpty { fallback }).coord()
        val x = dimension("x") ?: return null
        val y = dimension("y") ?: return null
        val width = dimension("width") ?: return null
        val height = dimension("height") ?: return null
        val rx = dimension("rx", rect.attr("ry").ifEmpty { "0" }) ?: return null
        val ry = dimension("ry", rect.attr("rx").ifEmpty { "0" }) ?: return null
        if (width <= 0 || height <= 0 || rx < 0 || ry < 0) return null
        val fill = color(style["fill"] ?: return null, vars) ?: return null
        val stroke = style["stroke"]?.let { color(it, vars) ?: return null }
        val strokeWidth = dimension("stroke-width", "1")?.takeIf { it in 0f..64f } ?: return null
        val transform = style["transform"] ?: "none"
        val initial = frame(0f, fill, transform) ?: return null
        val frames = mutableMapOf(0f to initial)
        style["animation-name"]?.let { name ->
            val body = tracks[name] ?: return null
            if (body.length > remaining * 128) return null
            frames[100f] = frame(1f, fill, transform) ?: return null
            for ((times, rule) in svgCssBlocks(body)) {
                val props = rule.declarations()
                if (props.size != 1 || props.keys.single() !in setOf("fill", "transform"))
                    return null
                val tint = props["fill"]?.let { color(it, vars) ?: return null } ?: fill
                val move = props["transform"] ?: transform
                if (move.startsWith("scale(")) {
                    val origin = style["transform-origin"]?.split(' ') ?: return null
                    if (
                        stroke != null ||
                            origin.size != 2 ||
                            origin[0].coord() != x ||
                            origin[1].coord() != 0f
                    )
                        return null
                }
                for (key in times.split(',')) {
                    if (--remaining < 0) return null
                    val percent = key.trim()
                    if (!percent.endsWith('%')) return null
                    val t =
                        percent.dropLast(1).toFloatOrNull()?.takeIf { it in 0f..100f }
                            ?: return null
                    frames[t] = frame(t / 100f, tint, move) ?: return null
                }
            }
        }
        rects +=
            SvgAnimatedRect(
                x,
                y,
                width,
                height,
                rx,
                ry,
                stroke,
                strokeWidth,
                frames.values.sortedBy { it.time },
            )
    }
    return if (rects.any { it.frames.size > 1 }) SvgRectAnimation(viewport, duration, rects)
    else null
}
