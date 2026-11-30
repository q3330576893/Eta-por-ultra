package io.github.mangi.eta.agent.voice

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Looper
import androidx.compose.runtime.MutableState
import androidx.lifecycle.Lifecycle
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentSupplementStatus
import io.github.mangi.eta.agent.runtime.AgentExternalArchivePayload
import io.github.mangi.eta.agent.runtime.AgentRuntimeClient
import io.github.mangi.eta.agent.runtime.AgentRuntimeWire
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.model.SpeechSettings
import io.github.mangi.eta.data.repository.SpeechSettingsRepository
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowToast
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * Drives the real ServiceController create/start/destroy lifecycle and production window teardown.
 * Only Runtime transport is a fixture: no microphone, model provider, tool side effect or device is used.
 * Pure action reduction is covered separately by VoiceOverlayActionMachineTest.
 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EtaAssistantOverlayLifecycleTest {
    private val controllers = mutableListOf<ServiceController<EtaAssistantOverlayService>>()
    private val runtime = RuntimeFixture()
    private lateinit var preferences: SharedPreferences
    private lateinit var notifications: NotificationManager
    private var nextStartId = 1
    private val runId = "voice-lifecycle-run"
    private val conversationKey = "voice-lifecycle-conversation"

    @Before
    fun prepareAndroidServiceEnvironment() {
        resetRetainedService()
        val application = RuntimeEnvironment.getApplication()
        SettingsDataStore.init(application)
        runBlocking { SpeechSettingsRepository.save(SpeechSettings(recognitionEnabled = false)) }
        preferences = application.getSharedPreferences("eta_assistant_entry", Context.MODE_PRIVATE)
        assertTrue(preferences.edit().clear().commit())
        notifications = application.getSystemService(NotificationManager::class.java)
        notifications.cancelAll()
        shadowOf(notifications).setNotificationsEnabled(true)
        ShadowSettings.setCanDrawOverlays(true)
        seedPointer(runId)
    }

    @After
    fun releaseServicesAndRuntimeObservers() {
        controllers.toList().forEach(::destroy)
        runtime.releaseAll()
        shadowOf(Looper.getMainLooper()).idle()
        notifications.cancelAll()
        preferences.edit().clear().commit()
        resetRetainedService()
    }

    @Test
    fun hideDuringModelRequestDetachesObserverAndReopensOriginalRun() {
        verifyHideAndReopen(AgentEvent.ProviderRequestStarted(round = 1))
    }

    @Test
    fun hideDuringLocalToolWaitDetachesObserverAndReopensOriginalRun() {
        verifyHideAndReopen(AgentEvent.ToolStarted(1, "local-call", "fixture_local_tool", "{}"))
    }

    @Test
    fun notificationStopAfterHideCancelsOnceAndDoesNotRestoreStoppedPointer() {
        val controller = createService()
        val service = controller.get()
        show(service)
        awaitCondition("initial run observer") { runtime.observers.size == 1 }
        hide(service)
        finishExitAnimation()
        val stopIntent = shadowOf(notice().actions.last().actionIntent).savedIntent
        command(service, stopIntent)
        command(service, stopIntent)
        awaitCondition("one Runtime cancellation") { runtime.cancellations.size == 1 }
        assertEquals(listOf(runId), runtime.cancellations.toList())
        assertNull(runPointer(service))
        assertNull(preferences.getString("run_id", null))
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
        destroy(controller)
        val recreated = createService().get()
        assertNull(runPointer(recreated))
        assertEquals(0, runtime.starts.get())
        assertEquals(1, runtime.observers.size)
    }

    @Test
    fun destroyDetachesWithoutCancelAndRunBoundNotificationReattachesAfterRecreation() {
        val controller = createService()
        val first = controller.get()
        show(first)
        awaitCondition("initial run observer") { runtime.observers.size == 1 }
        val observer = runtime.observers.single()
        destroy(controller)
        awaitCondition("destroyed observer released") { observer.closed.count == 0L }
        assertEquals(Lifecycle.State.DESTROYED, first.lifecycle.currentState)
        assertEquals(runId, preferences.getString("run_id", null))
        assertTrue(runtime.cancellations.isEmpty())
        assertFalse(ReflectionHelpers.getField<CoroutineScope>(first, "scope").coroutineContext[Job]!!.isActive)
        assertNull(ReflectionHelpers.getField<Any?>(first, "windowView"))
        val openIntent = shadowOf(notice().contentIntent).savedIntent
        // Discard memory retention too: persisted ownership is sufficient to reconnect.
        ReflectionHelpers.setStaticField(EtaAssistantOverlayService::class.java, "retainedPresentation", null)
        val recreated = createService().get()
        command(recreated, openIntent)
        awaitCondition("recreated run observer") { runtime.observers.size == 2 }
        assertEquals(runId, runtime.observers.last().runId)
        assertEquals(runId, runPointer(recreated))
        assertEquals(0, runtime.starts.get())
        assertTrue(runtime.cancellations.isEmpty())
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
    }

    @Test
    fun originalResultCompletedWhileDestroyedIsConsumedWithoutStartingAnotherRun() {
        val controller = createService()
        val service = controller.get()
        show(service)
        awaitCondition("initial observer") { runtime.observers.size == 1 }
        hide(service)
        finishExitAnimation()
        val openIntent = shadowOf(notice().contentIntent).savedIntent
        destroy(controller)
        runtime.complete(runId)
        val recreated = createService().get()
        command(recreated, openIntent)
        awaitCondition("cached original result") { runPointer(recreated) == null }
        assertEquals(listOf("fixture original result"), state(recreated).messages.filterIsInstance<AgentMessageUi>().map { it.content })
        assertEquals(1, runtime.acknowledgements.get())
        assertEquals(0, runtime.starts.get())
        assertTrue(runtime.cancellations.isEmpty())
        assertNull(preferences.getString("run_id", null))
    }

    @Test
    fun oldNotificationActionsStayBoundToOldRunAndLeaveNewRunUntouched() {
        val firstController = createService()
        val first = firstController.get()
        show(first)
        awaitCondition("first run observer") { runtime.observers.size == 1 }
        hide(first)
        finishExitAnimation()
        val oldNotice = notice()
        val oldOpen = oldNotice.contentIntent
        val oldStop = oldNotice.actions.last().actionIntent
        command(first, shadowOf(oldStop).savedIntent)
        awaitCondition("first run stopped") { runtime.cancellations.size == 1 }
        destroy(firstController)
        val secondRun = "voice-second-run"
        seedPointer(secondRun)
        val second = createService().get()
        show(second)
        awaitCondition("second run observer") { runtime.observers.size == 2 }
        hide(second)
        finishExitAnimation()
        val currentNotice = notice()
        assertNotEquals(oldOpen, currentNotice.contentIntent)
        assertEquals(runId, shadowOf(oldOpen).savedIntent.getStringExtra(EtaAssistantOverlayService.EXTRA_NOTICE_TARGET))
        assertEquals(secondRun, shadowOf(currentNotice.contentIntent).savedIntent.getStringExtra(EtaAssistantOverlayService.EXTRA_NOTICE_TARGET))
        command(second, shadowOf(oldOpen).savedIntent)
        command(second, shadowOf(oldStop).savedIntent)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(secondRun, runPointer(second))
        assertEquals(VoiceOverlaySurface.HIDDEN, ReflectionHelpers.getField<VoiceOverlayState>(second, "voiceOverlayState").surface)
        assertEquals(listOf(runId), runtime.cancellations.toList())
        assertEquals(2, runtime.observers.size)
        assertEquals(0, runtime.starts.get())
        assertEquals(currentNotice.contentIntent, notice().contentIntent)
    }

    @Test
    fun hiddenQuickJobStopCancelsLocalJobWithoutSendingRuntimeCancel() {
        preferences.edit().clear().commit()
        val service = createService().get()
        val quickJob = Job()
        ReflectionHelpers.setField(service, "quickJob", quickJob)
        show(service)
        hide(service)
        finishExitAnimation()
        command(service, shadowOf(notice().actions.last().actionIntent).savedIntent)
        command(service, Intent(EtaAssistantOverlayService.ACTION_STOP))
        assertTrue(quickJob.isCancelled)
        assertNull(ReflectionHelpers.getField<Job?>(service, "quickJob"))
        assertTrue(runtime.cancellations.isEmpty())
        assertEquals(0, runtime.starts.get())
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
    }

    @Test
    fun disabledNotificationsUseToastAndPreserveOriginalRun() {
        val service = createService().get()
        show(service)
        awaitCondition("run observer") { runtime.observers.size == 1 }
        shadowOf(notifications).setNotificationsEnabled(false)
        hide(service)
        finishExitAnimation()
        assertEquals(service.getString(io.github.mangi.eta.R.string.eta_t05_voice_hidden_toast), ShadowToast.getTextOfLatestToast())
        assertEquals(runId, runPointer(service))
        assertTrue(runtime.cancellations.isEmpty())
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
    }

    @Test
    fun hideDefersSubmissionJobDetachUntilFirstRuntimeEvent() {
        val service = createService().get()
        val pendingSubmission = Job()
        ReflectionHelpers.setField(service, "runJob", pendingSubmission)
        val observer = ReflectionHelpers.getField<Long>(service, "observerGeneration")
        hide(service)
        assertTrue(pendingSubmission.isActive)
        assertEquals(pendingSubmission, ReflectionHelpers.getField<Job?>(service, "runJob"))
        ReflectionHelpers.callInstanceMethod<Unit>(service, "handleRuntimeEvent",
            ClassParameter.from(String::class.java, runId),
            ClassParameter.from(AgentEvent::class.java, AgentEvent.ProviderRequestStarted(1)),
            ClassParameter.from(java.lang.Long.TYPE, observer))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(pendingSubmission.isCancelled)
        assertNull(ReflectionHelpers.getField<Job?>(service, "runJob"))
        assertEquals(runId, runPointer(service))
        assertTrue(runtime.cancellations.isEmpty())
    }

    @Test
    fun supplementReceiptUpdatesNeverAppendAppliedOrDuplicateUserMessages() {
        val service = createService().get()
        val received = AgentEvent.UserSupplementReceived(1, "received once", "message-1",
            AgentSupplementStatus.RECEIVED, runId)
        var projected = project(service, received, EtaVoiceUiState())
        projected = project(service, received.copy(index = 2), projected)
        AgentSupplementStatus.entries.filter { it != AgentSupplementStatus.RECEIVED }.forEach { status ->
            projected = project(service, received.copy(messageId = "other-message", status = status), projected)
        }
        projected = project(service, received.copy(messageId = "wrong-run-message", runId = "other-run"), projected)
        assertEquals(listOf("received once"), projected.messages.filterIsInstance<UserMessageUi>().map { it.content })
    }

    private fun project(service: EtaAssistantOverlayService, event: AgentEvent, state: EtaVoiceUiState): EtaVoiceUiState =
        ReflectionHelpers.callInstanceMethod(service, "projectRuntimeEvent",
            ClassParameter.from(String::class.java, runId),
            ClassParameter.from(AgentEvent::class.java, event),
            ClassParameter.from(EtaVoiceUiState::class.java, state))

    private fun verifyHideAndReopen(event: AgentEvent) {
        runtime.replay = listOf(event)
        val service = createService().get()
        show(service)
        awaitCondition("initial run observer") { runtime.observers.size == 1 }
        val initialObserver = runtime.observers.single()
        val contextRefresh = Job()
        ReflectionHelpers.setField(service, "contextRefreshJob", contextRefresh)
        hide(service)
        assertTrue(contextRefresh.isCancelled)
        assertNull(ReflectionHelpers.getField<Job?>(service, "contextRefreshJob"))
        awaitCondition("hidden run observer detached") { initialObserver.closed.count == 0L }
        finishExitAnimation()
        assertNull(ReflectionHelpers.getField<Job?>(service, "runJob"))
        assertNull(ReflectionHelpers.getField<Any?>(service, "windowView"))
        assertNull(ReflectionHelpers.getField<Any?>(service, "touchRegion"))
        assertNull(ReflectionHelpers.getField<Any?>(service, "backInvokedCallback"))
        assertFalse(ReflectionHelpers.getField<Boolean>(service, "entryInputPending"))
        assertFalse(ReflectionHelpers.getField<MutableState<Boolean>>(service, "continuousActive\$delegate").value)
        assertEquals(runId, runPointer(service))
        assertEquals(runId, preferences.getString("run_id", null))
        assertTrue(runtime.cancellations.isEmpty())
        // A queued event from the detached observer must not mutate the hidden presentation.
        val hiddenState = state(service)
        initialObserver.event(AgentEvent.ProviderRequestStarted(99))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(hiddenState, state(service))
        val openIntent = shadowOf(notice().contentIntent).savedIntent
        command(service, openIntent)
        awaitCondition("same run reattached") { runtime.observers.size == 2 }
        assertEquals(listOf(runId, runId), runtime.observers.map { it.runId })
        assertNotNull(ReflectionHelpers.getField<Any?>(service, "windowView"))
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
        runtime.complete(runId)
        awaitCondition("original result consumed") { runPointer(service) == null }
        assertEquals(listOf("fixture original result"), state(service).messages.filterIsInstance<AgentMessageUi>().map { it.content })
        assertNull(preferences.getString("run_id", null))
        assertEquals(1, runtime.acknowledgements.get())
        assertEquals(0, runtime.starts.get())
        assertTrue(runtime.cancellations.isEmpty())
    }

    private fun createService(): ServiceController<EtaAssistantOverlayService> {
        val controller = Robolectric.buildService(EtaAssistantOverlayService::class.java)
        val service = controller.get()
        // Deterministic ownership work; blocking Runtime observation still runs on Dispatchers.IO.
        ReflectionHelpers.getField<CoroutineScope>(service, "scope").cancel()
        ReflectionHelpers.setField(service, "scope", CoroutineScope(SupervisorJob() + Dispatchers.Unconfined))
        service.startRuntimeRun = { _, _ -> runtime.starts.incrementAndGet(); error("Reopen must never start a new run") }
        service.attachRuntimeRun = runtime::attach
        service.cancelRuntimeRun = { runtime.cancellations += it }
        service.resultConsumer = EtaOverlayResultConsumer(
            resolve = { _, _ -> error("Fixture returns a full result, not a reference") },
            acknowledge = { runtime.acknowledgements.incrementAndGet(); true },
        )
        controllers += controller
        controller.create()
        assertEquals(Lifecycle.State.RESUMED, service.lifecycle.currentState)
        return controller
    }

    private fun destroy(controller: ServiceController<EtaAssistantOverlayService>) {
        if (!controllers.remove(controller)) return
        controller.destroy()
    }

    private fun seedPointer(id: String) {
        val owner = AgentExternalArchivePayload(userText = "fixture original prompt", conversationKey = conversationKey, title = "fixture title").toJson()
        assertTrue(preferences.edit().putString("run_id", id).putString("run_owner", owner)
            .putString("conversation_key", conversationKey).commit())
    }

    private fun show(service: EtaAssistantOverlayService) = command(service, Intent(EtaAssistantOverlayService.ACTION_SHOW))

    private fun command(service: EtaAssistantOverlayService, intent: Intent) {
        service.onStartCommand(intent, 0, nextStartId++)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun hide(service: EtaAssistantOverlayService) {
        ReflectionHelpers.callInstanceMethod<Unit>(service, "hideVoiceOverlay")
    }

    private fun finishExitAnimation() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
    }

    private fun notice(): Notification = shadowOf(notifications).allNotifications.single()

    private fun state(service: EtaAssistantOverlayService): EtaVoiceUiState =
        ReflectionHelpers.getField<MutableState<EtaVoiceUiState>>(service, "uiState\$delegate").value

    private fun runPointer(service: EtaAssistantOverlayService): String? =
        ReflectionHelpers.callInstanceMethod(service, "getActiveRunId")

    private fun awaitCondition(description: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.yield()
        }
        assertTrue(description, condition())
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun resetRetainedService() {
        ReflectionHelpers.setStaticField(EtaAssistantOverlayService::class.java, "activeService", null)
        ReflectionHelpers.setStaticField(EtaAssistantOverlayService::class.java, "retainedPresentation", null)
    }

    private class RuntimeFixture {
        val observers = CopyOnWriteArrayList<Observer>()
        val cancellations = CopyOnWriteArrayList<String>()
        val starts = AtomicInteger()
        val acknowledgements = AtomicInteger()
        var replay = emptyList<AgentEvent>()
        private val completed = ConcurrentHashMap.newKeySet<String>()

        fun attach(id: String, onReplay: ((List<AgentEvent>) -> Unit)?, onEvent: (AgentEvent) -> Unit): AgentRuntimeClient.AttachOutcome {
            val observer = Observer(id, onEvent)
            observers += observer
            try {
                onReplay?.invoke(replay)
                if (id in completed) observer.resultReady.countDown()
                observer.resultReady.await()
                return AgentRuntimeClient.AttachOutcome.Completed(AgentRuntimeWire.RunResult(
                    id, true, "fixture original result",
                    transcript = listOf(AgentModelClient.ConversationMessage("assistant", "fixture original result")),
                ))
            } finally {
                observer.closed.countDown()
            }
        }

        fun complete(id: String) {
            completed += id
            observers.filter { it.runId == id }.forEach { it.resultReady.countDown() }
        }
        fun releaseAll() { observers.forEach { it.resultReady.countDown() } }
    }

    private class Observer(val runId: String, val event: (AgentEvent) -> Unit) {
        val resultReady = CountDownLatch(1)
        val closed = CountDownLatch(1)
    }
}
