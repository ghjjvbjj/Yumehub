package moe.yumeyuka.markdown.core

import java.util.Collections
import java.util.IdentityHashMap
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Comment
import org.jsoup.nodes.DataNode
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/** 只消费服务端 HTML；不解析 Markdown、不执行脚本，也不请求网络。 */
object GithubHtmlParser {
    fun parse(html: String, options: HtmlParseOptions = HtmlParseOptions()): HtmlDocument {
        require(options.maxHtmlBytes > 0 && options.maxNodes > 0 && options.maxDepth > 0)
        if (html.exceedsUtf8Limit(options.maxHtmlBytes)) {
            throw HtmlParseException("HTML 超过允许的字节数")
        }
        return ParseSession(options).parse(html)
    }
}

// JVM UTF-8 编码用一个 '?' 替换孤立代理项；一个 UTF-16 单元最多占三个字节。
internal fun String.exceedsUtf8Limit(limit: Int): Boolean {
    if (length > limit) return true
    if (length <= limit / 3) return false
    var remaining = limit
    var index = 0
    while (index < length) {
        val char = this[index++]
        remaining -=
            when {
                char.code < 0x80 -> 1
                char.code < 0x800 -> 2
                char.isHighSurrogate() && index < length && this[index].isLowSurrogate() -> {
                    index++
                    4
                }
                char.isSurrogate() -> 1
                else -> 3
            }
        if (remaining < 0) return true
    }
    return false
}

private class ParseSession(private val options: HtmlParseOptions) {
    private val diagnostics = mutableListOf<HtmlDiagnostic>()
    private val anchors = linkedMapOf<String, HtmlAnchor>()
    private val nodes = IdentityHashMap<Element, HtmlElement>()
    private val specialSources = IdentityHashMap<Element, SpecialSource>()
    private val imageCandidates = IdentityHashMap<Element, List<HtmlMediaCandidate>>()
    private val urls = HtmlUrlResolver(options)
    private val ancestorStack = ArrayList<String>()
    private var taskCount = 0

    fun parse(html: String): HtmlDocument {
        val document = Jsoup.parseBodyFragment(html)
        document.outputSettings().prettyPrint(false)
        val body = document.body()
        validateTree(body)
        sanitize(body)
        markViewerMentions(body)
        val children =
            freeze(
                body.childNodes().mapIndexedNotNull { i, node ->
                    convert(node, "n$i")
                },
            )
        return HtmlDocument(
            children = children,
            anchors = freezeMap(anchors),
            plainText = HtmlPlainText.project(children),
            taskCount = taskCount,
            diagnostics = freeze(diagnostics),
        )
    }

    private fun markViewerMentions(body: Element) {
        val login = options.viewerLogin?.takeIf { it.isNotBlank() }
        val host =
            sequenceOf(options.pageUrl, options.repositoryRootUrl)
                .filterNotNull()
                .mapNotNull { runCatching { java.net.URI(it).host }.getOrNull() }
                .firstOrNull() ?: "github.com"
        body.getElementsByClass("user-mention").forEach { mention ->
            // viewer 样式由当前宿主账号决定，服务端旧 HTML 不能携带上一账号的高亮。
            mention.removeClass("user-mention-viewer")
            if (login != null) {
                val target = runCatching { java.net.URI(mention.attr("href")) }.getOrNull()
                if (
                    target?.host.equals(host, true) &&
                        target?.path?.trim('/')?.equals(login, true) == true
                ) {
                    mention.addClass("user-mention-viewer")
                }
            }
        }
    }

    private fun validateTree(body: Element) {
        val pending = ArrayDeque<Pair<Node, Int>>()
        pending.add(body to 0)
        var count = 0
        while (pending.isNotEmpty()) {
            val (node, depth) = pending.removeLast()
            if (++count > options.maxNodes) throw HtmlParseException("HTML 节点数超过允许范围")
            if (depth > options.maxDepth) throw HtmlParseException("HTML 嵌套深度超过允许范围")
            node.childNodes().forEach { pending.add(it to depth + 1) }
        }
    }

