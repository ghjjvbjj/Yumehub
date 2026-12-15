package moe.yumeyuka.markdown.core

import kotlin.math.roundToInt
import org.jsoup.nodes.Element

/** Sanitized, immutable SVG fragments. Only numeric values are written between fragments. */
@ConsistentCopyVisibility
data class SvgTimeline
internal constructor(
    private val fragments: List<String>,
    private val tracks: List<SvgTrack>,
    val scene: SvgScene?,
) {
    val durationMillis: Long = tracks.maxOf { it.clock.end }
    val estimatedBytes =
        (scene?.estimatedBytes ?: 0) +
            fragments.sumOf { it.length * 2 } +
            tracks.sumOf { it.estimatedBytes }

    fun markupAt(elapsedMillis: Long): String = buildString {
        tracks.forEachIndexed { index, track ->
            append(fragments[index])
            track.write(this, elapsedMillis.coerceAtLeast(0))
        }
        append(fragments.last())
    }
}

@ConsistentCopyVisibility
data class SvgTrack
internal constructor(
    internal val clock: SvgTiming,
    val parts: List<String>,
    val frames: List<Pair<Float, List<Float>>>,
    val color: Boolean,
) {
    val estimatedBytes =
        256 + parts.sumOf { 48 + it.length * 2 } + frames.sumOf { 80 + it.second.size * 24 }

    fun sample(time: Long, output: FloatArray) {
        val t = clock.progress(time)
        var index = 1
        while (index < frames.lastIndex && frames[index].first < t) index++
        val (start, a) = frames[index - 1]
        val (end, b) = frames[index]
        val f = clock.ease((t - start) / (end - start))
        for (i in a.indices) output[i] = a[i] + (b[i] - a[i]) * f
    }

    internal fun write(out: StringBuilder, time: Long) {
        val values = FloatArray(parts.size - 1)
        sample(time, values)
        for (i in values.indices) {
            out.append(parts[i])
            val n = values[i]
            if (color) out.append(n.roundToInt().coerceIn(0, 255)) else out.append(n)
        }
        out.append(parts.last())
    }
}

internal data class SvgTiming(
    val duration: Long,
    val delay: Long,
    val repeats: Int,
    val easing: String,
    val direction: String = "normal",
) {
    val end = if (repeats == 0) Long.MAX_VALUE else (delay + duration * repeats).coerceAtLeast(0)

    fun progress(time: Long): Float {
        val elapsed = (time.coerceAtMost(Long.MAX_VALUE - 86400000L) - delay).coerceAtLeast(0)
        val done = time >= end
        val cycle = if (done) repeats - 1L else elapsed / duration
        val t = if (done) 1f else (elapsed % duration).toFloat() / duration
        val reverse =
            when (direction) {
                "reverse" -> true
                "alternate" -> cycle % 2 == 1L
                "alternate-reverse" -> cycle % 2 == 0L
                else -> false
            }
        return if (reverse) 1f - t else t
    }

    // CSS timing functions are cubic Beziers. Invert x to sample y at elapsed time.
    fun ease(t: Float): Float {
        if (t <= 0 || t >= 1 || easing == "linear") return t
        val x1 =
            when (easing) {
                "ease" -> .25f
                "ease-out" -> 0f
                else -> .42f
            }
        val x2 =
            when (easing) {
                "ease" -> .25f
                "ease-in" -> 1f
                else -> .58f
            }
        fun curve(u: Float, a: Float, b: Float) =
            3 * u * (1 - u) * ((1 - u) * a + u * b) + u * u * u
        var lo = 0f
        var hi = 1f
        repeat(12) {
            val mid = (lo + hi) / 2
            if (curve(mid, x1, x2) < t) lo = mid else hi = mid
        }
        return curve((lo + hi) / 2, if (easing == "ease") .1f else 0f, 1f)
    }
}

private const val token = "__svg_numeric_track_"
private val marker = Regex("$token([0-9]+)__")
private val numeric = Regex("""[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?""")
private val whitespace = Regex("""\s+""")
private val simpleSelector = Regex("""[.#]?[\w-]+(?:[.#][\w-]+){0,3}(?:\s+[#.]?[\w-]+){0,2}""")
private val geometric =
    setOf(
        "width",
        "height",
        "x",
        "y",
        "cx",
        "cy",
        "r",
        "rx",
        "ry",
        "x1",
        "y1",
        "x2",
        "y2",
        "dx",
        "dy",
        "points",
        "offset",
    )
private val colors = setOf("fill", "stroke", "color", "stop-color")
private val supported =
    geometric +
        colors +
        setOf(
            "opacity",
            "fill-opacity",
            "stroke-opacity",
            "stroke-dashoffset",
            "stroke-dasharray",
            "stroke-width",
            "font-size",
            "transform",
            "stop-opacity",
            "letter-spacing",
        )
private val easings = setOf("linear", "ease", "ease-in", "ease-out", "ease-in-out")
private val directions = setOf("normal", "reverse", "alternate", "alternate-reverse")
private val transforms = setOf("rotate", "scale", "translate", "skewX", "skewY", "matrix")
private val translateAxis = Regex("""translate([XY])\(([-+.\d]+)\)""")
private val transformList = Regex("""(?:[A-Za-z]+\([0-9.,+\s-]+\)\s*)+""")

