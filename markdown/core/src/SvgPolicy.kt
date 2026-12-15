package moe.yumeyuka.markdown.core

/** Pure response routing seam shared by the Markdown image slot and deterministic tests. */
enum class SvgResponseKind {
    SVG,
    BITMAP,
    FAILURE,
}

fun classifySvgResponse(
    successful: Boolean,
    contentType: String?,
    prefix: String,
    bodyBytes: Long,
): SvgResponseKind {
    if (!successful) return SvgResponseKind.FAILURE
    val svgMime =
        contentType?.substringBefore(';')?.trim().equals("image/svg+xml", ignoreCase = true)
    val root = SvgRootPattern.containsMatchIn(prefix.take(8192))
    return when {
        !svgMime && !root -> SvgResponseKind.BITMAP
        bodyBytes > 1_000_000L -> SvgResponseKind.FAILURE
        else -> SvgResponseKind.SVG
    }
}

private val SvgRootPattern = Regex("<\\s*svg(?:\\s|/?>)", RegexOption.IGNORE_CASE)

/** Resolves valid explicit dimensions and otherwise preserves the viewBox aspect ratio. */
fun resolveSvgIntrinsicDimensions(document: SanitizedSvgDocument): Pair<Float, Float>? =
    svgDimensions(
        document.width?.takeIf { it.isFinite() && it > 0f },
        document.height?.takeIf { it.isFinite() && it > 0f },
        document.viewBox,
    )

/** Size an already-sanitized inline element without compiling its animations during layout. */
fun resolveSvgIntrinsicDimensions(element: HtmlElement): Pair<Float, Float>? {
    if (element.tag != "svg") return null
    val style = element.attr("style").orEmpty().properties()
    return svgDimensions(
        svgLength(style["width"] ?: element.attr("width").orEmpty()),
        svgLength(style["height"] ?: element.attr("height").orEmpty()),
        parseSvgViewBox(element.attr("viewBox").orEmpty()),
    )
}

private fun svgDimensions(
    width: Float?,
    height: Float?,
    viewBox: SvgViewBox?,
): Pair<Float, Float>? {
    if (width != null && height != null) return width to height
    val box =
        viewBox?.takeIf {
            it.width.isFinite() && it.width > 0f && it.height.isFinite() && it.height > 0f
        } ?: return null
    val resolvedWidth =
        width
            ?: if (height != null) (height.toDouble() * box.width / box.height).toFloat()
            else box.width
    val resolvedHeight =
        height
            ?: if (width != null) (width.toDouble() * box.height / box.width).toFloat()
            else box.height
    return if (
        resolvedWidth.isFinite() &&
            resolvedWidth > 0f &&
            resolvedHeight.isFinite() &&
            resolvedHeight > 0f
    )
        resolvedWidth to resolvedHeight
    else null
}
