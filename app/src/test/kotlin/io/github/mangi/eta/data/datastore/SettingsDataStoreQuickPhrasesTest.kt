package io.github.mangi.eta.data.datastore

import io.github.mangi.eta.EtaApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(application = EtaApp::class, sdk = [36])
class SettingsDataStoreQuickPhrasesTest {
    @Test
    fun quickPhrasesDefaultToEmptyAndPersistAcrossWrites() = runBlocking {
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        val before = SettingsDataStore.settings()
        assertTrue(before.quickPhrases.isEmpty())

        try {
            SettingsDataStore.setQuickPhrases(listOf("帮我总结一下", "继续", "translate this"))
            assertEquals(listOf("帮我总结一下", "继续", "translate this"), SettingsDataStore.settings().quickPhrases)
            assertEquals(
                listOf("帮我总结一下", "继续", "translate this"),
                SettingsDataStore.quickPhrasesFlow().first(),
            )

            SettingsDataStore.updateSettings { it.copy(quickPhrases = emptyList()) }
            assertTrue(SettingsDataStore.settings().quickPhrases.isEmpty())
        } finally {
            SettingsDataStore.updateSettings { it.copy(quickPhrases = before.quickPhrases) }
        }
    }

    @Test
    fun blankPhraseEntriesAreFilteredAndTrimmedOnRead() = runBlocking {
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        val before = SettingsDataStore.settings()

        try {
            SettingsDataStore.setQuickPhrases(listOf("  keep me  ", "", "   ", "another"))
            val stored = SettingsDataStore.settings().quickPhrases
            assertEquals(listOf("keep me", "another"), stored)
        } finally {
            SettingsDataStore.updateSettings { it.copy(quickPhrases = before.quickPhrases) }
        }
    }

    @Test
    fun settingsCopyCarriesQuickPhrasesThroughTheSharedUpdatePath() = runBlocking {
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        val before = SettingsDataStore.settings()

        try {
            SettingsDataStore.updateSettings { it.copy(quickPhrases = listOf("one", "two")) }
            assertEquals(listOf("one", "two"), SettingsDataStore.settings().quickPhrases)
        } finally {
            SettingsDataStore.updateSettings { it.copy(quickPhrases = before.quickPhrases) }
        }
    }
}
