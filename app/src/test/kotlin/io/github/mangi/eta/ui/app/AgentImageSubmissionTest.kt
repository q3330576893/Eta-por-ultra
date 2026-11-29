package io.github.mangi.eta.ui.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import org.robolectric.shadows.ShadowToast
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.AgentFileReference
import io.github.mangi.eta.agent.model.AgentFileReferenceKind
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.runtime.AgentRuntimeWire
import io.github.mangi.eta.data.model.CustomProviderSetting
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.components.AgentInputDrafts
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.MessageEditUiState
import io.github.mangi.eta.ui.model.MessageReferenceUi
import io.github.mangi.eta.ui.model.PendingFileReferenceUi
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.model.QueuedMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** AppState consumers, not a parallel draft reducer. All model resolution is a suspended local fixture. */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS", application = Application::class)
class AgentImageSubmissionTest {
    private lateinit var application: Context
    private val fixtures = mutableListOf<Fixture>()

    @Before
    fun setUp() {
        application = RuntimeEnvironment.getApplication()
        // This changes the cached capability only; it does not probe or execute su.
        RootAccess.markDenied()
    }

    @After
    fun tearDown() {
        fixtures.forEach { it.scope.cancel() }
        listOf("c", "other", AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY).forEach {
            AgentInputDrafts.set(it, "")
        }
        AgentInputDrafts.takeInjection()
    }

    @Test
    fun unsupportedUnknownAndAbsentConfigLeaveAllDraftOwnershipUntouched() {
        for (config in listOf(modelConfig(false), modelConfig(null), null)) {
            val fixture = fixture(draft(editing = true))
            val before = fixture.app.homeState
            fixture.app.sendCurrentMessage(before.input)
            assertEquals(before, fixture.app.homeState)
            assertEquals(listOf("m1"), fixture.requestedModelIds)
            fixture.reply(config)
            assertEquals(before, fixture.app.homeState)
            assertNoRun(fixture)
            assertEquals("c", fixture.app.conversationPaneState.selectedConversationId)
        }
    }

    @Test
    fun fallbackOrMissingModelIdentityRetainsAnImageDraft() {
        for (returnedId in listOf("m2", "")) {
            val fixture = fixture(draft(editing = true))
            val before = fixture.app.homeState
            fixture.app.sendCurrentMessage(before.input)
            assertEquals(listOf("m1"), fixture.requestedModelIds)
            // Model observation has not refreshed: the UI still says m1, while lookup returned a fallback.
            fixture.reply(modelConfig(true).copy(modelEntryId = returnedId))
            assertEquals(before, fixture.app.homeState)
            assertEquals("m1", fixture.app.homeState.modelId)
            assertEquals(before.input, AgentInputDrafts.get("c"))
            assertEquals("c", fixture.app.conversationPaneState.selectedConversationId)
            assertNoRun(fixture)
        }
    }

    @Test
    fun imageWithoutACapturedModelIdentityRetainsItsDraft() {
        val fixture = fixture(draft())
        field("providers").set(fixture.app, emptyList<CustomProviderSetting>())
        field("defaultProviderId").set(fixture.app, null)
        field("defaultModelId").set(fixture.app, null)
        invoke(fixture.app, "refreshConversationModel", emptyArray())
        val before = fixture.app.homeState
        fixture.app.sendCurrentMessage(before.input)
        assertEquals(listOf<String?>(null), fixture.requestedModelIds)
        fixture.reply(modelConfig(true))
        assertEquals(before, fixture.app.homeState)
        assertEquals(before.input, AgentInputDrafts.get("c"))
        assertNoRun(fixture)
    }

    @Test
    fun newConversationFailureDoesNotAllocateAConversationOrResetTheEditorToken() {
        val fixture = fixture(draft(), selected = null)
        val before = fixture.app.homeState
        fixture.app.sendCurrentMessage("  image question  ")
        val submitted = fixture.app.homeState
        assertEquals("  image question  ", submitted.input)
        assertEquals(before.inputResetToken, submitted.inputResetToken)
        fixture.reply(modelConfig(false))
        assertEquals(submitted, fixture.app.homeState)
        assertNull(fixture.app.conversationPaneState.selectedConversationId)
        assertTrue(fixture.app.conversationPaneState.conversations.isEmpty())
        assertNoRun(fixture)
    }

