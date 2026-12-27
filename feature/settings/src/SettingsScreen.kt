package moe.yumeyuka.yumehub.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.preference.GlasmioSwitchPreference
import io.github.neoruaa.glasmio.ui.GlasmioColorPicker
import io.github.neoruaa.glasmio.ui.GlasmioColorPickerLabels
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.ui.GlasmioPopUpButton
import io.github.yumeyucca.lucide.*
import moe.yumeyuka.yumehub.data.storage.mmkv.DefaultAccentColorArgb
import moe.yumeyuka.yumehub.data.storage.mmkv.ThemeMode
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import moe.yumeyuka.yumehub.locale.SettingsStrings
import moe.yumeyuka.yumehub.ui.component.AppIcon
import moe.yumeyuka.yumehub.ui.component.ListSection
import moe.yumeyuka.yumehub.ui.theme.readableForeground

internal fun LazyListScope.SettingsContent(
    viewModel: SettingsPageViewModel,
    onShowAccentPicker: () -> Unit,
    onOpenLiquidGlass: () -> Unit,
) {
    item(key = "settings-appearance") {
        AppearanceSection(viewModel, onShowAccentPicker, onOpenLiquidGlass)
    }
    item(key = "settings-layout") { LayoutSection(viewModel) }
    item(key = "settings-downloads") { DownloadDirectorySection(viewModel) }
    item(key = "settings-link-handling") { LinkHandlingSection() }
}

@Composable
private fun AppearanceSection(
    viewModel: SettingsPageViewModel,
    onShowAccentPicker: () -> Unit,
    onOpenLiquidGlass: () -> Unit,
) {
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val reduceTransparency by viewModel.reduceTransparency.collectAsStateWithLifecycle()
    val liquidGlassEnabled by viewModel.liquidGlassEnabled.collectAsStateWithLifecycle()
    val glassHdrEnabled by viewModel.glassHdrEnabled.collectAsStateWithLifecycle()
    val accent = GlasmioTheme.colors.accent
    val strings = LocalAppStrings.current.Settings
    ListSection(strings.Appearance) {
        AppLanguageRow()
        GlasmioListRow(
            title = strings.Theme,
            leading = { AppIcon(themeMode.icon(), contentDescription = null) },
            trailing = {
                SettingsPopUpButton(
                    selected = themeMode,
                    items = ThemeMode.entries,
                    onSelected = viewModel::setThemeMode,
                    label = { it.label(strings) },
                )
            },
        )
        AccentRow(viewModel, onShowAccentPicker)
        GlasmioListRow(
            title = strings.LiquidGlass,
            leading = { AppIcon(Lucide.Droplets) },
            detail = strings.glassDiffusionLabel(GlasmioTheme.appearance.resolvedGlassDiffusion),
            onClick = onOpenLiquidGlass,
        )
        ToggleRow(
            title = strings.ReduceTransparency,
            icon = Lucide.Contrast,
            subtitle = strings.ReduceTransparencyHint,
            checked = reduceTransparency,
            onCheckedChange = viewModel::setReduceTransparency,
            tint = accent,
        )
        ToggleRow(
            title = strings.Hdr,
            subtitle = if (!liquidGlassEnabled) strings.HdrRequiresRefraction else strings.HdrHint,
            checked = glassHdrEnabled,
            onCheckedChange = viewModel::setGlassHdrEnabled,
            enabled = liquidGlassEnabled && !reduceTransparency,
            tint = accent,
            icon = Lucide.Sun,
        )
    }
}

private fun ThemeMode.label(strings: SettingsStrings): String =
    when (this) {
        ThemeMode.System -> strings.System
        ThemeMode.Light -> strings.Light
        ThemeMode.Dark -> strings.Dark
    }

private fun ThemeMode.icon(): ImageVector =
    when (this) {
        ThemeMode.System -> Lucide.Contrast
        ThemeMode.Light -> Lucide.Sun
        ThemeMode.Dark -> Lucide.Moon
    }

@Composable
private fun AccentRow(viewModel: SettingsPageViewModel, onShowPicker: () -> Unit) {
    val accentArgb by viewModel.accentColor.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current.Settings

    GlasmioListRow(
        title = strings.Accent,
        leading = { AppIcon(Lucide.Palette, contentDescription = null) },
        trailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(22.dp)
                        .background(GlasmioTheme.colors.accent, CircleShape)
                        .border(1.dp, GlasmioTheme.colors.separator, CircleShape)
                        .semantics { contentDescription = strings.CurrentAccent },
                )
                SettingsPopUpButton(
                    selected = accentArgb != DefaultAccentColorArgb,
                    items = listOf(false, true),
                    label = { if (it) strings.Custom else strings.Default },
                    onSelected = { custom ->
                        if (custom) onShowPicker()
                        else viewModel.setAccentColor(DefaultAccentColorArgb)
                    },
                )
            }
        },
        onClick = onShowPicker,
    )
}

@Composable
internal fun <T> SettingsPopUpButton(
    selected: T,
    items: List<T>,
    onSelected: (T) -> Unit,
    label: @Composable (T) -> String,
    enabled: Boolean = true,
) {
    val colors = GlasmioTheme.colors
    val accent = readableForeground(colors.accent, colors.elevatedBackground, colors.content)
    CompositionLocalProvider(LocalGlassColors provides colors.copy(accent = accent)) {
        GlasmioPopUpButton(
            selected = selected,
            items = items,
            onSelected = onSelected,
            label = label,
            enabled = enabled,
        )
    }
}

/** 始终在列表之外挂载，关闭时保留取色器退场动画。 */
@Composable
internal fun SettingsDialogs(
    viewModel: SettingsPageViewModel,
    showAccentPicker: Boolean,
    onDismiss: () -> Unit,
) {
    val accentArgb by viewModel.accentColor.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current.Settings
    GlasmioColorPicker(
        visible = showAccentPicker,
        selectedColor = Color(accentArgb),
        onColorSelected = { viewModel.setAccentColor(it.toArgb()) },
        onDismiss = onDismiss,
        title = strings.Accent,
        labels =
            GlasmioColorPickerLabels(
                grid = strings.Grid,
                spectrum = strings.Spectrum,
                sliders = strings.Sliders,
                opacity = strings.Opacity,
            ),
    )
}

@Composable
private fun LayoutSection(viewModel: SettingsPageViewModel) {
    val strings = LocalAppStrings.current.Settings
    val keepBottomBarExpanded by viewModel.keepBottomBarExpanded.collectAsStateWithLifecycle()
    val accent = GlasmioTheme.colors.accent

    ListSection(strings.Layout) {
        ToggleRow(
            title = strings.PinBottomBar,
            subtitle = strings.PinBottomBarHint,
            checked = keepBottomBarExpanded,
            onCheckedChange = viewModel::setKeepBottomBarExpanded,
            tint = accent,
            icon = Lucide.PanelBottom,
        )
    }
}

@Composable
internal fun ToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tint: Color,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    GlasmioSwitchPreference(
        title = { Text(title) },
        description = subtitle,
        icon = icon?.let { { AppIcon(it) } },
        checked = checked,
        onCheckedChange = onCheckedChange,
        isEnabled = enabled,
        rowClickable = true,
        switchContentDescription = title,
        switchOnTintColor = tint,
    )
}
