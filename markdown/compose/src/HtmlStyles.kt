package moe.yumeyuka.markdown.compose

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 颜色由宿主提供；默认派生色仅继承宿主调色板，不绑定应用主题。 */
@Immutable
data class HtmlPalette(
    val textPrimary: Color,
    val textSecondary: Color,
    val background: Color,
    val link: Color,
    val border: Color,
    val codeBackground: Color,
    val isDark: Boolean = false,
    val textTertiary: Color = textSecondary,
    val heading: Color = textPrimary,
    val h6: Color = textSecondary,
    val horizontalRule: Color = border,
    val quote: Color = textSecondary,
    val quoteBorder: Color = border,
    val mention: Color = textPrimary,
    val mentionViewerForeground: Color = mention,
    val mentionBackground: Color = Color.Transparent,
    val markBackground: Color = if (isDark) Color(0x66E3B341) else Color(0x66FFF59D),
    val markText: Color = textPrimary,
    val tableHeaderBackground: Color = background,
    val tableAlternateBackground: Color = codeBackground,
    val tableBorder: Color = border,
    val kbd: Color = textSecondary,
    val kbdBackground: Color = codeBackground,
    val kbdBorder: Color = border,
    val deletionBackground: Color = Color.Transparent,
    val deletionText: Color = textPrimary,
    val deletionNumberBackground: Color = deletionBackground,
    val deletionNumberText: Color = deletionText,
    val deletionEmphasisBackground: Color = deletionBackground,
    val deletionEmphasisText: Color = deletionText,
    val additionBackground: Color = Color.Transparent,
    val additionText: Color = textPrimary,
    val additionNumberBackground: Color = additionBackground,
    val additionNumberText: Color = additionText,
    val additionEmphasisBackground: Color = additionBackground,
    val additionEmphasisText: Color = additionText,
    val changedBackground: Color = Color.Transparent,
    val changedText: Color = textPrimary,
    val taskHeaderBackground: Color = tableHeaderBackground,
    val alertColors: Map<String, Color> = emptyMap(),
    val syntaxColors: Map<String, Color> = emptyMap(),
    val syntaxBackgrounds: Map<String, Color> = emptyMap(),
    val referenceIconColors: Map<String, Color> = emptyMap(),
) {
    fun alertColor(kind: String): Color = alertColors[kind.lowercase()] ?: link
}

/** em 比例与 assets 的 markdown.css 保持一致，基准字号和字体交给宿主校准。 */
@Immutable
data class HtmlTypography(
    val bodyFontFamily: FontFamily = FontFamily.Default,
    val codeFontFamily: FontFamily = FontFamily.Monospace,
    val bodyFontSize: TextUnit = 16.sp,
    val bodyLineHeightMultiplier: Float = 1.5f,
    val headingLineHeightMultiplier: Float = 1.25f,
    val codeFontScale: Float = 0.85f,
    val codeLineHeightMultiplier: Float = 1.45f,
    val kbdFontScale: Float = 0.7f,
    val kbdLineHeightMultiplier: Float = 1.2f,
    val suggestionFontSize: TextUnit = 12.sp,
    val suggestionLineHeight: TextUnit = 20.sp,
) {
    init {
        require(bodyFontSize.isSp && bodyFontSize.value > 0f)
        require(bodyLineHeightMultiplier > 0f)
        require(headingLineHeightMultiplier > 0f)
        require(codeFontScale > 0f && codeLineHeightMultiplier > 0f)
        require(kbdFontScale > 0f && kbdLineHeightMultiplier > 0f)
    }

    fun headingScale(level: Int): Float =
        when (level.coerceIn(1, 6)) {
            1 -> 2f
            2 -> 1.5f
            3 -> 1.25f
            4 -> 1f
            5 -> 0.875f
            else -> 0.85f
        }

    fun bodyStyle(color: Color = Color.Unspecified): TextStyle =
        textStyle(
            color = color,
            fontFamily = bodyFontFamily,
            fontSize = bodyFontSize,
            lineHeight = bodyFontSize * bodyLineHeightMultiplier,
        )

    fun headingStyle(level: Int, color: Color = Color.Unspecified): TextStyle {
        val size = bodyFontSize * headingScale(level)
        return textStyle(
            color = color,
            fontFamily = bodyFontFamily,
            fontSize = size,
            lineHeight = size * headingLineHeightMultiplier,
            fontWeight = FontWeight.SemiBold,
        )
    }

    fun codeStyle(color: Color = Color.Unspecified): TextStyle {
        val size = bodyFontSize * codeFontScale
        return textStyle(
            color = color,
            fontFamily = codeFontFamily,
            fontSize = size,
            lineHeight = size * codeLineHeightMultiplier,
        )
    }

    fun kbdStyle(color: Color = Color.Unspecified): TextStyle {
        val size = bodyFontSize * kbdFontScale
        return textStyle(
            color = color,
            fontFamily = codeFontFamily,
            fontSize = size,
            lineHeight = size * kbdLineHeightMultiplier,
        )
    }

    fun suggestionStyle(color: Color = Color.Unspecified): TextStyle =
        textStyle(
            color = color,
            fontFamily = codeFontFamily,
            fontSize = suggestionFontSize,
            lineHeight = suggestionLineHeight,
        )

    private fun textStyle(
        color: Color,
        fontFamily: FontFamily,
        fontSize: TextUnit,
        lineHeight: TextUnit,
        fontWeight: FontWeight = FontWeight.Normal,
    ): TextStyle =
        TextStyle(
            color = color,
            fontFamily = fontFamily,
            fontSize = fontSize,
            fontWeight = fontWeight,
            lineHeight = lineHeight,
            platformStyle = DefaultHtmlPlatformTextStyle,
            lineHeightStyle = DefaultHtmlLineHeightStyle,
        )
}