    @Test
    fun doubleClickSharesOneResolutionAndAValidSubmissionConsumesOnlyOnce() {
        val fixture = fixture(draft())
        val before = fixture.app.homeState
        fixture.app.sendCurrentMessage(before.input)
        fixture.app.sendCurrentMessage(before.input)
        assertEquals(1, fixture.pending.size)
        fixture.reply(modelConfig(true))
        assertEquals(1, fixture.requestedModelIds.size)
        assertEquals(1, fixture.foregroundRequests)
        assertEquals(before.messages.size + 1, fixture.app.homeState.messages.size)
        assertTrue(fixture.app.homeState.isStreaming)
        assertEquals("", fixture.app.homeState.input)
        assertTrue(fixture.app.homeState.pendingImages.isEmpty())
        assertTrue(fixture.app.homeState.pendingFileReferences.isEmpty())
        assertTrue(fixture.app.homeState.pendingMessageRefs.isEmpty())
        assertEquals(before.inputResetToken, fixture.app.homeState.inputResetToken)
        assertEquals("", AgentInputDrafts.get("c"))
        assertEquals("m1", fixture.app.homeState.modelId)
        assertEquals(1, runOwners(fixture.app).size)
        assertEquals(0, fixture.bindRequests)
        // Foreground acquisition cancels the scope before the lazy preparation Job starts.
        // Thus this test validates admission/consumption, not a model endpoint or Binder run.
    }

    @Test
    fun acceptedImageConsumesVisibleDraftBeforePublishingAndPreservesLaterTyping() {
        for (queueOnly in listOf(false, true)) {
            val fixture = fixture(draft().copy(isStreaming = queueOnly))
            val before = fixture.app.homeState
            var visibleText = before.input
            var consumeCalls = 0
            val persisted = mutableListOf<String>()
            AgentInputDrafts.registerEditor(
                key = "c",
                persist = { persisted += it },
                consumeText = { expected ->
                    assertEquals(before.input, expected)
                    assertEquals(before, fixture.app.homeState)
                    assertEquals(0, fixture.foregroundRequests)
                    if (visibleText != expected) {
                        false
                    } else {
                        visibleText = ""
                        consumeCalls++
                        true
                    }
                },
            ) { visibleText }.use {
                if (queueOnly) fixture.app.queueCurrentMessage(visibleText) else fixture.app.sendCurrentMessage(visibleText)
                fixture.reply(modelConfig(true))
                assertEquals("", visibleText)
                assertEquals(1, consumeCalls)
                assertEquals(listOf(""), persisted)
                assertEquals(before.inputResetToken, fixture.app.homeState.inputResetToken)
                assertTrue(fixture.app.homeState.pendingImages.isEmpty())
                assertEquals(if (queueOnly) 1 else 0, fixture.app.homeState.queuedMessages.size)
                assertEquals(if (queueOnly) 0 else 1, fixture.foregroundRequests)
                // This key is live immediately after acceptance, before another Compose frame or snapshotFlow.
                visibleText = "B typed after acceptance"
                assertEquals(visibleText, AgentInputDrafts.get("c"))
                assertEquals(before.inputResetToken, fixture.app.homeState.inputResetToken)
                assertEquals(1, consumeCalls)
                assertEquals(1, fixture.requestedModelIds.size)
                assertEquals(0, fixture.bindRequests)
            }
        }
    }

    @Test
    fun failedConditionalConsumeRetainsPayloadAndDoesNotPublishARun() {
        for (withConsumer in listOf(false, true)) {
            val fixture = fixture(draft(editing = true))
            val before = fixture.app.homeState
            var visibleText = before.input
            var consumeCalls = 0
            val persisted = mutableListOf<String>()
            val consumer: ((String) -> Boolean)? = if (withConsumer) ({ _ ->
                consumeCalls++
                visibleText = "new typing at the consume boundary"
                false
            }) else null
            AgentInputDrafts.registerEditor("c", persist = { persisted += it }, consumeText = consumer) { visibleText }.use {
                fixture.app.sendCurrentMessage(visibleText)
                fixture.reply(modelConfig(true))
                assertEquals(before, fixture.app.homeState)
                assertEquals(if (withConsumer) 1 else 0, consumeCalls)
                assertTrue(persisted.isEmpty())
                assertEquals(visibleText, AgentInputDrafts.get("c"))
                assertNoRun(fixture)
                assertEquals(0, fixture.bindRequests)
            }
        }
    }

