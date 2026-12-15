package moe.yumeyuka.markdown.core

import org.jsoup.nodes.Element

/** Static artwork is rasterized once. Only the changing subtrees become draw commands. */
@ConsistentCopyVisibility
data class SvgScene
internal constructor(val background: String, val viewport: SvgViewBox, val layers: List<SvgLayer>) {
    internal val estimatedBytes = background.length * 2 + layers.sumOf { it.estimatedBytes }
}

@ConsistentCopyVisibility
data class SvgLayer
internal constructor(
    val tag: String,
    val attrs: Map<String, String>,
    val text: String,
    val animations: Map<String, SvgTrack>,
    val children: List<SvgLayer>,
) {
    internal val estimatedBytes: Int =
        160 +
            text.length * 2 +
            attrs.entries.sumOf { 64 + (it.key.length + it.value.length) * 2 } +
            children.sumOf { it.estimatedBytes }
}

private val drawnTags =
    setOf("svg", "g", "rect", "circle", "ellipse", "line", "polygon", "polyline", "path", "text")
private val shapeStyles =
    setOf(
        "fill",
        "stroke",
        "stroke-width",
        "fill-opacity",
        "stroke-opacity",
        "stroke-linecap",
        "stroke-dasharray",
        "stroke-dashoffset",
        "opacity",
        "font-size",
        "font-weight",
        "font-family",
        "text-anchor",
        "transform",
        "fill-rule",
        "dominant-baseline",
    )
private val sceneProperties =
    setOf(
        "transform",
        "opacity",
        "fill-opacity",
        "stroke-opacity",
        "stroke-width",
        "stroke-dashoffset",
        "font-size",
        "width",
        "height",
        "points",
        "x",
        "y",
        "cx",
        "cy",
        "r",
        "fill",
        "stroke",
    )

internal fun compileSvgScene(
    root: Element,
    tracks: Map<Element, Map<String, SvgTrack>>,
): SvgScene? {
    if (tracks.isEmpty() || tracks.values.any { !sceneProperties.containsAll(it.keys) }) return null
    // Percentages and paint servers need the full SVG coordinate and paint contexts.
    if (tracks.values.any { props -> props.values.any { it.parts.any { part -> '%' in part } } })
        return null
    val viewport =
        parseSvgViewBox(root.attr("viewBox"))
            ?: SvgViewBox(
                0f,
                0f,
                svgLength(root.attr("width")) ?: return null,
                svgLength(root.attr("height")) ?: return null,
            )
    if (
        root.hasAttr("preserveAspectRatio") &&
            root.attr("preserveAspectRatio") !in listOf("xMidYMid", "xMidYMid meet")
    )
        return null
    val rules = mutableMapOf<String, MutableMap<String, String>>()
    for (style in root.getElementsByTag("style")) {
        for ((selector, body) in svgCssBlocks(style.wholeText())) {
            val props = body.properties().filterKeys { it in shapeStyles }
            for (item in selector.split(',')) rules
                .getOrPut(item.trim()) { mutableMapOf() }
                .putAll(props)
        }
    }
    val animated = tracks.toMutableMap()
    val clipRadii = mutableMapOf<Element, String>()
    // A rect mask used as a progress reveal can be clipped directly on Canvas.
    for ((element, curves) in tracks) {
        val mask = element.parent() ?: return null
        if (mask.normalName() != "mask") continue
        if (
            mask.id().isEmpty() ||
                element.normalName() != "rect" ||
                mask.childrenSize() != 1 ||
                curves.keys != setOf("width") ||
                element.attr("x") !in listOf("", "0")
        )
            return null
        val consumers = root.getElementsByAttributeValue("mask", "url(#${mask.id()})")
        if (consumers.isEmpty() || consumers.size > 128) return null
        for (rect in consumers) {
            if (rect.normalName() != "rect" || rect in animated) return null
            clipRadii[rect] = element.attr("rx").ifEmpty { "0" }
            animated[rect] = mapOf("clipWidth" to curves.getValue("width"))
        }
        animated.remove(element)
    }
    val branches = mutableSetOf<Element>()
    for (e in animated.keys) {
        if (e === root) return null
        var parent = e.parent()
        while (parent != null && parent !== root) {
            branches.add(parent)
            parent = parent.parent()
        }
        if (parent == null) return null
    }
    val hide = mutableListOf<Element>()
    var remaining = 2048
    fun layer(node: Element, subtree: Boolean): SvgLayer? {
        val tag = node.normalName()
        if (--remaining < 0 || tag !in drawnTags) return null
        val attrs = node.attributes().asList().associate { it.key to it.value }.toMutableMap()
        rules[tag]?.let(attrs::putAll)
        for (name in node.classNames()) rules[".$name"]?.let(attrs::putAll)
        rules["#${node.id()}"]?.let(attrs::putAll)
        attrs.putAll(node.attr("style").properties())
        val curves = animated[node].orEmpty()
        clipRadii[node]?.let { attrs["clip-radius"] = it }
        if ("stroke-dashoffset" in curves && tag !in listOf("circle", "path")) return null
        if ("points" in curves && tag !in listOf("polygon", "polyline")) return null
        if (("height" in curves || "width" in curves) && tag != "rect") return null
        if ("font-size" in curves && tag != "text") return null
        if (node.hasAttr("filter") || attrs["display"] == "none" || attrs["visibility"] == "hidden")
            return null
        if (attrs["mask"] != null && "clipWidth" !in curves) {
            val id = attrs["mask"]!!.removePrefix("url(#").removeSuffix(")")
            val hole =
                root.getElementById(id)?.children()?.singleOrNull {
                    it.normalName() == "ellipse" && it.attr("fill") == "black"
                } ?: return null
            for (key in listOf("cx", "cy", "rx", "ry")) attrs["hole-$key"] = hole.attr(key)
        }
        if (tag == "svg" && node !== root && node.hasAttr("viewBox")) {
            val box = parseSvgViewBox(node.attr("viewBox")) ?: return null
            if (
                box.x != 0f ||
                    box.y != 0f ||
                    svgLength(node.attr("width")) != box.width ||
                    svgLength(node.attr("height")) != box.height
            )
                return null
        }
        val whole = subtree || node in animated
        if (whole && !subtree) hide.add(node)
        val children = mutableListOf<SvgLayer>()
        for (child in node.children()) {
            if (child.normalName() in listOf("title", "desc", "style")) continue
            if (whole || child in branches || child in animated)
                children.add(layer(child, whole) ?: return null)
        }
        if (tag == "svg" && node === root) {
            attrs.remove("x")
            attrs.remove("y")
        }
        return SvgLayer(tag, attrs, if (tag == "text") node.ownText() else "", curves, children)
    }
    val tree = layer(root, false) ?: return null
    if (hide.isEmpty()) return null
    for (node in hide) node.remove()
    return SvgScene(root.outerHtml(), viewport, listOf(tree))
}