    private fun sanitize(body: Element) {
        // 先提取惰性元数据，随后清除所有主动元素；源码不会作为脚本执行。
        body.getAllElements().forEach { element ->
            specialSource(element)?.let { specialSources[element] = it }
        }
        val pending = ArrayDeque<Pair<Node, Boolean>>()
        pending.add(body to false)
        while (pending.isNotEmpty()) {
            val (node, parentInSvg) = pending.removeLast()
            when (node) {
                is Comment,
                is DataNode -> node.remove()
                is Element -> {
                    val tag = node.normalName()
                    if (!isSafeName(tag)) {
                        diagnostics +=
                            HtmlDiagnostic(
                                HtmlDiagnosticKind.UNSUPPORTED_ELEMENT,
                                "",
                                "invalid tag name",
                            )
                        val children = node.childNodes().toList()
                        node.unwrap()
                        for (i in children.lastIndex downTo 0) {
                            pending.add(children[i] to parentInSvg)
                        }
                        continue
                    }
                    val inSvg = parentInSvg || tag == "svg"
                    if (inSvg && !isAllowedSvgTag(normalizeSvgTag(node))) {
                        node.remove()
                        continue
                    }
                    if (tag == "style") {
                        // 仅保留 SVG 内部的样式表：徽标和绘制的字体会用 class 写字体族与
                        // 颜色。HTML 的全局样式仍移除，避免清理后的选择器影响正文。
                        val cleaned =
                            if (parentInSvg) {
                                cleanSvgCss(node.data().ifEmpty { node.wholeText() })
                            } else ""
                        if (cleaned.isEmpty()) {
                            diagnostics +=
                                HtmlDiagnostic(HtmlDiagnosticKind.REMOVED_ELEMENT, "", tag)
                            node.remove()
                        } else {
                            if (cleaned != node.data()) removedAttribute("style")
                            node.text(cleaned)
                            sanitizeSvgAttributes(node)
                        }
                        continue
                    }
                    if (tag in RemovedTags) {
                        diagnostics += HtmlDiagnostic(HtmlDiagnosticKind.REMOVED_ELEMENT, "", tag)
                        node.remove()
                        continue
                    }
                    if (inSvg) sanitizeSvgAttributes(node) else sanitizeAttributes(node)
                    val children = node.childNodes()
                    for (i in children.lastIndex downTo 0) {
                        pending.add(children[i] to inSvg)
                    }
                }
            }
        }
    }

    private fun sanitizeAttributes(element: Element) {
        val tag = element.normalName()
        element.attributes().asList().forEach { attribute ->
            val name = attribute.key.lowercase()
            val value = attribute.value
            when {
                !isAllowedAttribute(name) || name.startsWith("on") -> {
                    element.removeAttr(attribute.key)
                    removedAttribute(name)
                }
                name == "style" -> {
                    val cleaned = cleanStyle(value)
                    if (cleaned.isEmpty()) element.removeAttr(attribute.key)
                    else element.attr(attribute.key, cleaned)
                    if (cleaned != value) removedAttribute("style")
                }
                name == "href" || name == "xlink:href" -> {
                    replaceUrl(
                        element,
                        attribute.key,
                        urls.link(value, allowMailto = tag == "a" && name == "href"),
                    )
                }
                name == "src" || name == "poster" -> {
                    replaceUrl(element, attribute.key, urls.media(value, image = isImage(element)))
                }
                name == "srcset" -> {
                    val candidates = urls.srcset(value)
                    if (isImage(element)) imageCandidates[element] = candidates
                    val cleaned =
                        candidates
                            .takeIf { it.isNotEmpty() }
                            ?.joinToString(", ") { candidate ->
                                val descriptor =
                                    when (val descriptor = candidate.descriptor) {
                                        is HtmlMediaDescriptor.Density ->
                                            descriptor.value.toString().removeSuffix(".0") + "x"
                                        is HtmlMediaDescriptor.Width -> "${descriptor.value}w"
                                    }
                                "${candidate.url} $descriptor"
                            }
                    replaceUrl(element, attribute.key, cleaned)
                }
                name in SvgReferenceAttributes && !isLocalSvgReference(value) -> {
                    element.removeAttr(attribute.key)
                    removedAttribute(name)
                }
                name in SvgAnimationValueAttributes && isSvgAnimationElement(tag) ->
                    if (!isSafeSvgAnimationValue(name, value)) {
                        element.removeAttr(attribute.key)
                        removedAttribute(name)
                    }
            }
        }
        if (
            tag == "button" ||
                tag == "select" ||
                tag == "textarea" ||
                (tag == "input" && !isTask(element))
        ) {
            element.attr("disabled", "")
        }
    }

    private fun replaceUrl(element: Element, name: String, safe: String?) {
        if (safe != null) element.attr(name, safe)
        else {
            element.removeAttr(name)
            diagnostics += HtmlDiagnostic(HtmlDiagnosticKind.BLOCKED_URL, "", name)
        }
    }

    private fun removedAttribute(name: String) {
        diagnostics += HtmlDiagnostic(HtmlDiagnosticKind.REMOVED_ATTRIBUTE, "", name)
    }

    private fun convert(node: Node, key: String): HtmlNode? =
        when (node) {
            is TextNode -> HtmlText(key, node.wholeText)
            is Element -> convertElement(node, key)
            else -> null
        }