    @Test
    fun newConversationImageHandsOffLaterTypingBeforeItsEditorRebinds() {
        val fixture = fixture(draft(), selected = null)
        val before = fixture.app.homeState
        assertTrue("Fixture must expose a positive inherited reset token", before.inputResetToken > 0L)
        val temporaryKey = AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY
        var visibleText = before.input
        var consumeCalls = 0
        val oldEditor = AgentInputDrafts.registerEditor(temporaryKey, consumeText = { expected ->
            if (visibleText != expected) {
                false
            } else {
                visibleText = ""
                consumeCalls++
                true
            }
        }) { visibleText }
        var newId: String? = null
        try {
            fixture.app.sendCurrentMessage(visibleText)
            fixture.reply(modelConfig(true))
            val acceptedId = requireNotNull(fixture.app.conversationPaneState.selectedConversationId)
            newId = acceptedId
            assertEquals(1, consumeCalls)
            assertEquals("", visibleText)
            // The real InputBar's initial effect clears only a positive token; zero must reach its new key.
            assertEquals(0L, fixture.app.homeState.inputResetToken)
            assertEquals("", fixture.app.homeState.input)
            visibleText = "B typed before the new editor mounts"
            assertEquals(visibleText, AgentInputDrafts.get(acceptedId))
            oldEditor.close()
            assertEquals(visibleText, AgentInputDrafts.get(acceptedId))
            val nextVisibleText = AgentInputDrafts.get(acceptedId)
            AgentInputDrafts.registerEditor(acceptedId) { nextVisibleText }.use {
                oldEditor.close()
                assertEquals(visibleText, AgentInputDrafts.get(acceptedId))
                assertEquals(0L, fixture.app.homeState.inputResetToken)
                assertEquals(1, fixture.foregroundRequests)
                assertEquals(0, fixture.bindRequests)
            }
        } finally {
            oldEditor.close()
            newId?.let { AgentInputDrafts.set(it, "") }
        }
    }

    @Test
    fun textOnlySubmissionStillTakesItsExistingImmediateRunPath() {
        val fixture = fixture(draft().copy(pendingImages = emptyList(), pendingFileReferences = emptyList()))
        fixture.app.sendCurrentMessage("ordinary text")
        assertTrue(fixture.app.homeState.isStreaming)
        assertEquals(1, fixture.foregroundRequests)
        assertTrue(fixture.requestedModelIds.isEmpty())
        assertEquals(0, fixture.bindRequests)
    }

    @Test
    fun stoppingPendingAdmissionRetainsPayloadAndIgnoresTheLateConfig() {
        val fixture = fixture(draft())
        val before = fixture.app.homeState
        fixture.app.sendCurrentMessage(before.input)
        fixture.app.stopCurrentRun()
        fixture.reply(modelConfig(true))
        assertEquals(before, fixture.app.homeState)
        assertNoRun(fixture)
    }

    @Test
    fun liveEditorChangeWithoutABusinessStateUpdateInvalidatesLateAdmission() {
        val fixture = fixture(draft())
        var visibleText = fixture.app.homeState.input
        AgentInputDrafts.registerEditor("c") { visibleText }.use {
            fixture.app.sendCurrentMessage(visibleText)
            val before = fixture.app.homeState
            visibleText = "newer keystroke before snapshotFlow"
            fixture.reply(modelConfig(true))
            assertEquals(before, fixture.app.homeState)
            assertEquals(visibleText, AgentInputDrafts.get("c"))
            assertNoRun(fixture)
        }
    }