/** px 型间距以 dp 表示；随字号变化的 CSS em 单独保留，供布局按实际字体尺寸换算。 */
@Immutable
data class HtmlSpacing(
    val blockGap: Dp = 16.dp,
    val headingTop: Dp = 24.dp,
    val headingBottom: Dp = 16.dp,
    val headingUnderlinePaddingEm: Float = 0.3f,
    val listIndentEm: Float = 1.5f,
    val listItemGapEm: Float = 0.25f,
    val orderedListIndent: Dp = 28.dp,
    val nestedListItemMargin: Dp = 24.dp,
    val quotePaddingEm: Float = 1f,
    val quoteBorderWidth: Dp = 4.dp,
    val quoteBorderRadius: Dp = 2.dp,
    val borderWidth: Dp = 1.dp,
    val tableCellHorizontal: Dp = 13.dp,
    val tableCellVertical: Dp = 6.dp,
    val codePadding: Dp = 16.dp,
    val codeRadius: Dp = 12.dp,
    val inlineCodeRadius: Dp = 5.dp,
    val kbdRadius: Dp = 4.dp,
    val alertHorizontalPadding: Dp = 16.dp,
    val alertVerticalPadding: Dp = 8.dp,
    val alertBorderWidthEm: Float = 0.25f,
    val suggestionRadius: Dp = 4.dp,
    val suggestionPadding: Dp = 8.dp,
    val suggestionNumberMinWidth: Dp = 40.dp,
    val suggestionNumberHorizontal: Dp = 8.dp,
    val horizontalRuleVertical: Dp = 24.dp,
    val horizontalRuleHeightEm: Float = 0.25f,
    val definitionIndent: Dp = 16.dp,
)

/** 空文案表示宿主未提供相应操作，渲染器应隐藏可选按钮。 */
@Immutable
data class HtmlStrings(
    val applySuggestion: String = "",
    val applyingSuggestion: String = "",
    val detailsExpand: String = "",
    val detailsCollapse: String = "",
    val renderingFailed: String = "",
    val unsupportedContent: String = "",
    val retry: String = "",
    val copyCode: String = "",
    val copiedCode: String = "",
    val wrapCode: String = "",
    val unwrapCode: String = "",
)

