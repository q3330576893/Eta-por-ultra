package io.github.mangi.eta.ui.settings

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.components.SettingsComposeTestHost
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.AgentModelOptionUi
import io.github.mangi.eta.ui.model.AgentModelPickerUiState
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.navigation.AppRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w320dp-h1200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ContextualSettingsRepairTest {
    @Test
    fun noSetupSuggestionForEmptyDraftLoadingModelsOrAnActiveTask() {
        val loaded = AgentModelPickerUiState(loaded = true)
        assertNull(contextualChatModelRepair(draft(""), loaded))
        assertNull(contextualChatModelRepair(withImage(draft("Explain this document")), AgentModelPickerUiState()))
        assertNull(contextualChatModelRepair(withImage(draft("Explain this document")).copy(isStreaming = true), loaded))
        assertNull(contextualChatModelRepair(withImage(draft("Explain this document")).copy(isCompacting = true), loaded))
        // Plain text is owned by the input bar; stale business snapshots do not create a suggestion.
        assertNull(contextualChatModelRepair(draft("Explain this document"), loaded))
    }

    @Test
    fun localDailyTaskNeedsNoModelButAnAttachmentMakesModelSetupRelevant() {
        val loaded = AgentModelPickerUiState(loaded = true)
        val local = draft("现在几点")
        assertNull(contextualChatModelRepair(local, loaded))
        val attached = local.copy(pendingImages = listOf(PendingImageUi("image", "content://fixture/image", "", "image/png")))
        assertNotNull(contextualChatModelRepair(attached, loaded))
        assertEquals("现在几点", attached.input)
        assertEquals("image", attached.pendingImages.single().id)
    }

    @Test
    fun missingConnectionOpensProviderConfigurationWithoutChangingDraftOrSelectedModel() {
        val chat = withImage(draft("Summarize the attached draft"))
        val selected = AgentModelOptionUi("local-id", "provider-a", "Lab", "custom", "remote-model", "Model", 32000)
        val picker = AgentModelPickerUiState(selectedModel = selected, loaded = true)
        val request = requireNotNull(contextualChatModelRepair(chat, picker))
        assertEquals(SettingsDestination(AppRoute.ModelProviderDetail("provider-a")), settingsRepairDestination(request))
        assertEquals(selected, picker.selectedModel)
        assertEquals("Summarize the attached draft", chat.input)
    }

    @Test
    fun actualNativeSuggestionNavigatesOnlyOnRequestAndCanBeDismissedAtLargeFont() {
        val request = SettingsRepairRequest(SettingsRepairIssue.CHAT_MODEL)
        val actions = mutableListOf<SettingsDestination>()
        SettingsComposeTestHost(fontScale = 2f) {
            ContextualChatModelRepair("conversation", request) { actions += it }
        }.use { host ->
            assertTrue(actions.isEmpty())
            val buttons = host.nodes(merged = true).filter { it.config.contains(SemanticsActions.OnClick) }
            assertEquals(2, buttons.size)
            host.performSemanticsClick(buttons.first())
            assertEquals(listOf(SettingsDestination(AppRoute.ModelProviders)), actions)
            host.performSemanticsClick(host.nodes(merged = true).last { it.config.contains(SemanticsActions.OnClick) })
            assertTrue(host.nodes().none {
                it.config.getOrNull(SemanticsProperties.TestTag) == "settings_contextual_chat_model"
            })
            assertEquals(1, actions.size)
        }
    }

    @Test
    fun actualFailureRepairOnlyNavigatesOnClickAndCanBeDismissedAtLargeFont() {
        val repair = ContextualTaskRepairUi(
            messageId = "run-tool-call", toolName = "screen",
            targets = listOf(io.github.mangi.eta.ui.model.RepairTarget.AppPermission("permissions.overlay")),
        )
        val actions = mutableListOf<SettingsDestination>()
        SettingsComposeTestHost(fontScale = 2f) {
            ContextualTaskFailureRepair("conversation", repair) { actions += it }
        }.use { host ->
            assertTrue(actions.isEmpty())
            val buttons = host.nodes(merged = true).filter { it.config.contains(SemanticsActions.OnClick) }
            assertEquals(2, buttons.size)
            host.performSemanticsClick(buttons.first())
            assertEquals(listOf(SettingsDestination(AppRoute.Settings, settingId = "permissions.overlay")), actions)
            host.performSemanticsClick(host.nodes(merged = true).last { it.config.contains(SemanticsActions.OnClick) })
            assertTrue(host.nodes().none {
                it.config.getOrNull(SemanticsProperties.TestTag) == "settings_contextual_task_repair"
            })
            assertEquals(1, actions.size)
        }
    }

    private fun withImage(chat: AgentChatHomeUiState): AgentChatHomeUiState = chat.copy(
        pendingImages = listOf(PendingImageUi("image", "content://fixture/image", "", "image/png")),
    )

    private fun draft(text: String) = AgentChatHomeUiState(
        messages = emptyList(), input = text, isStreaming = false, thinkingEnabled = false,
    )
}
