package moe.yumeyuka.yumehub.feature.settings

import androidx.lifecycle.ViewModel
import io.github.neoruaa.glasmio.core.normalizeGlassDiffusion
import kotlinx.coroutines.flow.StateFlow
import moe.yumeyuka.yumehub.data.download.DownloadStore
import moe.yumeyuka.yumehub.data.storage.mmkv.SettingsStore
import moe.yumeyuka.yumehub.data.storage.mmkv.ThemeMode

internal class SettingsPageViewModel(
    private val settingsStore: SettingsStore,
    private val downloadStore: DownloadStore,
) : ViewModel() {
    val downloadDirectory = downloadStore.directory

    fun setDownloadDirectory(value: String?) = downloadStore.setDirectory(value)

    val themeMode: StateFlow<ThemeMode> = settingsStore.themeMode.state
    val accentColor: StateFlow<Int> = settingsStore.accentColor.state
    val liquidGlassEnabled: StateFlow<Boolean> = settingsStore.liquidGlassEnabled.state
    val reduceTransparency: StateFlow<Boolean> = settingsStore.reduceTransparency.state
    val keepBottomBarExpanded: StateFlow<Boolean> = settingsStore.keepBottomBarExpanded.state
    val glassHdrEnabled: StateFlow<Boolean> = settingsStore.glassHdrEnabled.state

    fun setThemeMode(value: ThemeMode) {
        settingsStore.themeMode.set(value)
    }

    fun setAccentColor(value: Int) {
        settingsStore.accentColor.set(value)
    }

    fun setLiquidGlassEnabled(value: Boolean) {
        settingsStore.liquidGlassEnabled.set(value)
    }

    fun setGlassDiffusion(value: Float) {
        settingsStore.glassDiffusion.set(normalizeGlassDiffusion(value))
    }

    fun setReduceTransparency(value: Boolean) {
        settingsStore.reduceTransparency.set(value)
    }

    fun setKeepBottomBarExpanded(value: Boolean) {
        settingsStore.keepBottomBarExpanded.set(value)
    }

    fun setGlassHdrEnabled(value: Boolean) {
        settingsStore.glassHdrEnabled.set(value)
    }
}