    @Test
    fun attachmentChangeAndNewSubmissionCannotBeConsumedByAnOlderResult() {
        val fixture = fixture(draft())
        fixture.app.sendCurrentMessage(fixture.app.homeState.input)
        fixture.app.removePendingImage("image")
        // Reattach by restoring the existing draft through the real update consumer.
        invoke(fixture.app, "updateCurrentConversation", arrayOf(AgentChatHomeUiState::class.java, Boolean::class.javaPrimitiveType!!),
            fixture.app.homeState.copy(pendingImages = draft().pendingImages), false)
        fixture.app.sendCurrentMessage(fixture.app.homeState.input)
        assertEquals(2, fixture.pending.size)
        fixture.reply(modelConfig(true), index = 0)
        assertNoRun(fixture)
        assertTrue(fixture.app.homeState.pendingImages.isNotEmpty())
        fixture.reply(modelConfig(false), index = 1)
        assertNoRun(fixture)
    }

    @Test
    fun modelAndSessionChangesInvalidatePendingAdmissionWithoutCrossSessionWrites() {
        val changedModel = fixture(draft())
        changedModel.app.sendCurrentMessage(changedModel.app.homeState.input)
        changedModel.app.selectModel("m2")
        val afterModelChange = changedModel.app.homeState
        changedModel.reply(modelConfig(true))
        assertEquals(afterModelChange, changedModel.app.homeState)
        assertEquals("m2", changedModel.app.homeState.modelId)
        assertNoRun(changedModel)

        val changedSession = fixture(draft())
        val oldDraft = changedSession.app.homeState
        changedSession.app.sendCurrentMessage(oldDraft.input)
        changedSession.app.selectConversation("other")
        val other = changedSession.app.homeState
        changedSession.reply(modelConfig(true))
        assertEquals(other, changedSession.app.homeState)
        assertEquals("other", changedSession.app.conversationPaneState.selectedConversationId)
        assertEquals(oldDraft, conversationStates(changedSession.app).getValue("c"))
        assertNoRun(changedSession)
    }

    @Test
    fun importAttemptInvalidatesAdmissionEvenWhenImportAbortsBeforeReadingBackup() = runBlocking {
        val fixture = fixture(draft().copy(isStreaming = true))
        val before = fixture.app.homeState
        fixture.app.sendCurrentMessage(before.input)
        // The real local-busy gate aborts before reading the stream or contacting Runtime.
        val imported = runCatching { fixture.app.importBackup(ByteArrayInputStream(byteArrayOf())) }
        assertTrue(imported.isFailure)
        fixture.reply(modelConfig(true))
        assertEquals(before, fixture.app.homeState)
        assertEquals(0, fixture.bindRequests)
        assertNoRun(fixture)
    }

    @Test
    fun streamingQueueAdmissionRejectsInPlaceAndSuccessAddsOnePayload() {
        val rejected = fixture(draft().copy(isStreaming = true))
        val before = rejected.app.homeState
        rejected.app.queueCurrentMessage(before.input)
        rejected.reply(modelConfig(false))
        assertEquals(before, rejected.app.homeState)
        assertTrue(rejected.app.homeState.queuedMessages.isEmpty())
        assertNoRun(rejected)

        val admitted = fixture(draft().copy(isStreaming = true))
        admitted.app.queueCurrentMessage(admitted.app.homeState.input)
        admitted.app.queueCurrentMessage(admitted.app.homeState.input)
        admitted.reply(modelConfig(true))
        val queued = admitted.app.homeState.queuedMessages.single()
        assertEquals(draft().pendingImages, queued.pendingImages)
        assertEquals(draft().pendingFileReferences, queued.pendingFileReferences)
        assertTrue(admitted.app.homeState.pendingImages.isEmpty())
        assertEquals(1, admitted.requestedModelIds.size)
        assertNoRun(admitted)
    }

    @Test
    fun queuedFailurePreservesTheSameIdAndANewerDraftForRetry() {
        val queued = queuedImage()
        val fixture = fixture(draft().copy(queuedMessages = listOf(queued)))
        val before = fixture.app.homeState
        fixture.app.steerQueuedMessage(queued.id)
        fixture.reply(modelConfig(false))
        assertEquals(before, fixture.app.homeState)
        fixture.app.steerQueuedMessage(queued.id)
        fixture.reply(modelConfig(null))
        assertEquals(listOf(queued), fixture.app.homeState.queuedMessages)
        assertEquals(before.input, fixture.app.homeState.input)
        assertNoRun(fixture)
    }