@Immutable
data class HtmlStyles(
    val palette: HtmlPalette,
    val typography: HtmlTypography = HtmlTypography(),
    val spacing: HtmlSpacing = HtmlSpacing(),
    val strings: HtmlStrings = HtmlStrings(),
) {
    private val compiledSyntaxColors: Map<String, List<CompiledSelectorRule>> =
        compileSelectorRules(palette.syntaxColors)
    private val compiledSyntaxBackgrounds: Map<String, List<CompiledSelectorRule>> =
        compileSelectorRules(palette.syntaxBackgrounds)

    fun bodyStyle(): TextStyle = typography.bodyStyle(palette.textPrimary)

    fun headingStyle(level: Int): TextStyle =
        typography.headingStyle(
            level = level,
            color = if (level == 6) palette.h6 else palette.heading,
        )

    fun codeStyle(): TextStyle = typography.codeStyle(palette.textPrimary)

    fun kbdStyle(): TextStyle = typography.kbdStyle(palette.kbd)

    fun suggestionStyle(): TextStyle = typography.suggestionStyle(palette.textPrimary)

    fun alertColor(kind: String): Color = palette.alertColor(kind)

    /** 仅映射已知 GitHub class 和宿主传入的高亮规则，不解释任意 CSS。 */
    fun inlineStyleForClasses(
        classes: Set<String>,
        ancestorClasses: List<Set<String>> = emptyList(),
    ): SpanStyle {
        if (classes.isEmpty()) return EmptySpanStyle
        var color = Color.Unspecified
        var background = Color.Unspecified
        var fontWeight: FontWeight? = null
        var fontStyle: FontStyle? = null
        var textDecoration: TextDecoration? = null
        if (classes.any { it in MutedClasses }) color = palette.textSecondary
        if (classes.any { it in MentionClasses } || "issue-link" in classes) {
            color = palette.mention
            fontWeight = FontWeight.SemiBold
        }
        if ("issue-shorthand" in classes) {
            color = palette.textTertiary
            fontWeight = FontWeight.Normal
        }
        if ("octicon" in classes || classes.any { it.startsWith("octicon-") }) {
            palette.referenceIconColors.entries
                .lastOrNull { it.key in classes }
                ?.value
                ?.let { color = it }
        }
        if ("user-mention-viewer" in classes) {
            color = palette.mentionViewerForeground
            background = palette.mentionBackground
        }
        if (classes.any { it in BoldSyntaxClasses }) fontWeight = FontWeight.Bold
        if ("pl-mi" in classes) fontStyle = FontStyle.Italic
        if ("pl-corl" in classes) textDecoration = TextDecoration.Underline
        when {
            "pl-md" in classes -> {
                color = palette.deletionText
                background = palette.deletionBackground
            }
            "pl-mi1" in classes -> {
                color = palette.additionText
                background = palette.additionBackground
            }
            "pl-mc" in classes -> {
                color = palette.changedText
                background = palette.changedBackground
            }
        }
        matchingColor(compiledSyntaxColors, classes, ancestorClasses)?.let { color = it }
        matchingColor(compiledSyntaxBackgrounds, classes, ancestorClasses)?.let { background = it }
        if ("x" in classes) {
            for (i in ancestorClasses.lastIndex downTo 0) {
                val ancestor = ancestorClasses[i]
                if ("blob-code-addition" in ancestor) {
                    color = palette.additionEmphasisText
                    background = palette.additionEmphasisBackground
                    break
                } else if ("blob-code-deletion" in ancestor) {
                    color = palette.deletionEmphasisText
                    background = palette.deletionEmphasisBackground
                    break
                }
            }
        }
        if ("pl-cce" in classes && ancestorClasses.any { "pl-sr" in it }) {
            fontWeight = FontWeight.Bold
        }
        if (
            color == Color.Unspecified &&
                background == Color.Unspecified &&
                fontWeight == null &&
                fontStyle == null &&
                textDecoration == null
        ) {
            return EmptySpanStyle
        }
        return SpanStyle(
            color = color,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
            background = background,
            textDecoration = textDecoration,
        )
    }

    private fun matchingColor(
        index: Map<String, List<CompiledSelectorRule>>,
        classes: Set<String>,
        ancestors: List<Set<String>>,
    ): Color? {
        if (index.isEmpty()) return null
        var matched: Color? = null
        var bestSpecificity = -1
        var bestOrder = -1
        for (cls in classes) {
            val rules = index[cls] ?: continue
            for (rule in rules) {
                if (rule.specificity < bestSpecificity) continue
                if (rule.specificity == bestSpecificity && rule.order < bestOrder) continue
                if (!rule.matches(classes, ancestors)) continue
                matched = rule.color
                bestSpecificity = rule.specificity
                bestOrder = rule.order
            }
        }
        return matched
    }
}

private class CompiledSelectorRule(
    val leafClasses: List<String>,
    val ancestorParts: List<List<String>>,
    val color: Color,
    val specificity: Int,
    val order: Int,
) {
    fun matches(classes: Set<String>, ancestors: List<Set<String>>): Boolean {
        if (leafClasses.size > 1 && !classes.containsAll(leafClasses)) return false
        var before = ancestors.size
        for (i in ancestorParts.lastIndex downTo 0) {
            val required = ancestorParts[i]
            var found = -1
            for (j in before - 1 downTo 0) {
                if (ancestors[j].containsAll(required)) {
                    found = j
                    break
                }
            }
            if (found < 0) return false
            before = found
        }
        return true
    }
}

private fun compileSelectorRules(
    rules: Map<String, Color>,
): Map<String, List<CompiledSelectorRule>> {
    if (rules.isEmpty()) return emptyMap()
    val grouped = HashMap<String, MutableList<CompiledSelectorRule>>(rules.size)
    var order = 0
    for ((selector, color) in rules) {
        val parts =
            selector.trim().split(Whitespace).mapNotNull { part ->
                part.removePrefix(".").split('.').filter(String::isNotEmpty).takeIf {
                    it.isNotEmpty()
                }
            }
        if (parts.isEmpty()) continue
        val leaf = parts.last()
        val rule =
            CompiledSelectorRule(
                leafClasses = leaf,
                ancestorParts = if (parts.size > 1) parts.dropLast(1) else emptyList(),
                color = color,
                specificity = parts.size,
                order = order++,
            )
        grouped.getOrPut(leaf.first()) { ArrayList(2) }.add(rule)
    }
    return grouped
}

private val DefaultHtmlPlatformTextStyle = PlatformTextStyle(includeFontPadding = false)
private val DefaultHtmlLineHeightStyle =
    LineHeightStyle(alignment = LineHeightStyle.Alignment.Center, trim = LineHeightStyle.Trim.None)
private val EmptySpanStyle = SpanStyle()
private val MutedClasses = setOf("color-text-secondary", "color-fg-muted", "text-gray")
private val MentionClasses = setOf("team-mention", "user-mention")
private val BoldSyntaxClasses = setOf("pl-mh", "pl-ms", "pl-mb", "pl-mdr")
private val Whitespace = Regex("\\s+")
