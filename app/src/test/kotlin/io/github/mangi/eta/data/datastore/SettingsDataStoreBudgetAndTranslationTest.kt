package io.github.mangi.eta.data.datastore

import io.github.mangi.eta.EtaApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(application = EtaApp::class, sdk = [36])
class SettingsDataStoreBudgetAndTranslationTest {
    @Test
    fun budgetDefaultsOffAndPersistAcrossWrites() = runBlocking {
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        val before = SettingsDataStore.settings()
        assertFalse(before.usageBudgetEnabled)
        assertEquals(0, before.usageBudgetDailyTokens)

        try {
            SettingsDataStore.setUsageBudget(enabled = true, dailyTokens = 200_000)
            val stored = SettingsDataStore.settings()
            assertTrue(stored.usageBudgetEnabled)
            assertEquals(200_000, stored.usageBudgetDailyTokens)
            assertEquals(true, SettingsDataStore.usageBudgetEnabledFlow().first())
            assertEquals(200_000, SettingsDataStore.usageBudgetDailyTokensFlow().first())

            SettingsDataStore.setUsageBudget(enabled = false, dailyTokens = 0)
            assertFalse(SettingsDataStore.settings().usageBudgetEnabled)
        } finally {
            SettingsDataStore.updateSettings {
                it.copy(
                    usageBudgetEnabled = before.usageBudgetEnabled,
                    usageBudgetDailyTokens = before.usageBudgetDailyTokens,
                )
            }
        }
    }

    @Test
    fun negativeDailyTokensAreClampedToZeroOnWrite() = runBlocking {
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        val before = SettingsDataStore.settings()

        try {
            SettingsDataStore.setUsageBudget(enabled = true, dailyTokens = -50)
            assertEquals(0, SettingsDataStore.settings().usageBudgetDailyTokens)
        } finally {
            SettingsDataStore.updateSettings {
                it.copy(
                    usageBudgetEnabled = before.usageBudgetEnabled,
                    usageBudgetDailyTokens = before.usageBudgetDailyTokens,
                )
            }
        }
    }

    @Test
    fun lastTranslationLanguagePersistsAndBlankClearsIt() = runBlocking {
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        val before = SettingsDataStore.settings()
        assertNull(before.lastTranslationLanguage)
        assertTrue(before.chatKeepScreenOn)

        try {
            SettingsDataStore.setLastTranslationLanguage("ja")
            assertEquals("ja", SettingsDataStore.settings().lastTranslationLanguage)
            assertEquals("ja", SettingsDataStore.lastTranslationLanguageFlow().first())

            SettingsDataStore.setLastTranslationLanguage("   ")
            assertNull(SettingsDataStore.settings().lastTranslationLanguage)

            SettingsDataStore.setChatKeepScreenOn(false)
            assertFalse(SettingsDataStore.settings().chatKeepScreenOn)
            assertFalse(SettingsDataStore.chatKeepScreenOnFlow().first())

            SettingsDataStore.setChatKeepScreenOn(true)
            assertTrue(SettingsDataStore.settings().chatKeepScreenOn)
            assertTrue(SettingsDataStore.chatKeepScreenOnFlow().first())
        } finally {
            SettingsDataStore.updateSettings {
                it.copy(
                    lastTranslationLanguage = before.lastTranslationLanguage,
                    chatKeepScreenOn = before.chatKeepScreenOn,
                )
            }
        }
    }

    @Test
    fun archivedConversationIdsPersistAndClear() = runBlocking {
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        val before = SettingsDataStore.settings()

        try {
            assertTrue(SettingsDataStore.archivedConversationIdsFlow().first().isEmpty())
            SettingsDataStore.setArchivedConversationIds(listOf("c1", "c2"))
            assertEquals(setOf("c1", "c2"), SettingsDataStore.archivedConversationIdsFlow().first().toSet())
            SettingsDataStore.setArchivedConversationIds(emptyList())
            assertTrue(SettingsDataStore.archivedConversationIdsFlow().first().isEmpty())
        } finally {
            SettingsDataStore.setArchivedConversationIds(emptyList())
        }
    }
}
