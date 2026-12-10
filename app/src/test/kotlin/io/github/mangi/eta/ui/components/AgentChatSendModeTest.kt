package io.github.mangi.eta.ui.components

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.ImeAction
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.subagent.SubagentRunRegistry
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.app.ChatDraftStore
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.AgentModelOptionUi
import io.github.mangi.eta.ui.model.AgentModelPickerUiState
import io.github.mangi.eta.ui.model.AgentModelProviderGroupUi
import io.github.mangi.eta.ui.model.AgentSendIntent
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.model.ToolAccessUiState
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w320dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AgentChatSendModeTest {
    private val draftKeys = mutableListOf<String>()

    @Before
    fun initializePreferences() {
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        AgentInputDrafts.takeInjection()
    }

    @After
    fun clearDrafts() {
        draftKeys.forEach { key ->
            AgentInputDrafts.set(key, "")
            ChatDraftStore.save(RuntimeEnvironment.getApplication(), key, "")
        }
    }

    @Test
    fun streamingStartsInWaitModeAndOrdinarySendQueuesTheDraft() {
        val calls = mutableListOf<Pair<AgentSendIntent, String>>()
        val key = newDraftKey()
        SettingsComposeTestHost {
            inputBar(key, streaming = true, calls = calls)
        }.use { host ->
            val expected = label(AgentSendIntent.WAIT_FOR_CURRENT_RUN)
            assertTrue(nodeWithTag("agent_send_mode_label").config[SemanticsProperties.Text].any { expected in it.text })
            assertEquals(expected, nodeWithTag("agent_chat_send", merged = true).config[SemanticsProperties.StateDescription])
            host.performSemanticsClick(nodeWithTag("agent_chat_send", merged = true))
            assertEquals(listOf(AgentSendIntent.WAIT_FOR_CURRENT_RUN to Draft), calls)
            assertEquals("", inputText())
        }
    }

    @Test
    fun ordinaryPickerClicksRouteAllThreeModesForButtonAndIme() {
        for (intent in AgentSendIntent.entries) {
            for (ime in listOf(false, true)) {
                val calls = mutableListOf<Pair<AgentSendIntent, String>>()
                val key = newDraftKey()
                SettingsComposeTestHost { inputBar(key, streaming = true, calls = calls) }.use { host ->
                    selectMode(host, intent)
                    assertEquals(label(intent), nodeWithTag("agent_chat_send", merged = true).config[SemanticsProperties.StateDescription])
                    send(host, ime)
                    assertEquals("$intent, ime=$ime", listOf(intent to Draft), calls)
                    assertEquals("", inputText())
                }
            }
        }
    }

    @Test
    fun idleAlwaysUsesNormalSubmitAfterAnyModeIsSelected() {
        for (intent in AgentSendIntent.entries) {
            val calls = mutableListOf<Pair<AgentSendIntent, String>>()
            val key = newDraftKey()
            SettingsComposeTestHost { inputBar(key, streaming = false, calls = calls) }.use { host ->
                selectMode(host, intent)
                send(host, ime = intent == AgentSendIntent.STOP_AND_SEND_NOW)
                assertEquals(listOf(AgentSendIntent.APPEND_TO_NEXT_TURN to Draft), calls)
                assertEquals("", inputText())
            }
        }
    }

    @Test
    fun selectedLiveSubagentReceivesWaitAndStopFromButtonAndIme() {
        for (streaming in listOf(true, false)) {
            for (intent in listOf(AgentSendIntent.WAIT_FOR_CURRENT_RUN, AgentSendIntent.STOP_AND_SEND_NOW)) {
                for (ime in listOf(false, true)) {
                    val calls = mutableListOf<Pair<AgentSendIntent, String>>()
                    var stops = 0
                    val key = newDraftKey()
                    val subagentId = "send-mode-child-${UUID.randomUUID()}"
                    val controller = AgentRunController()
                    SubagentRunRegistry.register(key, subagentId, controller, ownsScreen = false)
                    try {
                        SettingsComposeTestHost {
                            inputBar(key, streaming = streaming, calls = calls, stop = { stops++ })
                        }.use { host ->
                            val initialLabel = RuntimeEnvironment.getApplication().getString(
                                R.string.eta_chat_send_mode_selected, label(AgentSendIntent.WAIT_FOR_CURRENT_RUN),
                            )
                            assertEquals(initialLabel, nodeWithTag("agent_send_mode_label")
                                .config[SemanticsProperties.Text].single().text)
                            selectSubagent(host, subagentId)
                            if (intent == AgentSendIntent.STOP_AND_SEND_NOW) selectMode(host, intent)
                            send(host, ime)
                            assertEquals("$intent, streaming=$streaming, ime=$ime", Draft, controller.pollSteeringMessage())
                            assertFalse(controller.hasPendingSteering)
                            assertFalse(controller.isCancelled)
                            assertTrue("Selected subagent must bypass every parent send callback", calls.isEmpty())
                            assertEquals(0, stops)
                            assertEquals("", inputText())
                        }
                    } finally {
                        SubagentRunRegistry.unregister(subagentId)
                        controller.cancel()
                    }
                }
            }
        }
    }

    @Test
    fun editingStillSubmitsToParentWithALiveSubagentSelected() {
        val calls = mutableListOf<Pair<AgentSendIntent, String>>()
        val key = newDraftKey()
        val subagentId = "send-mode-child-${UUID.randomUUID()}"
        val controller = AgentRunController()
        SubagentRunRegistry.register(key, subagentId, controller, ownsScreen = false)
        try {
            SettingsComposeTestHost {
                inputBar(key, streaming = true, editing = true, calls = calls)
            }.use { host ->
                selectSubagent(host, subagentId)
                send(host, ime = true)
                assertEquals(listOf(AgentSendIntent.APPEND_TO_NEXT_TURN to Draft), calls)
                assertFalse(controller.hasPendingSteering)
            }
        } finally {
            SubagentRunRegistry.unregister(subagentId)
            controller.cancel()
        }
    }

    private fun selectSubagent(host: SettingsComposeTestHost, subagentId: String) {
        host.performSemanticsClick(allNodes(merged = true).single {
            it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == subagentId.takeLast(6) } == true &&
                it.config.contains(SemanticsActions.OnClick)
        })
    }

    @Test
    fun everyStreamingModeRetainsImageTextUntilConsumptionAndProtectsNewerEdits() {
        for (intent in AgentSendIntent.entries) {
            val calls = mutableListOf<Pair<AgentSendIntent, String>>()
            val key = newDraftKey()
            SettingsComposeTestHost { inputBar(key, streaming = true, image = true, calls = calls) }.use { host ->
                selectMode(host, intent)
                send(host, ime = true)
                assertEquals(listOf(intent to Draft), calls)
                assertEquals(Draft, inputText())
                assertEquals(Draft, AgentInputDrafts.get(key))
                val field = nodeWithTag("agent_chat_input")
                assertTrue(field.config[SemanticsActions.SetText].action?.invoke(AnnotatedString("Newer draft")) == true)
                assertFalse(AgentInputDrafts.consume(key, Draft))
                assertEquals("Newer draft", AgentInputDrafts.get(key))
                assertTrue(AgentInputDrafts.consume(key, "Newer draft"))
                host.advance(20)
                assertEquals("", inputText())
            }
        }
    }

    @Test
    fun independentStopKeepsTheDraftAndSelectedMode() {
        val calls = mutableListOf<Pair<AgentSendIntent, String>>()
        var stops = 0
        val key = newDraftKey()
        SettingsComposeTestHost { inputBar(key, streaming = true, calls = calls, stop = { stops++ }) }.use { host ->
            selectMode(host, AgentSendIntent.STOP_AND_SEND_NOW)
            host.performSemanticsClick(nodeWithTag("agent_chat_stop", merged = true))
            assertEquals(1, stops)
            assertTrue(calls.isEmpty())
            assertEquals(Draft, inputText())
            send(host, ime = false)
            assertEquals(listOf(AgentSendIntent.STOP_AND_SEND_NOW to Draft), calls)
            assertEquals(1, stops)
        }
    }

    @Test
    fun editingKeepsOriginalSubmitAndHidesTheModePicker() {
        val calls = mutableListOf<Pair<AgentSendIntent, String>>()
        val key = newDraftKey()
        SettingsComposeTestHost { inputBar(key, streaming = true, editing = true, calls = calls) }.use { host ->
            assertTrue(allNodes().none { it.config.getOrNull(SemanticsProperties.TestTag) == "agent_send_mode_picker" })
            send(host, ime = true)
            assertEquals(listOf(AgentSendIntent.APPEND_TO_NEXT_TURN to Draft), calls)
        }
    }

    @Test
    fun modeLabelsRemainReadableAt320dpAnd200PercentInEveryLocale() {
        for (locale in listOf("en", "zh-rCN", "zh-rTW")) {
            RuntimeEnvironment.setQualifiers("$locale-w320dp-h900dp-mdpi")
            val calls = mutableListOf<Pair<AgentSendIntent, String>>()
            val key = newDraftKey()
            SettingsComposeTestHost(fontScale = 2f) { inputBar(key, streaming = true, calls = calls) }.use { host ->
                val inputBounds = nodeWithTag("agent_chat_input").boundsInRoot
                assertTrue("Mode controls preserve input width", inputBounds.width >= host.dp(260f))
                for (intent in AgentSendIntent.entries) {
                    host.performSemanticsClick(nodeWithTag("agent_send_mode_picker", merged = true))
                    val list = nodeWithTag("agent_send_mode_list").boundsInRoot
                    assertTrue("List fits the display width", list.left >= 0f && list.right <= host.dp(320f) + 1f)
                    for (option in AgentSendIntent.entries) {
                        val row = nodeWithTag("agent_send_mode_${option.name}")
                        assertTrue("Each mode has a full touch target", row.boundsInRoot.height >= host.dp(48f) - 1f)
                        assertTrue(row.config.contains(SemanticsActions.OnClick))
                        val text = allNodes().single {
                            it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label(option) } == true &&
                                it.config.contains(SemanticsActions.GetTextLayoutResult)
                        }
                        assertTextIsNotTruncated(text)
                    }
                    host.performSemanticsClick(nodeWithTag("agent_send_mode_${intent.name}", merged = true))
                    assertTextIsNotTruncated(nodeWithTag("agent_send_mode_label"))
                }
                assertEquals(inputBounds.width, nodeWithTag("agent_chat_input").boundsInRoot.width, 1f)
                host.captureIfRequested("eta17_send_mode_${locale.lowercase().replace('-', '_')}_320dp_200")
            }
        }
    }

    private fun newDraftKey(): String = "send-mode-${UUID.randomUUID()}".also { draftKeys += it }

    private fun label(intent: AgentSendIntent): String = RuntimeEnvironment.getApplication().getString(
        when (intent) {
            AgentSendIntent.WAIT_FOR_CURRENT_RUN -> R.string.eta_chat_send_mode_wait
            AgentSendIntent.APPEND_TO_NEXT_TURN -> R.string.eta_chat_send_mode_append
            AgentSendIntent.STOP_AND_SEND_NOW -> R.string.eta_chat_send_mode_stop
        },
    )

    private fun selectMode(host: SettingsComposeTestHost, intent: AgentSendIntent) {
        host.performSemanticsClick(nodeWithTag("agent_send_mode_picker", merged = true))
        assertEquals(3, allNodes(merged = true).count {
            it.config.getOrNull(SemanticsProperties.TestTag)?.let { tag ->
                AgentSendIntent.entries.any { option -> tag == "agent_send_mode_${option.name}" }
            } == true
        })
        host.performSemanticsClick(nodeWithTag("agent_send_mode_${intent.name}", merged = true))
    }

    private fun send(host: SettingsComposeTestHost, ime: Boolean) {
        if (ime) {
            val field = nodeWithTag("agent_chat_input")
            assertEquals(ImeAction.Send, field.config[SemanticsProperties.ImeAction])
            assertTrue(field.config[SemanticsActions.OnImeAction].action?.invoke() == true)
            host.advance(20)
        } else {
            host.performSemanticsClick(nodeWithTag("agent_chat_send", merged = true))
        }
    }

    private fun inputText(): String = nodeWithTag("agent_chat_input").config[SemanticsProperties.EditableText].text

    private fun nodeWithTag(tag: String, merged: Boolean = false): SemanticsNode = allNodes(merged).single {
        it.config.getOrNull(SemanticsProperties.TestTag) == tag
    }

    /** Dialogs have their own Compose root; leave the shared test host untouched. */
    private fun allNodes(merged: Boolean = false): List<SemanticsNode> {
        val roots = mutableListOf<ViewRootForTest>()
        fun findRoots(view: View) {
            if (view is ViewRootForTest) {
                roots += view
            } else if (view is ViewGroup) {
                for (index in 0 until view.childCount) findRoots(view.getChildAt(index))
            }
        }
        WindowInspector.getGlobalWindowViews().forEach(::findRoots)
        val nodes = mutableListOf<SemanticsNode>()
        fun visit(node: SemanticsNode) {
            nodes += node
            node.children.forEach(::visit)
        }
        roots.distinct().forEach { root ->
            root.measureAndLayoutForTest()
            val owner = root.semanticsOwner
            visit(if (merged) owner.rootSemanticsNode else owner.unmergedRootSemanticsNode)
        }
        return nodes
    }

    private fun assertTextIsNotTruncated(node: SemanticsNode) {
        val results = mutableListOf<TextLayoutResult>()
        assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) == true)
        assertTrue(results.isNotEmpty())
        assertFalse("Enlarged mode text must wrap instead of truncating", results.last().hasVisualOverflow)
    }

    @Composable
    private fun inputBar(
        draftKey: String,
        streaming: Boolean,
        calls: MutableList<Pair<AgentSendIntent, String>>,
        image: Boolean = false,
        editing: Boolean = false,
        stop: () -> Unit = {},
    ) {
        val selected = AgentModelOptionUi("entry", "provider", "Fixture", "custom", "model", "Fixture model", 32000)
        CompositionLocalProvider(LocalAppearanceSettings provides AppearanceSettings(enterToSendEnabled = true)) {
            AgentChatInputBar(
                input = Draft,
                draftKey = draftKey,
                modelPickerState = AgentModelPickerUiState(
                    providerGroups = listOf(AgentModelProviderGroupUi("provider", "Fixture", "custom", listOf(selected))),
                    selectedModel = selected,
                    loaded = true,
                ),
                isCompacting = false,
                contextUsage = AgentContextUsageUi(null, null),
                showContextUsage = false,
                isStreaming = streaming,
                reasoningEffort = ReasoningEffort.OFF,
                availableReasoningEfforts = emptyList(),
                pendingImages = if (image) listOf(PendingImageUi("image", "content://fixture/image", "", "image/png")) else emptyList(),
                pendingFileReferences = emptyList(),
                isEditingMessage = editing,
                editHasLaterTurns = false,
                preserveFollowingMessages = false,
                onReasoningEffortChange = {},
                onCompactContext = {},
                canCompactContext = false,
                onModelSelected = {},
                onSubmit = { calls += AgentSendIntent.APPEND_TO_NEXT_TURN to it },
                onQueueMessage = { calls += AgentSendIntent.WAIT_FOR_CURRENT_RUN to it },
                onInterruptAndSubmit = { calls += AgentSendIntent.STOP_AND_SEND_NOW to it },
                onStop = stop,
                onAttachImage = {},
                onRemoveImage = {},
                onAttachFiles = {},
                onAttachFolder = {},
                onAttachFilePath = {},
                onRemoveFileReference = {},
                onCancelMessageEdit = {},
                pendingMessageRefs = emptyList(),
                onAttachReference = {},
                onRemoveReference = {},
                toolAccess = ToolAccessUiState(),
                onRefreshToolAccess = {},
                onToggleTool = { _, _ -> },
            )
        }
    }

    private companion object {
        const val Draft = "ETA17 draft"
    }
}
