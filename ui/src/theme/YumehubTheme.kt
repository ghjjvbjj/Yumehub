package moe.yumeyuka.yumehub.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.DefaultGlassDiffusion
import io.github.neoruaa.glasmio.core.GlasmioShapes
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.core.LocalGlassContentColor
import io.github.neoruaa.glasmio.core.LocalGroupedListIconColor
import io.github.neoruaa.glasmio.core.glasmioTypography
import io.github.neoruaa.glasmio.icons.GlasmioIconProvider
import io.github.neoruaa.glasmio.scaffold.LocalPageOverscrollFactory
import moe.yumeyuka.yumehub.data.storage.mmkv.DefaultAccentColorArgb
import moe.yumeyuka.yumehub.locale.ProvideAppStrings
import top.yukonga.miuix.kmp.utils.MiuixOverscrollFactory

/** Accent seeds offered in 设置 → 强调色 (iOS palette + GitHub green). */
val AccentPalette: List<Color> =
    listOf(
        Color(DefaultAccentColorArgb),
        Color(0xFF0A84FF),
        Color(0xFF30D158),
        Color(0xFF64D2FF),
        Color(0xFFBF5AF2),
        Color(0xFFFF375F),
        Color(0xFFFF9F0A),
        Color(0xFFFFD60A),
        Color(0xFF8E8E93),
        Color(0xFF3FB950),
    )

private val AppShapes =
    GlasmioShapes(
        extraSmall = ContinuousRoundedRectangle(2.dp),
        small = ContinuousRoundedRectangle(4.dp),
        medium = ContinuousRoundedRectangle(8.dp),
        large = ContinuousRoundedRectangle(16.dp),
        extraLarge = ContinuousRoundedRectangle(32.dp),
    )

@Composable
fun detailTitleStyle(weight: FontWeight): TextStyle =
    GlasmioTheme.typography.headlineLarge.copy(
        fontSize = 22.sp,
        lineHeight = 32.sp,
        fontWeight = weight,
    )

@Composable
fun YumehubTheme(
    isDark: Boolean = isSystemInDarkTheme(),
    accent: Color = Color(DefaultAccentColorArgb),
    liquidGlassEnabled: Boolean = true,
    glassDiffusion: Float = DefaultGlassDiffusion,
    reduceTransparency: Boolean = false,
    content: @Composable () -> Unit,
) {
    ProvideAppStrings {
        val animatedAccent by
            animateColorAsState(
                if (isDark && accent == Color(DefaultAccentColorArgb)) Color(0xFFFF4245)
                else accent,
                tween(durationMillis = 600),
                label = "accent",
            )
        val colorScheme =
            remember(isDark, animatedAccent) { iosColorScheme(isDark, animatedAccent) }
        GlasmioTheme(
            isDark = isDark,
            colorScheme = colorScheme,
            typography = remember { glasmioTypography() },
            shapes = AppShapes,
            letterSpacing = 0.4.sp,
            appearance =
                GlassAppearance(
                    liquidGlassEnabled = liquidGlassEnabled,
                    glassDiffusion = glassDiffusion,
                    reduceTransparency = reduceTransparency,
                ),
        ) {
            CompositionLocalProvider(
                LocalOverscrollFactory provides
                    (LocalPageOverscrollFactory.current ?: MiuixOverscrollFactory),
                LocalContentColor provides colorScheme.onBackground,
                LocalTextStyle provides GlasmioTheme.typography.bodyLarge,
            ) {
                GlasmioIconProvider(
                    defaultTint = {
                        LocalGroupedListIconColor.current
                            ?: LocalGlassContentColor.current
                            ?: LocalGlassColors.current.content
                    },
                    content = content,
                )
            }
        }
    }
}

fun readableForeground(preferred: Color, background: Color, fallback: Color): Color {
    val opaque = preferred.copy(alpha = 1f)
    val backgroundLuminance = background.luminance()
    fun hasTextContrast(color: Color): Boolean {
        val foregroundLuminance = color.luminance()
        val lighter = maxOf(foregroundLuminance, backgroundLuminance)
        val darker = minOf(foregroundLuminance, backgroundLuminance)
        return (lighter + 0.05f) / (darker + 0.05f) >= 4.5f
    }
    if (hasTextContrast(opaque)) return opaque

    // 尽量保留强调色，只混入足以满足正文对比度的前景色。
    var lower = 0f
    var upper = 1f
    repeat(8) {
        val fraction = (lower + upper) / 2
        if (hasTextContrast(lerp(opaque, fallback, fraction))) upper = fraction
        else lower = fraction
    }
    return lerp(opaque, fallback, upper)
}

/**
 * iOS-style neutral surfaces with the accent as the only chromatic color.
 *
 * Glasmio's default [io.github.neoruaa.glasmio.core.glasmioColorScheme] tints every neutral from
 * the accent, which muddies contrast once a non-blue seed is chosen; MeiloX keeps the grays fixed
 * and only lets the accent drive primary/containers, and this mirrors that.
 */
private fun iosColorScheme(
    isDark: Boolean,
    accent: Color,
): ColorScheme {
    val surface = if (isDark) Color.Black else Color.White
    val accentLuminance = accent.compositeOver(surface).luminance()
    val blackContrast = (accentLuminance + 0.05f) / 0.05f
    val whiteContrast = 1.05f / (accentLuminance + 0.05f)
    val onAccent =
        if (
            accent == Color(DefaultAccentColorArgb) ||
                accent == Color(0xFFFF4245) ||
                whiteContrast >= blackContrast
        )
            Color.White
        else Color.Black
    val outline = Color(0xFF8E8E93)
    return if (isDark) {
        val mutedSurface = Color(0xFF1C1C1E)
        val raisedSurface = Color(0xFF2C2C2E)
        darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accent.copy(alpha = 0.26f),
            onPrimaryContainer = accent,
            background = surface,
            onBackground = Color.White,
            surface = surface,
            onSurface = Color.White,
            surfaceVariant = mutedSurface,
            onSurfaceVariant = Color(0xB2EBEBF5),
            surfaceDim = surface,
            surfaceBright = raisedSurface,
            surfaceContainerLowest = surface,
            surfaceContainerLow = mutedSurface,
            surfaceContainer = mutedSurface,
            surfaceContainerHigh = raisedSurface,
            surfaceContainerHighest = Color(0xFF3A3A3C),
            outline = outline,
            outlineVariant = Color(0x2BFFFFFF),
            error = Color(0xFFFF4245),
        )
    } else {
        val mutedSurface = Color(0xFFF2F2F7)
        lightColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accent.copy(alpha = 0.16f),
            onPrimaryContainer = accent,
            background = mutedSurface,
            onBackground = Color.Black,
            surface = surface,
            onSurface = Color.Black,
            surfaceVariant = mutedSurface,
            onSurfaceVariant = Color(0x993C3C43),
            surfaceContainerLowest = surface,
            surfaceContainerLow = mutedSurface,
            surfaceContainer = mutedSurface,
            surfaceContainerHigh = Color(0xFFE8E8ED),
            surfaceContainerHighest = Color(0xFFDDDDE3),
            outline = outline,
            outlineVariant = Color(0xFFE6E6E6),
            error = Color(0xFFFF383C),
        )
    }
}
