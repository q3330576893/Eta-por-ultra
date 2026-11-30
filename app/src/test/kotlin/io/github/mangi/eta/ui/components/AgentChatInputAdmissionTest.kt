package io.github.mangi.eta.ui.components

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import io.github.mangi.eta.R
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.app.ChatDraftStore
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.AgentModelOptionUi
import io.github.mangi.eta.ui.model.AgentModelPickerUiState
import io.github.mangi.eta.ui.model.AgentModelProviderGroupUi
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.model.ToolAccessUiState
import java.util.UUID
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
@Config(sdk = [36], application = Application::class, qualifiers = "w480dp-h1200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AgentChatInputAdmissionTest {
    @Before
    fun initializeIsolatedPreferences() {
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
        AgentInputDrafts.takeInjection()
    }

    @Test
    fun imageSubmitKeepsVisibleTextUntilAcceptanceAndReadsTheLatestEditWithoutAFrame() {
        val key = "image-admission-${UUID.randomUUID()}"
        val reset = mutableLongStateOf(0L)
        val submitted = mutableListOf<String>()
        SettingsComposeTestHost {
            inputBar(key, "Explain the image", true, false, reset.longValue, submitted::add)
        }.use { host ->
            host.performSemanticsClick(sendButton(host))
            assertEquals(listOf("Explain the image"), submitted)
            assertEquals("Explain the image", visibleText(host))
            val field = host.nodes().single { it.config.contains(SemanticsActions.SetText) }
            assertTrue(field.config[SemanticsActions.SetText].action?.invoke(AnnotatedString("Newer unsent text")) == true)
            // No frame or snapshotFlow collection between the edit and the admission read.
            assertEquals("Newer unsent text", AgentInputDrafts.get(key))
            host.advance()
            assertEquals("Newer unsent text", visibleText(host))
            reset.longValue++
            host.advance(20)
            assertEquals("", visibleText(host))
            assertEquals(1, submitted.size)
        }
        AgentInputDrafts.set(key, "")
    }

    @Test
    fun newConversationWithoutAnIdRetainsImageTextAndPublishesLiveEdits() {
        val key = AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY
        AgentInputDrafts.set(key, "")
        val submitted = mutableListOf<String>()
        SettingsComposeTestHost {
            inputBar(null, "A new image draft", true, false, 0L, submitted::add)
        }.use { host ->
            host.performSemanticsClick(sendButton(host))
            assertEquals(listOf("A new image draft"), submitted)
            assertEquals("A new image draft", visibleText(host))
            val field = host.nodes().single { it.config.contains(SemanticsActions.SetText) }
            assertTrue(field.config[SemanticsActions.SetText].action?.invoke(AnnotatedString("Still editing")) == true)
            assertEquals("Still editing", AgentInputDrafts.get(key))
        }
        AgentInputDrafts.set(key, "")
    }

    @Test
    fun streamingDefaultAndLongPressQueueBothRetainTheImageDraft() {
        val key = "image-queue-${UUID.randomUUID()}"
        val submitted = mutableListOf<String>()
        val queued = mutableListOf<String>()
        SettingsComposeTestHost {
            inputBar(key, "Keep this image draft", true, true, 0L, submitted::add, queued::add)
        }.use { host ->
            host.performSemanticsClick(sendButton(host))
            assertTrue(submitted.isEmpty())
            assertEquals(listOf("Keep this image draft"), queued)
            assertEquals("Keep this image draft", visibleText(host))
            val send = sendButton(host)
            assertTrue(send.config[SemanticsActions.OnLongClick].action?.invoke() == true)
            host.advance(20)
            assertEquals(listOf("Keep this image draft", "Keep this image draft"), queued)
            assertEquals("Keep this image draft", visibleText(host))
        }
        AgentInputDrafts.set(key, "")
    }

    @Test
    fun plainTextSendStillClearsImmediatelyAndCallsTheExistingTargetOnce() {
        val key = "plain-send-${UUID.randomUUID()}"
        val submitted = mutableListOf<String>()
        SettingsComposeTestHost {
            inputBar(key, "Plain text", false, false, 0L, submitted::add)
        }.use { host ->
            host.performSemanticsClick(sendButton(host))
            assertEquals(listOf("Plain text"), submitted)
            assertEquals("", visibleText(host))
        }
        AgentInputDrafts.set(key, "")
    }

    @Test
    fun disposingBeforeTheNextFramePreservesNewAndExistingConversationDrafts() {
        val context = RuntimeEnvironment.getApplication()
        listOf(null, "remount-${UUID.randomUUID()}").forEach { key ->
            val trackedKey = key ?: AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY
            AgentInputDrafts.set(trackedKey, "")
            try {
                val first = SettingsComposeTestHost {
                    inputBar(key, "Previously collected", true, false, 0L, {})
                }
                try {
                    val field = first.nodes().single { it.config.contains(SemanticsActions.SetText) }
                    assertTrue(field.config[SemanticsActions.SetText].action
                        ?.invoke(AnnotatedString("Latest edit before disposal")) == true)
                    // Dispose without advancing a frame or allowing snapshotFlow to collect the edit.
                } finally {
                    first.close()
                }
                assertEquals("Latest edit before disposal", AgentInputDrafts.get(trackedKey))
                if (key != null) {
                    assertEquals("Latest edit before disposal", ChatDraftStore.load(context, key))
                }
                SettingsComposeTestHost {
                    inputBar(key, "", true, false, 0L, {})
                }.use { remounted ->
                    assertEquals("Latest edit before disposal", visibleText(remounted))
                }
            } finally {
                AgentInputDrafts.set(trackedKey, "")
                if (key != null) ChatDraftStore.save(context, key, "")
            }
        }
    }

    @Test
    fun imageAcceptanceBeforeNewConversationIdKeepsThePostAcceptEditAcrossKeyRemount() {
        val temporaryKey = AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY
        val selectedKey = mutableStateOf<String?>(null)
        val inputText = mutableStateOf("Image request")
        AgentInputDrafts.set(temporaryKey, "")
        try {
            SettingsComposeTestHost {
                key(selectedKey.value) {
                    inputBar(selectedKey.value, inputText.value, selectedKey.value == null,
                        false, if (selectedKey.value == null) 7L else 0L, {})
                }
            }.use { host ->
                // A prior reset belongs to the old editor; the accepted new ID starts at token zero.
                val initial = host.nodes().single { it.config.contains(SemanticsActions.SetText) }
                assertTrue(initial.config[SemanticsActions.SetText].action
                    ?.invoke(AnnotatedString("Image request")) == true)
                host.advance(20)
                host.performSemanticsClick(sendButton(host))
                assertEquals("Image request", visibleText(host))
                assertTrue(AgentInputDrafts.consume(temporaryKey, "Image request"))
                assertEquals("", AgentInputDrafts.get(temporaryKey))
                // The application changes the identity synchronously after consuming the submitted text.
                AgentInputDrafts.handoff(temporaryKey, "accepted-conversation")
                selectedKey.value = "accepted-conversation"
                inputText.value = ""
                val original = host.nodes().single { it.config.contains(SemanticsActions.SetText) }
                assertTrue(original.config[SemanticsActions.SetText].action
                    ?.invoke(AnnotatedString("New edit after acceptance")) == true)

                // No composition/frame runs between acceptance, the ID handoff and this new edit.
                assertEquals("New edit after acceptance", AgentInputDrafts.get("accepted-conversation"))
                host.advance(20)
                assertEquals("New edit after acceptance", visibleText(host))
                assertEquals("New edit after acceptance", AgentInputDrafts.get("accepted-conversation"))
            }
        } finally {
            AgentInputDrafts.set(temporaryKey, "")
            AgentInputDrafts.set("accepted-conversation", "")
        }
    }

    @Test
    fun acceptedTemporaryImageDraftStaysEmptyAfterRemount() {
        val key = AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY
        val reset = mutableLongStateOf(0L)
        AgentInputDrafts.set(key, "")
        try {
            SettingsComposeTestHost {
                inputBar(null, "Accepted image text", reset.longValue == 0L, false, reset.longValue, {})
            }.use { host ->
                reset.longValue = 1L
                host.advance(20)
                assertEquals("", visibleText(host))
            }
            assertEquals("", AgentInputDrafts.get(key))
            SettingsComposeTestHost {
                inputBar(null, "", true, false, 0L, {})
            }.use { remounted -> assertEquals("", visibleText(remounted)) }
        } finally {
            AgentInputDrafts.set(key, "")
        }
    }

    @Test
    fun acceptingImageConsumesOnlyTheEditorTextThatWasSubmitted() {
        val key = "consume-${UUID.randomUUID()}"
        try {
            SettingsComposeTestHost {
                inputBar(key, "Submitted image text", true, false, 0L, {})
            }.use { host ->
                host.performSemanticsClick(sendButton(host))
                assertFalse(AgentInputDrafts.consume(key, "Outdated image text"))
                assertEquals("Submitted image text", visibleText(host))
                assertTrue(AgentInputDrafts.consume(key, "Submitted image text"))
                assertEquals("", AgentInputDrafts.get(key))
                val field = host.nodes().single { it.config.contains(SemanticsActions.SetText) }
                assertTrue(field.config[SemanticsActions.SetText].action
                    ?.invoke(AnnotatedString("New unsent text")) == true)
                assertFalse(AgentInputDrafts.consume(key, "Submitted image text"))
                assertEquals("New unsent text", AgentInputDrafts.get(key))
                host.advance(20)
                assertEquals("New unsent text", visibleText(host))
                assertEquals("New unsent text", ChatDraftStore.load(RuntimeEnvironment.getApplication(), key))
            }
        } finally {
            AgentInputDrafts.set(key, "")
            ChatDraftStore.save(RuntimeEnvironment.getApplication(), key, "")
        }
    }

    @Test
    fun acceptedImageEditExitKeepsTextTypedBeforeTheNextEffect() {
        val key = "accepted-edit-${UUID.randomUUID()}"
        val editing = mutableStateOf(true)
        val input = mutableStateOf("Original image edit")
        try {
            SettingsComposeTestHost {
                inputBar(key, input.value, editing.value, false, 0L, {}, editing = editing.value)
            }.use { host ->
                host.performSemanticsClick(sendButton(host))
                assertTrue(AgentInputDrafts.consume(key, "Original image edit"))
                input.value = ""
                editing.value = false
                val field = host.nodes().single { it.config.contains(SemanticsActions.SetText) }
                assertTrue(field.config[SemanticsActions.SetText].action
                    ?.invoke(AnnotatedString("New text after accepted edit")) == true)
                assertEquals("New text after accepted edit", AgentInputDrafts.get(key))
                // Business state has exited editing; its old effect has yet to run.
                host.advance(20)
                assertEquals("New text after accepted edit", visibleText(host))
                assertEquals("New text after accepted edit", AgentInputDrafts.get(key))
            }
        } finally {
            AgentInputDrafts.set(key, "")
            ChatDraftStore.save(RuntimeEnvironment.getApplication(), key, "")
        }
    }

    @Test
    fun cancellingAnImageEditStillRestoresThePreviousUnsentDraft() {
        val key = "cancelled-edit-${UUID.randomUUID()}"
        val editing = mutableStateOf(true)
        val input = mutableStateOf("Original image edit")
        try {
            SettingsComposeTestHost {
                inputBar(key, input.value, editing.value, false, 0L, {}, editing = editing.value)
            }.use { host ->
                val field = host.nodes().single { it.config.contains(SemanticsActions.SetText) }
                assertTrue(field.config[SemanticsActions.SetText].action
                    ?.invoke(AnnotatedString("Unsubmitted edited text")) == true)
                input.value = "Previous unsent draft"
                editing.value = false
                host.advance(20)
                assertEquals("Previous unsent draft", visibleText(host))
                assertEquals("Previous unsent draft", AgentInputDrafts.get(key))
            }
        } finally {
            AgentInputDrafts.set(key, "")
            ChatDraftStore.save(RuntimeEnvironment.getApplication(), key, "")
        }
    }

    @Test
    fun handoffKeepsItsOriginalEditorAndCannotDetachANewerTemporaryEditor() {
        val source = "handoff-source-${UUID.randomUUID()}"
        val target = "handoff-target-${UUID.randomUUID()}"
        var originalText = "Accepted text"
        val original = AgentInputDrafts.registerEditor(source, consumeText = { expected ->
            if (originalText == expected) { originalText = ""; true } else false
        }) { originalText }
        var replacement: AutoCloseable? = null
        var destination: AutoCloseable? = null
        try {
            assertTrue(AgentInputDrafts.consume(source, "Accepted text"))
            AgentInputDrafts.handoff(source, target)
            originalText = "Post-accept text"
            replacement = AgentInputDrafts.registerEditor(source) { "Independent temporary draft" }
            assertEquals("Post-accept text", AgentInputDrafts.get(target))
            assertFalse(AgentInputDrafts.consume(target, "Independent temporary draft"))
            val migrated = AgentInputDrafts.get(target)
            destination = AgentInputDrafts.registerEditor(target) { migrated }
            original.close()
            assertEquals("Post-accept text", AgentInputDrafts.get(target))
            assertEquals("Independent temporary draft", AgentInputDrafts.get(source))
        } finally {
            destination?.close()
            replacement?.close()
            original.close()
            AgentInputDrafts.set(source, "")
            AgentInputDrafts.set(target, "")
        }
    }

    @Test
    fun disposingAnOldEditorCannotDetachItsReplacement() {
        val key = "editor-${UUID.randomUUID()}"
        AgentInputDrafts.set(key, "persisted")
        var oldText = "old editor"
        var newText = "new editor"
        val old = AgentInputDrafts.registerEditor(key) { oldText }
        val replacement = AgentInputDrafts.registerEditor(key) { newText }
        try {
            old.close()
            oldText = "old late edit"
            newText = "new latest edit"
            assertEquals("new latest edit", AgentInputDrafts.get(key))
            replacement.close()
            assertEquals("new latest edit", AgentInputDrafts.get(key))
            assertFalse(AgentInputDrafts.get(key).contains(oldText))
        } finally {
            old.close()
            replacement.close()
            AgentInputDrafts.set(key, "")
        }
    }

    @Test
    fun closingTheReplacementThenTheOldEditorFlushesOnlyTheReplacement() {
        val key = "editor-reverse-${UUID.randomUUID()}"
        val persisted = mutableListOf<String>()
        var oldText = "old editor"
        var latestText = "latest editor"
        val old = AgentInputDrafts.registerEditor(key, persist = { persisted += "old:$it" }) { oldText }
        val replacement = AgentInputDrafts.registerEditor(key, persist = { persisted += "new:$it" }) { latestText }
        try {
            latestText = "last visible edit"
            replacement.close()
            oldText = "late disposed editor"
            old.close()
            replacement.close()
            assertEquals("last visible edit", AgentInputDrafts.get(key))
            assertEquals(listOf("new:last visible edit"), persisted)
        } finally {
            old.close()
            replacement.close()
            AgentInputDrafts.set(key, "")
        }
    }

    private fun sendButton(host: SettingsComposeTestHost) = host.nodes(merged = true).single { node ->
        node.config.contains(SemanticsActions.OnClick) &&
            node.config.getOrNull(SemanticsProperties.ContentDescription)
                ?.contains(RuntimeEnvironment.getApplication().getString(R.string.chat_send)) == true
    }

    private fun visibleText(host: SettingsComposeTestHost): String = host.nodes().single {
        it.config.contains(SemanticsActions.SetText)
    }.config[SemanticsProperties.EditableText].text

    @Composable
    private fun inputBar(
        key: String?,
        text: String,
        image: Boolean,
        streaming: Boolean,
        reset: Long,
        submit: (String) -> Unit,
        queue: (String) -> Unit = {},
        editing: Boolean = false,
    ) {
        val selected = AgentModelOptionUi("entry", "provider", "Fixture", "custom", "model", "Fixture model", 32000)
        AgentChatInputBar(
            input = text,
            draftKey = key,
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
            onSubmit = submit,
            onQueueMessage = queue,
            onStop = {},
            onAttachImage = {},
            onRemoveImage = {},
            onAttachFiles = {},
            onAttachFolder = {},
            onAttachFilePath = {},
            onRemoveFileReference = {},
            onCancelMessageEdit = {},
            inputResetToken = reset,
            pendingMessageRefs = emptyList(),
            onAttachReference = {},
            onRemoveReference = {},
            toolAccess = ToolAccessUiState(),
            onRefreshToolAccess = {},
            onToggleTool = { _, _ -> },
        )
    }
}