    @Test
    fun queuedFallbackKeepsItsIdAndTheIndependentDraft() {
        val queued = queuedImage()
        val fixture = fixture(draft().copy(queuedMessages = listOf(queued)))
        val before = fixture.app.homeState
        fixture.app.steerQueuedMessage(queued.id)
        assertEquals(listOf("m1"), fixture.requestedModelIds)
        fixture.reply(modelConfig(true).copy(modelEntryId = "m2"))
        assertEquals(before, fixture.app.homeState)
        assertEquals(listOf(queued), fixture.app.homeState.queuedMessages)
        assertEquals(before.input, AgentInputDrafts.get("c"))
        assertNoRun(fixture)
    }

    @Test
    fun queuedSuccessRemovesOneIdAndPreservesUnrelatedDraftAttachmentsAndToken() {
        val queued = queuedImage()
        val fixture = fixture(draft().copy(queuedMessages = listOf(queued)))
        val before = fixture.app.homeState
        // A read-only editor would fail consume; queued dispatch must not consume this independent draft.
        AgentInputDrafts.registerEditor("c") { before.input }.use {
            fixture.app.steerQueuedMessage(queued.id)
            fixture.app.steerQueuedMessage(queued.id)
            fixture.reply(modelConfig(true))
            assertEquals(1, fixture.foregroundRequests)
            assertTrue(fixture.app.homeState.queuedMessages.isEmpty())
            assertEquals(before.input, fixture.app.homeState.input)
            assertEquals(before.pendingImages, fixture.app.homeState.pendingImages)
            assertEquals(before.pendingFileReferences, fixture.app.homeState.pendingFileReferences)
            assertEquals(before.pendingMessageRefs, fixture.app.homeState.pendingMessageRefs)
            assertEquals(before.inputResetToken, fixture.app.homeState.inputResetToken)
            assertEquals(before.input, AgentInputDrafts.get("c"))
            assertEquals(1, fixture.requestedModelIds.size)
        }
    }

    @Test
    fun automaticRunCompletionDoesNotPopAnImageQueueBeforeAdmission() {
        val queued = queuedImage()
        val fixture = fixture(draft().copy(isStreaming = true, queuedMessages = listOf(queued)))
        runOwners(fixture.app)["old-run"] = "c"
        field("currentRunId").set(fixture.app, "old-run")
        invoke(fixture.app, "applyRunResult", arrayOf(String::class.java, AgentRuntimeWire.RunResult::class.java,
            Boolean::class.javaPrimitiveType!!), "old-run", AgentRuntimeWire.RunResult("old-run", true, "finished"), false)
        assertEquals(listOf(queued), fixture.app.homeState.queuedMessages)
        val afterCompletion = fixture.app.homeState
        fixture.reply(modelConfig(false))
        assertEquals(afterCompletion, fixture.app.homeState)
        assertEquals(listOf(queued), fixture.app.homeState.queuedMessages)
        assertFalse(fixture.app.homeState.isStreaming)
        assertNoRun(fixture)
    }

    private fun draft(editing: Boolean = false): AgentChatHomeUiState {
        val original = UserMessageUi(id = "original-user", content = "original message")
        return AgentChatHomeUiState(
            input = "  image question  ", modelId = "m1", inputResetToken = 7,
            isStreaming = false, thinkingEnabled = false, reasoningEffort = ReasoningEffort.OFF,
            messages = listOf(original),
            history = listOf(AgentModelClient.ConversationMessage("user", "original message", messageId = original.id)),
            pendingImages = listOf(PendingImageUi("image", "content://fixture/image", "data:image/png;base64,AA==", "image/png")),
            pendingFileReferences = listOf(PendingFileReferenceUi("file", AgentFileReference(
                "fixture.txt", "/fixture/fixture.txt", AgentFileReferenceKind.File))),
            pendingMessageRefs = listOf(MessageReferenceUi(original.id, 1, true, original.content)),
            messageEdit = if (editing) MessageEditUiState(original.id, "previous draft", emptyList(), emptyList(), false) else null,
        )
    }

