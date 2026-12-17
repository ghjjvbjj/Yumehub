package moe.yumeyuka.yumehub.feature.markdown

import moe.yumeyuka.markdown.compose.NativeHtmlHeading

internal fun readingKey(namespace: String, url: String, ref: String?, readme: Boolean): String =
    "v2:" + svgContentHash("$namespace\n${url.substringBefore('#')}\n${ref.orEmpty()}\n$readme")

internal data class ReadingPosition(
    val index: Int,
    val offset: Int,
    val heading: NativeHtmlHeading? = null,
)

/** Prepared off the UI thread. Only hashes and numeric positions go into preferences. */
internal class ReadingSections(val headings: List<NativeHtmlHeading>) {
    private val ids = buildList {
        val seen = mutableMapOf<String, Int>()
        for (heading in headings) {
            val name = "${heading.level}:${heading.title}"
            val ordinal = seen[name] ?: 0
            seen[name] = ordinal + 1
            add(svgContentHash("$ordinal:$name"))
        }
    }

    fun encode(index: Int, offset: Int): String {
        val section = headings.indexOfLast { it.block <= index }
        val relative = index - (headings.getOrNull(section)?.block ?: 0)
        return "$index:$offset:$relative:${ids.getOrNull(section).orEmpty()}"
    }

    fun restore(value: String, count: Int): ReadingPosition? {
        if (count <= 0) return null
        val fields = value.split(':', limit = 4)
        if (fields.size != 4) return null
        val index = fields[0].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val offset = fields[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val relative = fields[2].toIntOrNull()?.takeIf { it in 0..index } ?: return null
        val section = ids.indexOf(fields[3])
        val heading =
            headings.getOrNull(section)
                ?: return ReadingPosition(
                    index.coerceAtMost(count - 1),
                    if (index < count) offset else 0,
                )
        // An edited section may have shrunk. Do not jump past its next heading.
        val end = headings.getOrNull(section + 1)?.block ?: count
        val distance = relative.coerceAtMost((end - heading.block - 1).coerceAtLeast(0))
        return ReadingPosition(
            heading.block + distance,
            if (distance == relative) offset else 0,
            heading,
        )
    }
}