    private fun convertElement(
        element: Element,
        key: String,
    ): HtmlElement {
        val tag = canonicalTag(element)
        val rawId = element.attr("id").ifBlank { null }
        val rawName = element.attr("name").ifBlank { null }
        val names =
            when {
                rawId == null && rawName == null -> emptyList()
                rawId != null && rawName != null && rawId != rawName ->
                    freeze(listOf(rawId, rawName))
                else -> listOf(rawId ?: rawName!!)
            }
        if (names.isNotEmpty()) {
            val frozenAncestors = freeze(ancestorStack)
            names.forEach { name ->
                anchors.putIfAbsent(name, HtmlAnchor(name, key, frozenAncestors))
            }
        }
        // 任务编号在进入子节点前生成，严格保持官方 querySelectorAll 的前序 DOM 次序。
        val task =
            if (isTask(element)) {
                HtmlTask(taskCount++, element.hasAttr("checked"), element.hasAttr("disabled"))
            } else null
        ancestorStack.add(key)
        val children =
            try {
                freeze(
                    element.childNodes().mapIndexedNotNull { i, child ->
                        convert(child, "$key.$i")
                    },
                )
            } finally {
                ancestorStack.removeAt(ancestorStack.lastIndex)
            }
        val special = specialSources[element]
        val suggestion =
            if (element.hasClass("js-suggested-changes-blob")) suggestion(element) else null
        val alert =
            if (element.hasClass("markdown-alert")) {
                HtmlAlert(
                    element
                        .classNames()
                        .firstOrNull {
                            it.startsWith("markdown-alert-") && it != "markdown-alert-title"
                        }
                        ?.removePrefix("markdown-alert-") ?: "note",
                )
            } else null
        val media =
            if (isImage(element)) {
                val candidates = imageCandidates[element] ?: emptyList()
                val url = element.attr("src").ifBlank { candidates.firstOrNull()?.url }
                url?.let { HtmlMedia(it, urls.imageFallback(it), candidates) }
            } else null
        val kind =
            when {
                special?.math != null -> HtmlSemanticKind.MATH
                special?.mermaid != null -> HtmlSemanticKind.MERMAID
                task != null -> HtmlSemanticKind.TASK_CHECKBOX
                suggestion != null -> HtmlSemanticKind.SUGGESTION
                alert != null -> HtmlSemanticKind.ALERT
                element.hasClass("tasklist-block") ||
                    element.hasClass("task-list-block") ||
                    element.hasClass("tlb") ||
                    element.hasClass("contains-task-list") -> HtmlSemanticKind.TASK_LIST_BLOCK
                element.hasAttr("data-footnote-ref") -> HtmlSemanticKind.FOOTNOTE_REFERENCE
                element.hasAttr("data-footnotes") || element.hasClass("footnotes") ->
                    HtmlSemanticKind.FOOTNOTE
                else -> HtmlSemanticKind.GENERIC
            }
        if (tag.lowercase() !in KnownTags && !isAllowedSvgTag(tag.lowercase()) && special == null) {
            diagnostics += HtmlDiagnostic(HtmlDiagnosticKind.UNSUPPORTED_ELEMENT, key, tag)
        }
        return HtmlElement(
                key = key,
                tag = tag,
                attributes =
                    freezeMap(
                        element.attributes().asList().associate { attribute ->
                            canonicalAttribute(attribute.key) to attribute.value
                        },
                    ),
                children = children,
                semantic =
                    HtmlSemantic(
                        kind = kind,
                        task = task,
                        suggestion = suggestion,
                        math = special?.math,
                        mermaid = special?.mermaid,
                        alert = alert,
                        media = media,
                        anchorNames = names,
                    ),
            )
            .also { nodes[element] = it }
    }

    private fun suggestion(element: Element): HtmlSuggestion {
        val lines =
            element.select("tr").mapNotNull { row ->
                val cells =
                    row.children().filter { it.normalName() == "td" || it.normalName() == "th" }
                val code =
                    cells.firstOrNull { it.hasClass("blob-code") || it.hasClass("diff-line-code") }
                        ?: return@mapNotNull null
                val inner = code.selectFirst(".blob-code-inner") ?: code
                val content = nodes[inner]?.children ?: emptyList()
                val change =
                    when {
                        code.hasClass("blob-code-addition") || row.hasClass("addition") ->
                            HtmlLineChange.ADDITION
                        code.hasClass("blob-code-deletion") || row.hasClass("deletion") ->
                            HtmlLineChange.DELETION
                        else -> HtmlLineChange.CONTEXT
                    }
                val numbers = cells.filter { it.hasClass("blob-num") }
                fun number(cell: Element?): Int? = cell?.attr("data-line-number")?.toIntOrNull()
                val old =
                    row.attr("data-old-line-number").toIntOrNull()
                        ?: number(numbers.firstOrNull { it.hasClass("blob-num-deletion") })
                        ?: if (change != HtmlLineChange.ADDITION) number(numbers.firstOrNull())
                        else null
                val new =
                    row.attr("data-new-line-number").toIntOrNull()
                        ?: number(numbers.firstOrNull { it.hasClass("blob-num-addition") })
                        ?: if (change != HtmlLineChange.DELETION) number(numbers.lastOrNull())
                        else null
                HtmlSuggestionLine(old, new, change, inner.wholeText(), content)
            }
        return HtmlSuggestion(
            id = element.id().ifBlank { element.attr("data-suggestion-id").ifBlank { null } },
            rawHtml = element.outerHtml(),
            lines = freeze(lines),
        )
    }