    /** ETA23/P1 回归：attachImage 的 decode→附着全程走真实调度，主线程逻辑由 Robolectric looper 驱动。 */
    private inner class LiveFixture(chat: AgentChatHomeUiState) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val context = object : ContextWrapper(application) {
            override fun getApplicationContext(): Context = this
            override fun startForegroundService(service: Intent): ComponentName {
                scope.cancel()
                return requireNotNull(service.component)
            }
            override fun stopService(service: Intent): Boolean = true
            override fun bindService(service: Intent, connection: ServiceConnection, flags: Int): Boolean = false
        }
        val app = AgentAppState(context, scope,
            initialConversations = AgentConversationStore.Snapshot(selectedConversationId = "c",
                conversationsById = mapOf("c" to chat,
                    "other" to AgentChatHomeUiState(
                        messages = emptyList(), input = "other draft", isStreaming = false,
                        thinkingEnabled = false, modelId = "m2",
                    )),
                titles = emptyMap(), updatedAt = emptyMap()),
            observeRuntimeOnStart = false,
            runtimeConfigResolver = { suspendCoroutine<AgentModelClient.ModelConfig?> { } },
        )

        init {
            field("providers").set(app, listOf(CustomProviderSetting("provider", "fixture", "http://127.0.0.1:1/v1",
                models = listOf(Model("m1", "wire-m1", "first", visionOverride = true),
                    Model("m2", "wire-m2", "second", visionOverride = true)))))
            field("defaultProviderId").set(app, "provider")
            field("defaultModelId").set(app, "m1")
            invoke(app, "refreshConversationModel", emptyArray())
            AgentInputDrafts.set("c", app.homeState.input)
        }

        val mainLooper = Looper.getMainLooper()

