package io.github.mangi.eta.data.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceSettingsTest {
    @Test
    fun defaultsPreserveExistingAppearanceBehavior() {
        val settings = AppearanceSettings()

        assertEquals(AppearanceThemeMode.SYSTEM, settings.themeMode)
        assertFalse(settings.monetEnabled)
        assertTrue(settings.blurEnabled)
        assertTrue(settings.swipeDismissEnabled)
        assertTrue(settings.predictiveBackEnabled)
        assertFalse(settings.showMessageTime)
        assertEquals(DEFAULT_INTERFACE_SCALE, settings.interfaceScale)
    }

    @Test
    fun legacyAppearanceAndBackupJsonDefaultToHiddenTimestamps() {
        val appearance = Json.decodeFromString<AppearanceSettings>("{}")
        val settings = Json.decodeFromString<Settings>("{\"appearance\":{\"interfaceScale\":0.9}}")

        assertFalse(appearance.showMessageTime)
        assertFalse(settings.appearance.showMessageTime)
        assertEquals(0.9f, settings.appearance.interfaceScale)
    }

    @Test
    fun enabledMessageTimeSurvivesNormalizationAndBackupJson() {
        val appearance = AppearanceSettings(showMessageTime = true, interfaceScale = 5f).normalized()
        val restored = Json.decodeFromString<Settings>(Json.encodeToString(Settings(appearance = appearance)))

        assertTrue(restored.appearance.showMessageTime)
        assertEquals(MAX_INTERFACE_SCALE, restored.appearance.interfaceScale)
    }

    @Test
    fun invalidPersistedEnumsFallBackToStableDefaults() {
        assertEquals(AppearanceThemeMode.SYSTEM, AppearanceThemeMode.fromPersistedValue("unknown"))
        assertEquals(AppearancePaletteStyle.TONAL_SPOT, AppearancePaletteStyle.fromPersistedValue(null))
        assertEquals(AppearanceAccentColor.SYSTEM, AppearanceAccentColor.fromPersistedValue(""))
        assertEquals(
            AppearanceTopBarBlurStyle.GAUSSIAN,
            AppearanceTopBarBlurStyle.fromPersistedValue("future_style"),
        )
    }

    @Test
    fun interfaceScaleIsFiniteAndClamped() {
        assertEquals(MIN_INTERFACE_SCALE, normalizeInterfaceScale(0.2f))
        assertEquals(MAX_INTERFACE_SCALE, normalizeInterfaceScale(2f))
        assertEquals(DEFAULT_INTERFACE_SCALE, normalizeInterfaceScale(Float.NaN))
        assertEquals(DEFAULT_INTERFACE_SCALE, normalizeInterfaceScale(Float.POSITIVE_INFINITY))
        assertEquals(0.95f, normalizeInterfaceScale(0.95f))
    }
}