    private fun specialSource(element: Element): SpecialSource? {
        val tag = element.normalName()
        val classes = if (element.hasAttr("class")) element.classNames() else emptySet()
        val math = tag == "math-renderer" || tag == "math" || classes.any { it in MathClasses }
        if (math) {
            val source =
                firstAttribute(element, "data-math", "data-latex", "data-source", "data-code")
                    ?: element.selectFirst("annotation[encoding=application/x-tex]")?.wholeText()
                    ?: element.selectFirst(".math")?.wholeText()
                    ?: element.wholeText()
            val dataType = element.attr("data-type").lowercase()
            val display =
                dataType == "display" ||
                    dataType == "block" ||
                    element.attr("display") == "block" ||
                    classes.any { it in DisplayMathClasses } ||
                    source.trim().startsWith("$$") ||
                    source.trim().startsWith("\\[")
            val stripped = stripMathDelimiters(source)
            if (stripped.isBlank()) invalidMetadata("math source missing")
            return SpecialSource(math = HtmlMath(stripped, display))
        }
        val mermaidMarker =
            element.attr("data-type").equals("mermaid", true) ||
                classes.any { it in MermaidClasses } ||
                (tag == "pre" &&
                    element.selectFirst("code.language-mermaid, code.lang-mermaid") != null)
        val carrier =
            if (mermaidMarker && !element.hasAttr("data-json")) {
                element.selectFirst(
                    ".js-render-enrichment-target[data-json], [data-json], [data-plain]",
                ) ?: element
            } else element
        val json = carrier.attr("data-json").takeIf(String::isNotBlank)
        val jsonValue =
            if (json != null) {
                try {
                    Json.parseToJsonElement(json)
                } catch (_: SerializationException) {
                    if (mermaidMarker) invalidMetadata("data-json is not valid JSON")
                    null
                }
            } else null
        val mermaid =
            mermaidMarker ||
                ((jsonValue as? JsonObject)?.get("lang") as? JsonPrimitive)?.content == "mermaid" ||
                ((jsonValue as? JsonObject)?.get("type") as? JsonPrimitive)?.content == "mermaid"
        if (mermaid) {
            val plain =
                carrier.attr("data-plain").takeUnless {
                    it.isBlank() || it == "true" || it == "false"
                }
            val source =
                jsonValue?.let { jsonSource(it) }
                    ?: firstAttribute(carrier, "data-source", "data-code")
                    ?: plain
                    ?: element.selectFirst("pre code")?.wholeText()
                    ?: element.wholeText()
            if (source.isBlank()) invalidMetadata("mermaid source missing")
            return SpecialSource(mermaid = HtmlMermaid(source))
        }
        return null
    }

    private fun invalidMetadata(detail: String) {
        diagnostics += HtmlDiagnostic(HtmlDiagnosticKind.INVALID_METADATA, "", detail)
    }
}

private data class SpecialSource(val math: HtmlMath? = null, val mermaid: HtmlMermaid? = null)

