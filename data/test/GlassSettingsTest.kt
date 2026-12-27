package moe.yumeyuka.yumehub.data.storage.mmkv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassSettingsTest {
    @Test
    fun defaultsUseLiquidGlassAndTheStandardAccent() {
        val settings = SettingsStore.forTesting(MemoryStorage())
        org.junit.Assert.assertEquals(0xFFFF3B30.toInt(), settings.accentColor.state.value)
        assertFalse(settings.reduceTransparency.state.value)
        assertTrue(settings.liquidGlassEnabled.state.value)
    }

    @Test
    fun savedAppearanceChoicesOverrideTheDefaults() {
        val storage = MemoryStorage()
        storage.encode("reduceTransparency", true)
        storage.encode("liquidGlassEnabled", false)
        val settings = SettingsStore.forTesting(storage)
        assertTrue(settings.reduceTransparency.state.value)
        assertFalse(settings.liquidGlassEnabled.state.value)
    }
}
