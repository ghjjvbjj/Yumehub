package moe.yumeyuka.markdown.core

import org.jsoup.nodes.Element

private val finalProperties =
    setOf(
        "opacity",
        "fill-opacity",
        "stroke-opacity",
        "stroke-dashoffset",
        "stroke-dasharray",
        "font-size",
        "visibility",
        "fill",
        "stroke",
        "width",
        "height",
        "transform",
    )
private val cssVariable = Regex("""var\(\s*(--[\w-]+)\s*\)""")
private val fontShorthand = Regex("""(?:(bold|normal|[1-9]00)\s+)?([0-9.]+px)\s+(.+)""")
private val cssTranslate = Regex("""translate\((-?[0-9.]+)px,\s*(-?[0-9.]+)px\)""")
private val cssRotation = Regex("""rotate\((-?[0-9.]+)deg\)""")

/** Resolve the visible state of entrance effects before handing the sanitized tree to resvg. */
internal fun nativeSvgSnapshot(root: Element): String {
    val rules = root.getElementsByTag("style").flatMap { svgCssBlocks(it.wholeText()).toList() }
    val textStyles =
        rules
            .filter { it.first.startsWith('.') }
            .associate { it.first.drop(1) to it.second.properties() }
    val variables = mutableMapOf<String, String>()
    val ends = mutableMapOf<String, Map<String, String>>()
    for ((selector, body) in rules) {
        if (selector == ":root")
            variables.putAll(body.properties().filterKeys { it.startsWith("--") })
        if (!selector.startsWith("@keyframes ")) continue
        for ((times, frame) in svgCssBlocks(body)) {
            if (times.split(',').none { it.trim() in setOf("to", "100%") }) continue
            ends[selector.substringAfter(' ')] =
                frame.properties().filter { (key, value) ->
                    key in finalProperties && !value.contains("calc(")
                }
        }
    }
    // Bound repeated substitutions even when many rules reference the same keyframe or variable.
    var budget = 1_000_000
    fun resolve(body: String): String {
        val props = body.properties()
        val animation = props["animation-name"] ?: props["animation"]
        val end = animation?.split(' ')?.firstNotNullOfOrNull { ends[it] }
        if (end != null)
            for ((name, value) in end) {
                budget -= value.length
                if (budget >= 0) props[name] = value
            }
        props.keys.removeAll { it.startsWith("animation") || it.startsWith("--") }
        props["font"]?.let { font ->
            fontShorthand.matchEntire(font)?.destructured?.let { (weight, size, family) ->
                props.remove("font")
                if (weight.isNotEmpty()) props.putIfAbsent("font-weight", weight)
                props.putIfAbsent("font-size", size)
                props.putIfAbsent(
                    "font-family",
                    family.lowercase().substringAfterLast(',').trim().takeIf {
                        it in setOf("sans-serif", "serif", "monospace")
                    } ?: family,
                )
            }
        }
        props["transform"]?.let { transform ->
            props["transform"] = cssTranslate.replace(transform, "translate($1 $2)")
        }
        props["transform"]?.let {
            cssRotation.matchEntire(it)?.let { match ->
                val pivot = props.remove("transform-origin")?.replace("px", "").orEmpty()
                props["transform"] = "rotate(${match.groupValues[1]} $pivot)"
            }
        }
        return props.entries.joinToString("; ") { (key, value) ->
            val resolved =
                cssVariable.replace(value) { match ->
                    val replacement = variables[match.groupValues[1]] ?: return@replace match.value
                    budget -= replacement.length
                    if (budget < 0) match.value else replacement
                }
            "$key: $resolved"
        }
    }
    for (element in root.getAllElements()) {
        when (element.normalName()) {
            "style" -> {
                val css =
                    svgCssBlocks(element.wholeText())
                        .filterNot { it.first.startsWith('@') || it.first == ":root" }
                        .joinToString("\n") { (selector, body) -> "$selector {${resolve(body)}}" }
                if (css.isBlank()) element.remove() else element.text(css)
            }
            "animate",
            "animatetransform",
            "animatemotion",
            "set" -> {
                val name = element.attr("attributeName")
                val end =
                    element.attr("to").ifBlank {
                        element.attr("values").substringAfterLast(';').trim()
                    }
                if (
                    name in finalProperties &&
                        end.isNotEmpty() &&
                        element.attr("repeatCount") != "indefinite" &&
                        element.attr("fill") == "freeze"
                )
                    element.parent()?.attr(name, end)
                element.remove()
            }
            "foreignobject" -> {
                element.getElementsByTag("style").remove()
                val text = element.text().trim().take(1024)
                if (text.isEmpty()) element.remove()
                else {
                    val height = element.attr("height").removeSuffix("px").toFloatOrNull() ?: 32f
                    val y = element.attr("y").removeSuffix("px").toFloatOrNull() ?: 0f
                    val child = element.children().firstOrNull()
                    val style =
                        child?.classNames()?.firstNotNullOfOrNull { textStyles[it] }.orEmpty()
                    val width = element.attr("width").removeSuffix("px").toFloatOrNull()
                    if (style["text-align"] == "center" && width != null) {
                        val x = element.attr("x").removeSuffix("px").toFloatOrNull() ?: 0f
                        element.attr("x", (x + width / 2).toString()).attr("text-anchor", "middle")
                    }
                    child
                        ?.className()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { element.attr("class", it) }
                    element
                        .tagName("text")
                        .attr("y", (y + height * .66f).toString())
                        .attr("font-family", "sans-serif")
                        .attr("fill", style["color"] ?: "black")
                        .text(text)
                }
            }
            else ->
                if (element.hasAttr("style")) element.attr("style", resolve(element.attr("style")))
        }
    }
    return root.outerHtml()
}

internal fun String.properties() =
    splitSvgDeclarations(this)
        .filter { ':' in it }
        .associateTo(linkedMapOf()) {
            it.substringBefore(':').trim() to it.substringAfter(':').trim()
        }