private fun jsonSource(json: JsonElement, depth: Int = 0): String? {
    if (depth >= 64) throw HtmlParseException("JSON 元数据嵌套深度超过允许范围")
    return when (json) {
        is JsonPrimitive -> json.takeIf { it.isString }?.content
        is JsonArray -> json.firstNotNullOfOrNull { jsonSource(it, depth + 1) }
        is JsonObject -> {
            val direct = JsonSourceDirectKeys.firstNotNullOfOrNull { key ->
                (json[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            }
            direct
                ?: JsonSourceNestedKeys.firstNotNullOfOrNull { key ->
                    json[key]?.let { jsonSource(it, depth + 1) }
                }
        }
    }
}

private val JsonSourceDirectKeys = listOf("source", "code", "raw", "text")
private val JsonSourceNestedKeys = listOf("data", "payload", "content")
private val MathDelimiters = listOf("$$" to "$$", "\\[" to "\\]", "\\(" to "\\)", "$" to "$")

private fun firstAttribute(element: Element, vararg names: String): String? =
    names.firstNotNullOfOrNull {
        element.attr(it).takeIf(String::isNotBlank)
    }

private fun stripMathDelimiters(raw: String): String {
    val source = raw.trim()
    for ((start, end) in MathDelimiters) {
        if (
            source.length >= start.length + end.length &&
                source.startsWith(start) &&
                source.endsWith(end)
        ) {
            return source.substring(start.length, source.length - end.length)
        }
    }
    return source
}

private fun isTask(element: Element): Boolean =
    element.hasAttr("class") && element.classNames().any { it in TaskClasses }

private fun isAllowedAttribute(name: String): Boolean =
    isSafeName(name) &&
        (name.startsWith("data-") ||
            name.startsWith("aria-") ||
            name in AllowedAttributes ||
            name in SvgAttributes)

private fun isSafeName(name: String): Boolean =
    name.isNotEmpty() &&
        (name.first() in 'a'..'z' || name.first() == '_') &&
        name.all { it in 'a'..'z' || it in '0'..'9' || it in "_:-." }

internal fun cleanStyle(raw: String, svg: Boolean = false, keyframe: Boolean = false): String =
    splitSvgDeclarations(stripSvgCssComments(raw))
        .mapNotNull { declaration ->
            val separator = declaration.indexOf(':')
            if (separator < 0) return@mapNotNull null
            val name = declaration.substring(0, separator).trim().lowercase()
            val value = declaration.substring(separator + 1).trim()
            val customProperty = svg && name.matches(CssCustomPropertyName)
            val allowed =
                customProperty ||
                    if (keyframe) name in SvgAnimatableAttributes
                    else
                        name in AllowedStyleProperties ||
                            (svg &&
                                (name in SvgAnimatableAttributes ||
                                    name in SvgAnimationProperties ||
                                    name in SvgExtendedStyleProperties))
            if (!allowed || !isSafePresentationValue(value) || SvgCssUrl.containsMatchIn(value))
                null
            else "$name: $value"
        }
        .joinToString("; ")

internal fun isSafeSvgPresentationValue(value: String): Boolean =
    isSafePresentationValue(value) && !SvgCssUrl.containsMatchIn(value)

internal fun isSafeSvgDataImage(value: String): Boolean = isSafeSvgEmbeddedImage(value)

private fun isSafePresentationValue(value: String): Boolean =
    value.isNotBlank() &&
        value.length <= 4096 &&
        value.none { it.code < 0x20 || it in "\\<>{}@" } &&
        !UnsafePresentationSyntax.containsMatchIn(value)

private val SvgCssUrl = Regex("url\\s*\\(", RegexOption.IGNORE_CASE)
private val UnsafePresentationSyntax =
    Regex("(?:expression\\s*\\(|javascript:|https?:|file:|content:|data:)", RegexOption.IGNORE_CASE)

/** Both inline HTML SVGs and standalone SVGs use this attribute and security policy. */
internal fun sanitizeSvgAttributes(element: Element) {
    val tag = element.normalName()
    element.tagName(SvgTags[tag] ?: tag)
    element.attributes().asList().forEach { attribute ->
        val name = attribute.key.lowercase()
        var value = attribute.value
        val allowed =
            name in SvgAttributes ||
                name in SvgCommonAttributes ||
                ((name.startsWith("aria-") || name.startsWith("data-")) && isSafeName(name))
        val keep =
            when {
                !allowed || name.startsWith("on") -> false
                name == "xmlns" -> value == "http://www.w3.org/2000/svg"
                name == "xmlns:xlink" -> value == "http://www.w3.org/1999/xlink"
                name == "style" -> {
                    value = cleanStyle(value, svg = true)
                    value.isNotEmpty()
                }
                name == "href" || name == "xlink:href" ->
                    if (tag == "image") isSafeSvgEmbeddedImage(value)
                    else value.matches(SvgFragment)
                name in SvgAnimationValueAttributes && isSvgAnimationElement(tag) -> {
                    val safe = isSafeSvgAnimationValue(name, value)
                    if (safe && name == "attributename") value = canonicalAttribute(value)
                    safe
                }
                name in SvgReferenceAttributes ->
                    isSafePresentationValue(value) && isLocalSvgReference(value)
                else -> isSafePresentationValue(value) && !SvgCssUrl.containsMatchIn(value)
            }
        element.removeAttr(attribute.key)
        if (keep) element.attr(canonicalAttribute(name), value)
    }
}

/** Preserve the painted subtree and inherited transforms, never the navigation target. */
internal fun normalizeSvgTag(element: Element): String {
    if (element.normalName() == "a") {
        element.tagName("g")
        element.removeAttr("href").removeAttr("xlink:href").removeAttr("target")
    }
    return element.normalName()
}

internal fun isAllowedSvgTag(tag: String): Boolean = tag in SvgElementTags

internal fun isAllowedSvgSelector(selector: String): Boolean =
    selector.isNotBlank() &&
        selector.length <= 512 &&
        selector.matches(SvgSelector) &&
        !UnsafePresentationSyntax.containsMatchIn(selector) &&
        !SvgCssUrl.containsMatchIn(selector)

private val SvgCommonAttributes =
    setOf(
        "id",
        "class",
        "style",
        "width",
        "height",
        "xmlns",
        "xmlns:xlink",
        "href",
        "xlink:href",
        "role",
        "tabindex",
        "lang",
    )
private val SvgFragment = Regex("#[-A-Za-z0-9_.:]+")
private val SvgEmbeddedImage =
    Regex(
        "^data:image/(?:svg\\+xml|png|jpe?g|gif|webp);base64,([A-Za-z0-9+/]+={0,2})$",
        RegexOption.IGNORE_CASE,
    )
private const val MaxEmbeddedSvgImageLength = 1_000_000

/** 徽标常把 logo 以 data URI 嵌进 `<image>`；只放行可内联解码的位图/嵌套 SVG。 */
private fun isSafeSvgEmbeddedImage(value: String): Boolean {
    if (value.length > MaxEmbeddedSvgImageLength) return false
    val payload = SvgEmbeddedImage.matchEntire(value.trim())?.groupValues?.get(1) ?: return false
    return payload.length % 4 == 0
}

private val SvgElementTags =
    setOf(
        "svg",
        "g",
        "path",
        "rect",
        "circle",
        "ellipse",
        "line",
        "polyline",
        "polygon",
        "text",
        "tspan",
        "textpath",
        "defs",
        "lineargradient",
        "radialgradient",
        "stop",
        "use",
        "image",
        "symbol",
        "clippath",
        "mask",
        "pattern",
        "title",
        "desc",
        "style",
        "animate",
        "animatecolor",
        "animatetransform",
        "animatemotion",
        "set",
        "mpath",
        "marker",
        "switch",
        "view",
        "filter",
        "feblend",
        "fecolormatrix",
        "fecomponenttransfer",
        "fecomposite",
        "feconvolvematrix",
        "fediffuselighting",
        "fedisplacementmap",
        "fedistantlight",
        "fedropshadow",
        "feflood",
        "fefunca",
        "fefuncb",
        "fefuncg",
        "fefuncr",
        "fegaussianblur",
        "femerge",
        "femergenode",
        "femorphology",
        "feoffset",
        "fepointlight",
        "fespecularlighting",
        "fespotlight",
        "fetile",
        "feturbulence",
    )
private val CssCustomPropertyName = Regex("--[a-z0-9_-]+")
private val SvgExtendedStyleProperties =
    setOf(
        "transform",
        "transform-origin",
        "transform-box",
        "scale",
        "translate",
        "rotate",
        "will-change",
        "transition",
        "transition-property",
        "transition-duration",
        "transition-timing-function",
        "transition-delay",
        "clip-path",
        "clip-rule",
        "mask",
        "filter",
        "mix-blend-mode",
        "isolation",
        "vector-effect",
        "shape-rendering",
        "text-rendering",
        "paint-order",
        "alignment-baseline",
        "baseline-shift",
        "stroke-miterlimit",
        "background",
        "background-image",
        "background-size",
        "background-position",
        "background-repeat",
        "background-clip",
        "-webkit-background-clip",
        "-webkit-text-fill-color",
        "box-shadow",
        "text-shadow",
        "box-sizing",
        "overflow",
        "overflow-x",
        "overflow-y",
        "position",
        "top",
        "right",
        "bottom",
        "left",
        "inset",
        "z-index",
        "flex",
        "flex-direction",
        "flex-wrap",
        "flex-grow",
        "flex-shrink",
        "flex-basis",
        "justify-content",
        "align-items",
        "align-content",
        "align-self",
        "gap",
        "row-gap",
        "column-gap",
        "grid-template-columns",
        "grid-template-rows",
        "place-items",
        "user-select",
        "pointer-events",
        "border-top",
        "border-right",
        "border-bottom",
        "border-left",
        "outline",
        "text-overflow",
    )
private val SvgAnimationProperties =
    setOf(
        "animation",
        "animation-name",
        "animation-duration",
        "animation-delay",
        "animation-timing-function",
        "animation-iteration-count",
        "animation-direction",
        "animation-fill-mode",
        "animation-play-state",
    )

/** SVG stylesheets keep only local presentation rules and browser animation constructs. */
private fun cleanSvgCss(raw: String): String = sanitizeSvgStylesheet(raw)

/** 动画只能驱动几何与绘制属性，不能改 href 等跳转目标。 */
private fun isSvgAnimationElement(tag: String): Boolean = tag.startsWith("animate") || tag == "set"

private fun isSafeSvgAnimationValue(name: String, value: String): Boolean {
    if (value.isEmpty() || value.length > 4096) return false
    if (name == "attributename") return value.lowercase() in SvgAnimatableAttributes
    if (name == "attributetype")
        return value.equals("XML", ignoreCase = true) || value.equals("CSS", ignoreCase = true)
    return isSafePresentationValue(value) &&
        !SvgCssUrl.containsMatchIn(value) &&
        value.none { it in "&\"'" }
}

private val LocalSvgReferencePattern =
    Regex("url\\(\\s*(['\"]?)#[-A-Za-z0-9_.:]+\\1\\s*\\)", RegexOption.IGNORE_CASE)

private fun isLocalSvgReference(value: String): Boolean {
    if (!SvgCssUrl.containsMatchIn(value)) return true
    return LocalSvgReferencePattern.matches(value.trim())
}

private fun canonicalTag(element: Element): String =
    SvgTags[element.normalName()] ?: element.normalName()

private fun isImage(element: Element): Boolean =
    element.normalName() == "img" ||
        (element.normalName() == "source" && element.parent()?.normalName() == "picture")

private fun canonicalAttribute(name: String): String =
    SvgAttributeNames[name.lowercase()] ?: name.lowercase()

internal fun <T> freeze(values: Collection<T>): List<T> =
    if (values.isEmpty()) emptyList() else Collections.unmodifiableList(ArrayList(values))

private fun <K, V> freezeMap(values: Map<K, V>): Map<K, V> =
    if (values.isEmpty()) emptyMap() else Collections.unmodifiableMap(LinkedHashMap(values))

private val RemovedTags =
    setOf(
        "script",
        "iframe",
        "frame",
        "frameset",
        "object",
        "embed",
        "base",
        "meta",
        "link",
        "style",
        "form",
        "template",
        "applet",
        "noscript",
        "foreignobject",
    )

private val SvgAnimationValueAttributes =
    setOf(
        "attributename",
        "attributetype",
        "values",
        "from",
        "to",
        "by",
        "begin",
        "end",
        "dur",
        "keytimes",
        "keysplines",
        "repeatcount",
        "repeatdur",
    )

private val SvgAnimatableAttributes =
    setOf(
        "d",
        "transform",
        "gradienttransform",
        "patterntransform",
        "opacity",
        "fill",
        "fill-opacity",
        "stroke",
        "stroke-opacity",
        "stroke-width",
        "stroke-dashoffset",
        "stroke-dasharray",
        "points",
        "x",
        "y",
        "x1",
        "y1",
        "x2",
        "y2",
        "cx",
        "cy",
        "r",
        "rx",
        "ry",
        "width",
        "height",
        "offset",
        "dx",
        "dy",
        "rotate",
        "startoffset",
        "font-size",
        "letter-spacing",
        "stop-color",
        "stop-opacity",
        "viewbox",
        "textlength",
        "lengthadjust",
        "color",
        "background",
        "background-color",
        "background-position",
        "visibility",
        "transform-origin",
        "scale",
        "translate",
        "rotate",
        "clip-path",
        "filter",
        "box-shadow",
        "text-shadow",
        "border-color",
        "top",
        "left",
        "right",
        "bottom",
        "margin",
        "padding",
    )

private val SvgSelector = Regex("[A-Za-z0-9_#.,*\\-\\s>+~:()\\[\\]=\"'^$|]+")

private val TaskClasses =
    setOf("task-list-item-checkbox", "tlb-checkbox", "tlb-issue-reference-number")
private val MathClasses =
    setOf("math", "math-inline", "math-display", "js-inline-math", "js-display-math")
private val DisplayMathClasses = setOf("math-display", "js-display-math", "display-math")
private val MermaidClasses =
    setOf("mermaid", "language-mermaid", "lang-mermaid", "highlight-source-mermaid")

private val AllowedAttributes =
    setOf(
        "id",
        "name",
        "class",
        "style",
        "title",
        "lang",
        "dir",
        "role",
        "hidden",
        "href",
        "src",
        "srcset",
        "sizes",
        "media",
        "poster",
        "alt",
        "width",
        "height",
        "align",
        "valign",
        "colspan",
        "rowspan",
        "scope",
        "start",
        "reversed",
        "value",
        "type",
        "checked",
        "disabled",
        "open",
        "controls",
        "loop",
        "muted",
        "preload",
        "loading",
        "decoding",
        "kind",
        "srclang",
        "label",
        "default",
        "datetime",
        "cite",
        "xmlns",
        "xmlns:xlink",
        "xlink:href",
        "tabindex",
        "encoding",
    )

private val AllowedStyleProperties =
    setOf(
        "color",
        "background-color",
        "text-align",
        "vertical-align",
        "font-weight",
        "font-style",
        "font-size",
        "line-height",
        "text-decoration",
        "text-decoration-line",
        "white-space",
        "width",
        "height",
        "min-width",
        "max-width",
        "min-height",
        "max-height",
        "display",
        "visibility",
        "float",
        "font",
        "word-spacing",
        "font-family",
        "letter-spacing",
        "word-break",
        "overflow-wrap",
        "clear",
        "padding",
        "padding-left",
        "padding-right",
        "padding-top",
        "padding-bottom",
        "margin",
        "margin-left",
        "margin-right",
        "margin-top",
        "margin-bottom",
        "border",
        "border-width",
        "border-style",
        "border-color",
        "border-radius",
        "fill",
        "stroke",
        "fill-opacity",
        "fill-rule",
        "stroke-opacity",
        "stroke-width",
        "stroke-linecap",
        "stroke-linejoin",
        "stroke-dasharray",
        "stroke-dashoffset",
        "stop-color",
        "stop-opacity",
        "opacity",
        "text-anchor",
        "dominant-baseline",
        "font-variant",
        "text-transform",
    )

private val SvgAttributeNames =
    listOf(
            "viewBox",
            "preserveAspectRatio",
            "gradientUnits",
            "gradientTransform",
            "patternUnits",
            "patternContentUnits",
            "patternTransform",
            "clipPathUnits",
            "maskUnits",
            "maskContentUnits",
            "spreadMethod",
            "markerWidth",
            "markerHeight",
            "markerUnits",
            "refX",
            "refY",
            "textLength",
            "lengthAdjust",
            "startOffset",
            "pathLength",
            "attributeName",
            "attributeType",
            "calcMode",
            "keyTimes",
            "keySplines",
            "repeatCount",
            "repeatDur",
            "filterUnits",
            "primitiveUnits",
            "stdDeviation",
            "baseFrequency",
            "numOctaves",
            "kernelMatrix",
            "kernelUnitLength",
            "keyPoints",
            "keySplines",
            "keyTimes",
            "targetX",
            "targetY",
            "edgeMode",
            "preserveAlpha",
            "surfaceScale",
            "diffuseConstant",
            "specularConstant",
            "specularExponent",
            "limitingConeAngle",
            "pointsAtX",
            "pointsAtY",
            "pointsAtZ",
            "xChannelSelector",
            "yChannelSelector",
            "stitchTiles",
            "tableValues",
            "systemLanguage",
            "requiredExtensions",
            "requiredFeatures",
            "viewTarget",
            "zoomAndPan",
            "preserveAspectRatio",
            "imageRendering",
        )
        .associateBy(String::lowercase)

private val SvgAttributes =
    SvgAttributeNames.keys +
        setOf(
            "d",
            "fill",
            "fill-rule",
            "fill-opacity",
            "stroke",
            "stroke-width",
            "stroke-linecap",
            "stroke-linejoin",
            "stroke-miterlimit",
            "stroke-dasharray",
            "stroke-dashoffset",
            "stroke-opacity",
            "opacity",
            "x",
            "y",
            "x1",
            "y1",
            "x2",
            "y2",
            "cx",
            "cy",
            "r",
            "rx",
            "ry",
            "points",
            "transform",
            "transform-origin",
            "transform-box",
            "color",
            "visibility",
            "alignment-baseline",
            "baseline-shift",
            "shape-rendering",
            "text-rendering",
            "paint-order",
            "mix-blend-mode",
            "isolation",
            "clip-path",
            "clip-rule",
            "fx",
            "fy",
            "fr",
            "mask",
            "offset",
            "stop-color",
            "stop-opacity",
            "orientation",
            "orient",
            "vector-effect",
            "text-anchor",
            "dominant-baseline",
            "font-family",
            "font-size",
            "font-style",
            "font-weight",
            "font-variant",
            "letter-spacing",
            "word-spacing",
            "text-decoration",
            "xml:space",
            "dx",
            "dy",
            "rotate",
            "dur",
            "begin",
            "end",
            "values",
            "from",
            "to",
            "by",
            "restart",
            "additive",
            "accumulate",
            "min",
            "max",
            "type",
            "path",
            "media",
            "target",
            "version",
            "focusable",
            "display",
            "overflow",
            "filter",
            "marker-start",
            "marker-mid",
            "marker-end",
            "in",
            "in2",
            "result",
            "mode",
            "operator",
            "k1",
            "k2",
            "k3",
            "k4",
            "order",
            "divisor",
            "bias",
            "azimuth",
            "elevation",
            "scale",
            "seed",
            "flood-color",
            "flood-opacity",
            "lighting-color",
            "color-interpolation",
            "color-interpolation-filters",
            "amplitude",
            "exponent",
            "intercept",
            "slope",
            "radius",
            "z",
        )

private val SvgReferenceAttributes =
    setOf(
        "fill",
        "stroke",
        "clip-path",
        "mask",
        "filter",
        "marker-start",
        "marker-mid",
        "marker-end",
    )

private val SvgTags =
    listOf(
            "linearGradient",
            "radialGradient",
            "clipPath",
            "textPath",
            "animate",
            "animateColor",
            "animateTransform",
            "animateMotion",
            "set",
            "foreignObject",
            "marker",
            "mpath",
            "feBlend",
            "feColorMatrix",
            "feComponentTransfer",
            "feComposite",
            "feConvolveMatrix",
            "feDiffuseLighting",
            "feDisplacementMap",
            "feDistantLight",
            "feDropShadow",
            "feFlood",
            "feFuncA",
            "feFuncB",
            "feFuncG",
            "feFuncR",
            "feGaussianBlur",
            "feMerge",
            "feMergeNode",
            "feMorphology",
            "feOffset",
            "fePointLight",
            "feSpecularLighting",
            "feSpotLight",
            "feTile",
            "feTurbulence",
        )
        .associateBy(String::lowercase)

private val KnownTags =
    setOf(
        "a",
        "abbr",
        "article",
        "aside",
        "b",
        "bdi",
        "bdo",
        "blockquote",
        "br",
        "caption",
        "cite",
        "code",
        "col",
        "colgroup",
        "dd",
        "del",
        "details",
        "dfn",
        "div",
        "dl",
        "dt",
        "em",
        "figcaption",
        "figure",
        "footer",
        "h1",
        "h2",
        "h3",
        "h4",
        "h5",
        "h6",
        "header",
        "hr",
        "i",
        "img",
        "input",
        "ins",
        "kbd",
        "li",
        "main",
        "mark",
        "nav",
        "ol",
        "p",
        "pre",
        "q",
        "rp",
        "rt",
        "ruby",
        "s",
        "samp",
        "section",
        "small",
        "span",
        "strong",
        "sub",
        "summary",
        "sup",
        "table",
        "tbody",
        "td",
        "tfoot",
        "th",
        "thead",
        "time",
        "tr",
        "u",
        "ul",
        "var",
        "wbr",
        "button",
        "select",
        "textarea",
        "option",
        "audio",
        "video",
        "picture",
        "source",
        "track",
        "svg",
        "g",
        "path",
        "rect",
        "circle",
        "ellipse",
        "line",
        "polyline",
        "polygon",
        "text",
        "tspan",
        "defs",
        "lineargradient",
        "radialgradient",
        "stop",
        "use",
        "symbol",
        "clippath",
        "mask",
        "pattern",
        "title",
        "desc",
        "image",
        "textpath",
        "math",
        "math-renderer",
        "mrow",
        "mi",
        "mn",
        "mo",
        "msup",
        "msub",
        "mfrac",
        "msqrt",
        "mroot",
        "mtable",
        "mtr",
        "mtd",
        "semantics",
        "annotation",
        "mtext",
    )
