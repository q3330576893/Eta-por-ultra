package io.github.mangi.eta.agent.display

import android.app.Application
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.model.Settings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class VirtualScreenFallbackSettingsTest {
    @Test
    fun restartAndIdleSettingsPersistWithConservativeDefaults() = runBlocking {
        assertFalse(Settings().virtualScreenAutoRestartApps)
        assertEquals(5, Settings().virtualScreenIdleTimeoutMinutes)
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        val original = SettingsDataStore.settings()
        try {
            for (minutes in listOf(10, 20, 60, 0)) {
                SettingsDataStore.updateSettings { it.copy(virtualScreenAutoRestartApps = true, virtualScreenIdleTimeoutMinutes = minutes) }
                assertTrue(SettingsDataStore.settings().virtualScreenAutoRestartApps)
                assertEquals(minutes, SettingsDataStore.settings().virtualScreenIdleTimeoutMinutes)
            }
            SettingsDataStore.updateSettings { it.copy(virtualScreenIdleTimeoutMinutes = -1) }
            assertEquals(5, SettingsDataStore.settings().virtualScreenIdleTimeoutMinutes)
        } finally { SettingsDataStore.updateSettings { original } }
    }

    @Test
    fun fallbackIsOffByDefaultAndPersistsWithoutChangingOtherPreferences() = runBlocking {
        assertFalse(Settings().virtualScreenFallbackEnabled)
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        val original = SettingsDataStore.settings()
        try {
            SettingsDataStore.updateSettings { it.copy(virtualScreenFallbackEnabled = true) }
            val updated = SettingsDataStore.settings()
            assertTrue(updated.virtualScreenFallbackEnabled)
            assertEquals(
                original,
                updated.copy(virtualScreenFallbackEnabled = original.virtualScreenFallbackEnabled)
            )
        } finally {
            SettingsDataStore.updateSettings { original }
        }
    }

    @Test
    fun keepScreenOnPersistsAcrossRestartAndKeepsOtherSettings() = runBlocking {
        assertTrue(Settings().virtualScreenKeepScreenOn)
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        val original = SettingsDataStore.settings()
        try {
            SettingsDataStore.updateSettings { it.copy(virtualScreenKeepScreenOn = false) }
            assertFalse(SettingsDataStore.settings().virtualScreenKeepScreenOn)
            assertEquals(
                original,
                SettingsDataStore.settings().copy(virtualScreenKeepScreenOn = original.virtualScreenKeepScreenOn)
            )
            SettingsDataStore.updateSettings { it.copy(virtualScreenKeepScreenOn = true) }
            assertTrue(SettingsDataStore.settings().virtualScreenKeepScreenOn)
            // 再走一次只改别的字段的更新，确认不会被默认值覆盖回 true/false。
            SettingsDataStore.updateSettings { it.copy(virtualScreenIdleTimeoutMinutes = 30) }
            assertTrue(SettingsDataStore.settings().virtualScreenKeepScreenOn)
        } finally {
            SettingsDataStore.updateSettings { original }
        }
    }
}
