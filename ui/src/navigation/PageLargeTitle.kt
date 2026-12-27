package moe.yumeyuka.yumehub.ui.navigation

import android.graphics.Shader
import android.icu.text.BreakIterator
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.createAnimatedBlurComposeRenderEffect
import moe.yumeyuka.yumehub.ui.component.placeholders.TextLinePlaceholder
import moe.yumeyuka.yumehub.ui.component.skeleton.SkeletonSwap

@Composable
internal fun PageLargeTitle(
    largeTitle: String,
    largeTitleSuffix: String?,
    options: LargeTitleOptions,
    collapseProgress: () -> Float,
    horizontalPadding: Dp,
) {
    val collapsed by remember(collapseProgress) { derivedStateOf { collapseProgress() >= 1f } }
    val onClick = options.onClick
    val largeTitleStyle = options.style
    val largeTitleMaxLines = options.maxLines
    val titleColor = GlasmioTheme.colors.content
    val blur = GlasmioTheme.appearance.usesBackdrop
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .graphicsLayer {
                    val progress = collapseProgress().coerceIn(0f, 1f)
                    alpha = 1f - progress
                    scaleX = 1f - 0.04f * progress
                    scaleY = scaleX
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    val radius = if (blur && progress < 1f) 6.dp.toPx() * progress else 0f
                    clip = radius >= 0.5f
                    renderEffect =
                        if (clip)
                            createAnimatedBlurComposeRenderEffect(
                                radius,
                                Shader.TileMode.CLAMP,
                                size,
                            )
                        else null
                }
                .offset(y = (-10).dp)
                .padding(horizontal = horizontalPadding, vertical = 6.dp)
                .then(
                    if (onClick == null || collapsed) Modifier
                    else
                        Modifier.clickable(
                            interactionSource = null,
                            indication = null,
                            onClick = onClick,
                        ),
                ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            options.leading?.invoke()
            Column(
                // 始终占满扣除前后槽位后的宽度：长标题只省略，不挤压行尾控件。
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                options.eyebrow?.invoke()
                val baseTitleStyle =
                    largeTitleStyle
                        ?: GlasmioTheme.textStyles.largeTitle.copy(fontWeight = FontWeight.Bold)
                SkeletonSwap(
                    loading = options.loading,
                    modifier = Modifier.fillMaxWidth(),
                    entrance = false,
                    placeholder = {
                        // 未知标题先保留两行，不让路由名代替真实标题闪一下。
                        Column(Modifier.fillMaxWidth()) {
                            TextLinePlaceholder(baseTitleStyle, fraction = 0.88f)
                            TextLinePlaceholder(baseTitleStyle, fraction = 0.52f)
                        }
                    },
                ) {
                    if (largeTitleStyle != null && largeTitleMaxLines > 1) {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val measurer = rememberTextMeasurer()
                            val density = LocalDensity.current
                            val width = with(density) { maxWidth.roundToPx() }
                            val singleLineIncrease = if (largeTitleSuffix != null) 4 else 2
                            val titleStyle =
                                remember(
                                    largeTitle,
                                    baseTitleStyle,
                                    singleLineIncrease,
                                    width,
                                    measurer,
                                ) {
                                    val measurement =
                                        measurer.measure(
                                            text = largeTitle,
                                            style = baseTitleStyle,
                                            constraints = Constraints(maxWidth = width),
                                        )
                                    if (
                                        measurement.lineCount == 1 && !measurement.hasVisualOverflow
                                    ) {
                                        baseTitleStyle.copy(
                                            fontSize =
                                                (baseTitleStyle.fontSize.value + singleLineIncrease)
                                                    .sp,
                                            lineHeight =
                                                (baseTitleStyle.lineHeight.value +
                                                        singleLineIncrease)
                                                    .sp,
                                        )
                                    } else {
                                        baseTitleStyle
                                    }
                                }
                            val suffixColor = GlasmioTheme.colors.secondaryContent
                            val displayTitle =
                                remember(
                                    largeTitle,
                                    largeTitleSuffix,
                                    suffixColor,
                                    titleStyle,
                                    largeTitleMaxLines,
                                    width,
                                    measurer,
                                ) {
                                    largeTitleSuffix?.let { suffix ->
                                        ellipsizeTitleWithSuffix(
                                            title = largeTitle,
                                            suffix = suffix,
                                            suffixStyle =
                                                SpanStyle(
                                                    color = suffixColor,
                                                    fontWeight = FontWeight.Normal,
                                                ),
                                            style = titleStyle,
                                            maxLines = largeTitleMaxLines,
                                            width = width,
                                            measurer = measurer,
                                        )
                                    } ?: AnnotatedString(largeTitle)
                                }
                            Text(
                                text = displayTitle,
                                color = titleColor,
                                style = titleStyle,
                                maxLines = largeTitleMaxLines,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else if (largeTitleStyle != null && largeTitleMaxLines == 1) {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val measurer = rememberTextMeasurer()
                            val density = LocalDensity.current
                            val width = with(density) { maxWidth.roundToPx() }
                            val titleStyle =
                                remember(largeTitle, baseTitleStyle, width, measurer) {
                                    var chosen = baseTitleStyle
                                    for (reduction in SingleLineTitleReductions) {
                                        val candidate =
                                            if (reduction == 0) baseTitleStyle
                                            else
                                                baseTitleStyle.copy(
                                                    fontSize =
                                                        (baseTitleStyle.fontSize.value - reduction)
                                                            .sp,
                                                    lineHeight =
                                                        (baseTitleStyle.lineHeight.value -
                                                                reduction)
                                                            .sp,
                                                )
                                        chosen = candidate
                                        val measurement =
                                            measurer.measure(
                                                text = largeTitle,
                                                style = candidate,
                                                maxLines = 1,
                                                softWrap = false,
                                                constraints = Constraints(maxWidth = width),
                                            )
                                        if (!measurement.hasVisualOverflow) break
                                    }
                                    chosen
                                }
                            Text(
                                text = largeTitle,
                                color = titleColor,
                                style = titleStyle,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Text(
                            text = largeTitle,
                            color = titleColor,
                            style = baseTitleStyle,
                            maxLines = largeTitleMaxLines,
                            softWrap = largeTitleMaxLines > 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                options.subtitle?.let {
                    Text(
                        text = it,
                        color = GlasmioTheme.colors.secondaryContent,
                        style = GlasmioTheme.textStyles.subheadline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            options.trailing?.invoke()
        }
        options.footer?.invoke()
    }
}

/** 按真实排版缩短标题，后缀始终参与测量；字符边界避免截断组合字符。 */
private fun ellipsizeTitleWithSuffix(
    title: String,
    suffix: String,
    suffixStyle: SpanStyle,
    style: TextStyle,
    maxLines: Int,
    width: Int,
    measurer: TextMeasurer,
): AnnotatedString {
    fun candidate(end: Int, ellipsized: Boolean) = buildAnnotatedString {
        append(title.substring(0, end).trimEnd())
        if (ellipsized) append('\u2026')
        withStyle(suffixStyle) {
            append('\u00a0')
            append(suffix)
        }
    }
    fun fits(text: AnnotatedString): Boolean =
        !measurer
            .measure(
                text = text,
                style = style,
                maxLines = maxLines,
                constraints = Constraints(maxWidth = width),
            )
            .hasVisualOverflow

    val fullTitle = candidate(title.length, false)
    if (fits(fullTitle)) return fullTitle
    val boundaries = buildList {
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(title)
        var boundary = iterator.first()
        while (boundary != BreakIterator.DONE) {
            add(boundary)
            boundary = iterator.next()
        }
    }
    var low = 0
    var high = boundaries.lastIndex
    var best = candidate(0, true)
    while (low <= high) {
        val middle = (low + high) / 2
        val text = candidate(boundaries[middle], true)
        if (fits(text)) {
            best = text
            low = middle + 1
        } else {
            high = middle - 1
        }
    }
    return best
}

private val SingleLineTitleReductions = intArrayOf(0, 2, 4)
