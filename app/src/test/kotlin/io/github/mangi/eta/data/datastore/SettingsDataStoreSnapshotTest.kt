package io.github.mangi.eta.data.datastore

import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.data.model.Settings
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** ETA2-007 / ETA2-008：设置快照复用，以及写入后快照立刻失效。 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(application = EtaApp::class, sdk = [36])
class SettingsDataStoreSnapshotTest {
    @Test
    fun repeatedReadsReuseSnapshotUntilAWriteHappens() = runBlocking {
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        val before = SettingsDataStore.settings()
        val snapshot = cachedSnapshot()
        // 同步读取只拿内存快照，连续两次是同一个实例，说明没有再读盘。
        assertSame(snapshot, SettingsDataStore.cachedSettings())

        try {
            SettingsDataStore.setChatKeepScreenOn(!before.chatKeepScreenOn)
            // 写入后旧快照作废，下一次读取必须立刻反映新值。
            val updated = SettingsDataStore.settings()
            assertNotSame(snapshot, updated)
            assertEquals(!before.chatKeepScreenOn, updated.chatKeepScreenOn)
            assertSame(updated, SettingsDataStore.cachedSettings())
            assertEquals(updated.chatKeepScreenOn, SettingsDataStore.chatKeepScreenOnFlow().first())
        } finally {
            SettingsDataStore.setChatKeepScreenOn(before.chatKeepScreenOn)
        }
    }

    @Test
    fun settingsDerivedFlowsStayLiveAfterSnapshotCaching() = runBlocking {
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        val before = SettingsDataStore.settings()
        try {
            SettingsDataStore.setLastTranslationLanguage("ja")
            assertEquals("ja", SettingsDataStore.settings().lastTranslationLanguage)
            assertEquals("ja", SettingsDataStore.cachedSettings()?.lastTranslationLanguage)
            SettingsDataStore.setLastTranslationLanguage(null)
            assertNull(SettingsDataStore.settings().lastTranslationLanguage)
        } finally {
            SettingsDataStore.setLastTranslationLanguage(before.lastTranslationLanguage)
        }
    }

    /** Application 启动时的后台任务可能并发写设置并让快照失效，读到稳定缓存为止。 */
    private suspend fun cachedSnapshot(): Settings {
        repeat(50) {
            SettingsDataStore.settings()
            SettingsDataStore.cachedSettings()?.let { return it }
        }
        throw AssertionError("settings snapshot was never cached")
    }
}