private fun String.millis(): Long? {
    val value =
        when {
            endsWith("ms") -> dropLast(2).toDoubleOrNull()
            endsWith("s") -> dropLast(1).toDoubleOrNull()?.times(1000)
            else -> null
        }
    return value?.takeIf { it in -86400000.0..86400000.0 }?.toLong()
}

private fun cssClock(style: Map<String, String>, words: List<String>): SvgTiming? {
    val times = words.mapNotNull { it.millis() }
    val duration = style["animation-duration"]?.millis() ?: times.firstOrNull() ?: return null
    if (duration < 16 || style["animation-play-state"] == "paused") return null
    val delay = style["animation-delay"]?.millis() ?: times.getOrNull(1) ?: 0L
    val repeat =
        style["animation-iteration-count"]
            ?: words.firstOrNull { it == "infinite" || it.toIntOrNull() != null }
    val count =
        if (repeat == "infinite") 0
        else (repeat ?: "1").toIntOrNull()?.takeIf { it in 1..100000 } ?: return null
    return SvgTiming(
        duration,
        delay,
        count,
        style["animation-timing-function"] ?: words.firstOrNull { it in easings } ?: "ease",
        style["animation-direction"] ?: words.firstOrNull { it in directions } ?: "normal",
    )
}

private fun normalizeValue(property: String, raw: String): String? {
    val value = raw.trim().replace("px", "")
    if (property in colors) {
        val hex = value.removePrefix("#")
        if (
            !value.startsWith('#') ||
                hex.length !in listOf(3, 6) ||
                hex.any { it.digitToIntOrNull(16) == null }
        )
            return null
        return hex.chunked(hex.length / 3).joinToString(",", "rgb(", ")") {
            (if (it.length == 1) it + it else it).toInt(16).toString()
        }
    }
    if (property == "transform") {
        val normalized =
            translateAxis.replace(value.replace("deg", "")) { m ->
                val n = m.groupValues[2]
                if (m.groupValues[1] == "X") "translate($n 0)" else "translate(0 $n)"
            }
        if (
            !normalized.matches(transformList) ||
                Regex("[A-Za-z]+").findAll(normalized).any { it.value !in transforms }
        )
            return null
        return normalized
    }
    if (value.any { it !in "0123456789+-., eE%" }) return null
    return if (property == "font-size" && !value.endsWith('%')) "${value}px" else value
}

private fun compileTrack(
    property: String,
    values: Map<Float, String>,
    clock: SvgTiming,
): SvgTrack? {
    if (values.size !in 2..128 || 0f !in values || 1f !in values) return null
    var parts: List<String>? = null
    val frames =
        values.toSortedMap().map { (time, raw) ->
            if (time !in 0f..1f || raw.length > 1024) return null
            val value = normalizeValue(property, raw) ?: return null
            val literals = value.split(numeric)
            if (literals.size !in 2..65 || (parts != null && parts != literals)) return null
            parts = literals
            val numbers =
                numeric
                    .findAll(value)
                    .map { it.value.toFloatOrNull() }
                    .toList()
                    .map { it?.takeIf { n -> n in -1e7f..1e7f } ?: return null }
            time to numbers
        }
    return SvgTrack(clock, parts ?: return null, frames, property in colors)
}

/**
 * Bind tracks before the poster pass removes the CSS/SMIL instructions. No DOM survives parsing.
 */
internal class SvgTimelineCompiler {
    private data class Binding(val target: Element, val property: String, val css: Boolean)

    private val bindings = linkedMapOf<Binding, SvgTrack>()
    private var remaining = 1_000_000

    private fun add(
        target: Element,
        property: String,
        css: Boolean,
        values: Map<Float, String>,
        clock: SvgTiming,
    ) {
        if (bindings.size >= 512 || remaining <= 0 || property !in supported) return
        remaining -= values.values.sumOf { it.length } + 64
        val track = compileTrack(property, values, clock) ?: return
        remaining -= track.estimatedBytes
        if (remaining >= 0)
            bindings[Binding(target, property, css && property !in geometric)] = track
    }