        /**
         * 反复驱动主线程 looper，直到条件满足或超时；返回条件最终是否成立。
         * 超时用挂钟时间：SystemClock.elapsedRealtime() 是 Robolectric 虚拟时钟，
         * 主线程被本循环占住时 looper 队列为空，虚拟时钟不再前进，用它判超时会死循环。
         */
        fun awaitMain(timeoutMs: Long = 10_000, condition: () -> Boolean): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                if (condition()) return true
                shadowOf(mainLooper).idle()
                Thread.sleep(10)
            }
            return condition()
        }

        /** fence 丢弃分支的可靠信号：全局最新 toast 即“会话已切换，未添加所选路径”。 */
        fun latestToastTextOrNull(): String? = ShadowToast.getTextOfLatestToast()

        @Suppress("UNCHECKED_CAST")
        fun ownerVersion(): Long = field("fileAttachmentOwnerVersion").get(app) as Long
    }

    private fun attachablePngDataUrl(): String {
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(32, 92, 180))
        val bytes = ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            output.toByteArray()
        }
        bitmap.recycle()
        return "data:image/png;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    @Test
    fun attachImageOnUnchangedConversationAppendsDecodedPendingImage() {
        val live = LiveFixture(draft())
        val dataUrl = attachablePngDataUrl()
        live.app.attachImage(dataUrl)
        val appended = live.awaitMain { live.app.homeState.pendingImages.size == 2 }
        assertTrue("fresh attachImage 应在主线程附着解码后的图片", appended)
        val pending = live.app.homeState.pendingImages.single { it.id != "image" }
        assertEquals("image/jpeg", pending.mimeType)
        assertTrue(pending.uri.startsWith("data:image/jpeg;base64,"))
        assertTrue(pending.dataUrl.startsWith("data:image/jpeg;base64,"))
    }

    @Test
    fun attachImageDropsDecodedImageWhenConversationSwitchedDuringDecode() {
        val live = LiveFixture(draft())
        val dataUrl = attachablePngDataUrl()
        live.app.attachImage(dataUrl)
        // decode 尚未回到主线程：此刻模拟用户切换会话（fileAttachmentOwnerVersion 递增）。
        // 切换生效的可靠信号：ownerVersion 同步 +1（other 会话切换后 pendingImages 为空）。
        val versionBefore = live.ownerVersion()
        live.app.selectConversation("other")
        assertEquals(versionBefore + 1, live.ownerVersion())
        assertEquals(0, live.app.homeState.pendingImages.size)
        // 主线程消费 decode 结果时 fence 判定 ownerVersion 已变——附着必须被丢弃并提示。
        val expectedToast = live.context.getString(
            R.string.state_ui_conversation_switched_selected_path_not_added_5bf91e)
        val dropped = live.awaitMain(8_000) {
            live.latestToastTextOrNull() == expectedToast
        }
        assertTrue("stale decode 结果必须被 fence 丢弃（toast 5bf91e）", dropped)
        assertEquals(0, live.app.homeState.pendingImages.size)
    }


    private fun queuedImage() = QueuedMessageUi("queue-original", "queued question",
        listOf(PendingImageUi("queued-image", "content://fixture/queued", "data:image/png;base64,AQ==", "image/png")), emptyList())

    private fun modelConfig(vision: Boolean?) = AgentModelClient.ModelConfig(
        providerId = "provider", modelEntryId = "m1", baseUrl = "http://127.0.0.1:1/v1", apiKey = "fixture",
        model = "wire-m1", systemPrompt = "fixture", visionSupport = vision,
    )

    private fun fixture(chat: AgentChatHomeUiState, selected: String? = "c"): Fixture =
        Fixture(chat, selected).also(fixtures::add)

    private inner class Fixture(chat: AgentChatHomeUiState, selected: String?) {
        val scope = CoroutineScope(SupervisorJob() + object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = Unit
        })
        val requestedModelIds = mutableListOf<String?>()
        val pending = mutableListOf<Continuation<AgentModelClient.ModelConfig?>>()
        var foregroundRequests = 0
        var bindRequests = 0
        val context = object : ContextWrapper(application) {
            override fun getApplicationContext(): Context = this
            override fun startForegroundService(service: Intent): ComponentName {
                foregroundRequests++
                scope.cancel()
                return requireNotNull(service.component)
            }
            override fun stopService(service: Intent): Boolean = true
            override fun bindService(service: Intent, connection: ServiceConnection, flags: Int): Boolean {
                bindRequests++
                return false
            }
        }
        val app = AgentAppState(context, scope,
            initialConversations = AgentConversationStore.Snapshot(selectedConversationId = selected,
                conversationsById = if (selected == null) emptyMap() else mapOf("c" to chat,
                    "other" to AgentChatHomeUiState(
                        messages = emptyList(), input = "other draft", isStreaming = false,
                        thinkingEnabled = false, modelId = "m2",
                    )),
                titles = emptyMap(), updatedAt = emptyMap()),
            observeRuntimeOnStart = false,
            runtimeConfigResolver = { modelId ->
                requestedModelIds += modelId
                suspendCoroutine { pending += it }
            },
        )

        init {
            if (selected == null) {
                @Suppress("UNCHECKED_CAST")
                val state = field("homeState\$delegate").get(app) as androidx.compose.runtime.MutableState<AgentChatHomeUiState>
                state.value = chat
            }
            field("providers").set(app, listOf(CustomProviderSetting("provider", "fixture", "http://127.0.0.1:1/v1",
                models = listOf(Model("m1", "wire-m1", "first", visionOverride = true),
                    Model("m2", "wire-m2", "second", visionOverride = true)))))
            field("defaultProviderId").set(app, "provider")
            field("defaultModelId").set(app, "m1")
            invoke(app, "refreshConversationModel", emptyArray())
            val key = selected ?: AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY
            AgentInputDrafts.set(key, app.homeState.input)
        }

        fun reply(config: AgentModelClient.ModelConfig?, index: Int = pending.lastIndex) {
            pending[index].resume(config)
        }
    }

    private fun assertNoRun(fixture: Fixture) {
        assertTrue(runOwners(fixture.app).isEmpty())
        assertEquals(0, fixture.foregroundRequests)
    }

    @Suppress("UNCHECKED_CAST")
    private fun runOwners(app: AgentAppState): MutableMap<String, String> =
        field("runConversationIds").get(app) as MutableMap<String, String>

    @Suppress("UNCHECKED_CAST")
    private fun conversationStates(app: AgentAppState): Map<String, AgentChatHomeUiState> =
        field("conversationsById").get(app) as Map<String, AgentChatHomeUiState>

    private fun field(name: String) = AgentAppState::class.java.getDeclaredField(name).apply { isAccessible = true }

    private fun invoke(app: AgentAppState, name: String, types: Array<Class<*>>, vararg arguments: Any?) =
        AgentAppState::class.java.getDeclaredMethod(name, *types).apply { isAccessible = true }.invoke(app, *arguments)
}