    fun collect(root: Element) {
        val elements = root.getAllElements()
        for (node in elements) {
            if (node.normalName() in listOf("animate", "animatetransform")) smil(node)
        }
        val rules = root.getElementsByTag("style").flatMap { svgCssBlocks(it.wholeText()).toList() }
        val keys =
            rules
                .filter { it.first.startsWith("@keyframes ") }
                .associate { it.first.substringAfter(' ') to it.second }
        if (keys.isEmpty()) return
        val styles = mutableMapOf<Element, MutableMap<String, String>>()
        var scans = 500_000
        for ((selector, body) in rules) {
            if (selector.startsWith('@') || body.length > 4096) continue
            val props = body.properties()
            if (props.keys.none { it in supported || it.startsWith("animation") }) continue
            for (part in selector.split(',')) {
                val simple = part.trim()
                if (simple.length > 128 || !simple.matches(simpleSelector)) continue
                scans -= elements.size
                if (scans < 0) return
                for (target in runCatching { root.select(simple) }.getOrNull() ?: continue) {
                    remaining -= 16 + props.size * 8
                    if (remaining < 0) return
                    styles.getOrPut(target) { mutableMapOf() }.putAll(props)
                }
            }
        }
        for (target in elements) {
            if (target !in styles && !target.hasAttr("style")) continue
            val style = styles[target].orEmpty() + target.attr("style").properties()
            val shorthand = style["animation"].orEmpty()
            if (shorthand.length > 256 || ',' in shorthand) continue
            val words = shorthand.split(whitespace)
            val name = style["animation-name"] ?: words.firstOrNull { it in keys } ?: continue
            val body = keys[name] ?: continue
            remaining -= body.length
            if (remaining < 0) return
            val timing = cssClock(style, words) ?: continue
            val frames = mutableMapOf<String, MutableMap<Float, String>>()
            for ((step, rule) in svgCssBlocks(body)) {
                val props = rule.properties().filterKeys { it in supported }
                for (position in step.split(',')) {
                    val t =
                        when (val s = position.trim()) {
                            "from" -> 0f
                            "to" -> 1f
                            else -> s.removeSuffix("%").toFloatOrNull()?.div(100) ?: continue
                        }
                    for ((key, value) in props) {
                        remaining -= 24
                        if (remaining < 0) return
                        val base = style[key] ?: target.attr(key)
                        frames.getOrPut(key) { mutableMapOf() }[t] =
                            if (value.startsWith("calc(")) base else value
                    }
                }
            }
            for ((property, values) in frames) {
                val base =
                    style[property]
                        ?: target.attr(property).ifEmpty {
                            if (property.endsWith("opacity")) "1" else "0"
                        }
                values.putIfAbsent(0f, base)
                values.putIfAbsent(1f, base)
                add(target, property, true, values, timing)
            }
        }
    }

    private fun smil(node: Element) {
        val target = node.parent() ?: return
        val property = node.attr("attributeName")
        if (
            property !in supported ||
                node.attr("calcMode") !in listOf("", "linear") ||
                node.hasAttr("href") ||
                node.hasAttr("xlink:href")
        )
            return
        val duration = node.attr("dur").millis()?.takeIf { it >= 16 } ?: return
        val delay = node.attr("begin").ifBlank { "0s" }.millis() ?: return
        val repeats = node.attr("repeatCount").ifBlank { "1" }
        val count =
            if (repeats == "indefinite") 0
            else repeats.toIntOrNull()?.takeIf { it in 1..100000 } ?: return
        val values =
            if (node.hasAttr("values")) node.attr("values").trimEnd(';', ' ').split(';')
            else listOf(node.attr("from").ifBlank { target.attr(property) }, node.attr("to"))
        if (values.size !in 2..128) return
        val times =
            if (node.hasAttr("keyTimes"))
                node.attr("keyTimes").split(';').map { it.trim().toFloatOrNull() ?: return }
            else values.indices.map { it.toFloat() / values.lastIndex }
        if (times.size != values.size || times.zipWithNext().any { it.first >= it.second }) return
        val type = node.attr("type")
        if (property == "transform" && type !in transforms) return
        val frames =
            times.zip(values).associate { (time, value) ->
                time to if (property == "transform") "$type(${value.trim()})" else value.trim()
            }
        add(target, property, false, frames, SvgTiming(duration, delay, count, "linear"))
    }

    fun finish(root: Element, poster: String): SvgTimeline? {
        if (bindings.isEmpty() || token in poster) return null
        val tracks = bindings.values.toList()
        val originals = mutableListOf<Triple<Element, String, String?>>()
        bindings.keys.forEachIndexed { i, (target, property, css) ->
            val slot = "$token${i}__"
            val attr = if (css) "style" else property
            originals.add(
                Triple(target, attr, if (target.hasAttr(attr)) target.attr(attr) else null),
            )
            if (css) {
                val props = target.attr("style").properties()
                props[property] = slot
                target.attr("style", props.entries.joinToString(";") { "${it.key}:${it.value}" })
            } else target.attr(property, slot)
        }
        val template = root.outerHtml()
        if (template.length > 1_000_000) return null
        val fragments = mutableListOf<String>()
        val ordered = mutableListOf<SvgTrack>()
        var start = 0
        for (match in marker.findAll(template)) {
            fragments.add(template.substring(start, match.range.first))
            ordered.add(tracks[match.groupValues[1].toInt()])
            start = match.range.last + 1
        }
        if (ordered.isEmpty()) return null
        fragments.add(template.substring(start))
        for ((target, attr, original) in originals.asReversed()) {
            if (original == null) target.removeAttr(attr) else target.attr(attr, original)
        }
        val grouped =
            bindings.entries
                .groupBy { it.key.target }
                .mapValues { (_, items) -> items.associate { it.key.property to it.value } }
        return SvgTimeline(fragments, ordered, compileSvgScene(root, grouped))
    }
}
