package io.github.mangi.eta.agent.voice

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableState
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.runtime.AgentExternalArchivePayload
import io.github.mangi.eta.agent.runtime.AgentRuntimeWire
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.model.AgentMessageUi
import java.util.concurrent.ExecutorService
import kotlinx.coroutines.CancellationException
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
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Exercises the service's real result commit, pointer cleanup and cached-result reattach path. */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class EtaAssistantOverlayResultTest {
    private val runId = "overlay-result-run"
    private val conversationKey = "overlay-original-conversation"
    private val prompt = "original prompt retained across service recreation"
    private val owner = AgentExternalArchivePayload(
        userText = prompt,
        conversationKey = conversationKey,
        title = "original handoff title",
    ).toJson()
    private val reference = AgentRuntimeWire.RunResult(runId, false, "", contextSnapshotRef = runId)
    private val full = AgentRuntimeWire.RunResult(
        runId, true, "complete result",
        transcript = listOf(AgentModelClient.ConversationMessage("assistant", "complete result")),
    )
    private val services = mutableListOf<EtaAssistantOverlayService>()
    private lateinit var preferences: SharedPreferences

    @Before
    fun seedOriginalPointer() {
        ReflectionHelpers.setStaticField(EtaAssistantOverlayService::class.java, "activeService", null)
        ReflectionHelpers.setStaticField(EtaAssistantOverlayService::class.java, "retainedPresentation", null)
        preferences = RuntimeEnvironment.getApplication()
            .getSharedPreferences("eta_assistant_entry", Context.MODE_PRIVATE)
        assertTrue(preferences.edit().putString("run_id", runId)
            .putString("run_owner", owner).putString("conversation_key", conversationKey).commit())
    }

    @After
    fun releaseTestServices() {
        services.forEach { service ->
            ReflectionHelpers.getField<CoroutineScope>(service, "scope").cancel()
            ReflectionHelpers.getField<ExecutorService>(service, "cancellationExecutor").shutdownNow()
        }
        ReflectionHelpers.setStaticField(EtaAssistantOverlayService::class.java, "activeService", null)
        ReflectionHelpers.setStaticField(EtaAssistantOverlayService::class.java, "retainedPresentation", null)
    }

    @Test
    fun refOnlyAndWrongRunKeepRealPointerAndOutboxAcrossRecreation() = runBlocking {
        val service = restoreService()
        var acknowledgements = 0
        var outbox = true
        for (unresolved in listOf(null, reference, full.copy(runId = "other-run"))) {
            service.resultConsumer = EtaOverlayResultConsumer(
                resolve = { expectedRun, expectedOwner ->
                    assertEquals(runId, expectedRun)
                    assertEquals(owner, expectedOwner)
                    unresolved
                },
                acknowledge = { acknowledgements++; outbox = false; true },
            )
            service.consumeRunResult(runId, reference)
            assertPending(service)
            assertNull(committedResult(service))
            assertTrue(state(service).messages.filterIsInstance<AgentMessageUi>().isEmpty())
            assertEquals(0, acknowledgements)
            assertTrue(outbox)
        }
        // Discard in-process retention: the real persisted pointer must be enough to retry.
        ReflectionHelpers.setStaticField(EtaAssistantOverlayService::class.java, "retainedPresentation", null)
        val recreated = restoreService()
        assertPending(recreated)
        recreated.resultConsumer = EtaOverlayResultConsumer(
            resolve = { expectedRun, expectedOwner ->
                assertEquals(runId, expectedRun)
                assertEquals(owner, expectedOwner)
                full
            },
            acknowledge = {
                assertCommittedBeforeAck(recreated)
                acknowledgements++
                outbox = false
                true
            },
        )
        recreated.consumeRunResult(runId, null)
        assertFinished(recreated)
        assertEquals(1, acknowledgements)
        assertFalse(outbox)
    }

    @Test
    fun restoreExceptionRetainsOwnerUntilSuccessfulRetry() = runBlocking {
        val service = restoreService()
        var restores = 0
        var acknowledgements = 0
        service.resultConsumer = EtaOverlayResultConsumer(
            resolve = { expectedRun, expectedOwner ->
                assertEquals(runId, expectedRun)
                assertEquals(owner, expectedOwner)
                if (++restores == 1) error("result read fixture failed")
                full
            },
            acknowledge = { assertCommittedBeforeAck(service); acknowledgements++; true },
        )
        service.consumeRunResult(runId, reference)
        assertPending(service)
        assertNull(committedResult(service))
        assertEquals(0, acknowledgements)
        service.consumeRunResult(runId, reference)
        assertFinished(service)
        assertEquals(2, restores)
        assertEquals(1, acknowledgements)
    }

    @Test
    fun directFullResultCommitsBeforeOnlyAckAndIgnoresDuplicateCompletion() = runBlocking {
        val service = restoreService()
        var acknowledgements = 0
        service.resultConsumer = EtaOverlayResultConsumer(
            resolve = { _, _ -> error("complete result must not resolve a reference") },
            acknowledge = { assertCommittedBeforeAck(service); acknowledgements++; true },
        )
        service.consumeRunResult(runId, full)
        val deliveredHistory = history(service)
        assertFinished(service)
        service.consumeRunResult(runId, full)
        assertEquals(1, acknowledgements)
        assertEquals(deliveredHistory, history(service))
    }

    @Test
    fun failedAckReattachesCommittedResultWithoutDuplicatingHistory() = runBlocking {
        val service = restoreService()
        var acknowledgements = 0
        service.resultConsumer = EtaOverlayResultConsumer(
            resolve = { _, _ -> full },
            acknowledge = { assertCommittedBeforeAck(service); acknowledgements++; false },
        )
        service.consumeRunResult(runId, reference)
        assertPending(service)
        assertEquals(full, committedResult(service))
        val deliveredHistory = history(service)
        val recreated = restoreService()
        assertEquals(full, committedResult(recreated))
        recreated.resultConsumer = EtaOverlayResultConsumer(
            resolve = { _, _ -> error("reattach must use the already committed full result") },
            acknowledge = { assertCommittedBeforeAck(recreated); acknowledgements++; true },
        )
        ReflectionHelpers.callInstanceMethod<Unit>(recreated, "reattachRun", ClassParameter.from(String::class.java, runId))
        assertFinished(recreated)
        assertEquals(2, acknowledgements)
        assertEquals(deliveredHistory, history(recreated))
        assertEquals(1, state(recreated).messages.filterIsInstance<AgentMessageUi>().count { it.content == full.content })
    }

    @Test
    fun presentationCommitFailureKeepsPointerAndOutboxUntilCachedRetry() = runBlocking {
        val service = restoreService()
        var acknowledgements = 0
        var outbox = true
        // Fail the actual service commit, rather than substituting a helper commit callback.
        val failingPreferences = object : SharedPreferences by preferences {
            override fun edit(): SharedPreferences.Editor = error("presentation write fixture failed")
        }
        ReflectionHelpers.setField(service, "entryPreferences\$delegate", lazy { failingPreferences })
        service.resultConsumer = EtaOverlayResultConsumer(
            resolve = { _, _ -> full },
            acknowledge = { assertCommittedBeforeAck(service); acknowledgements++; outbox = false; true },
        )
        service.consumeRunResult(runId, reference)
        assertPending(service)
        assertEquals(full, committedResult(service))
        val deliveredHistory = history(service)
        assertEquals(0, acknowledgements)
        assertTrue(outbox)
        ReflectionHelpers.setField(service, "entryPreferences\$delegate", lazy { preferences })
        ReflectionHelpers.callInstanceMethod<Unit>(service, "reattachRun", ClassParameter.from(String::class.java, runId))
        assertFinished(service)
        assertEquals(1, acknowledgements)
        assertFalse(outbox)
        assertEquals(deliveredHistory, history(service))
    }

    @Test
    fun cancelledRestorePropagatesAndLeavesRealPointerForRetry() = runBlocking {
        val service = restoreService()
        var acknowledgements = 0
        service.resultConsumer = EtaOverlayResultConsumer(
            resolve = { _, _ -> throw CancellationException("observer detached") },
            acknowledge = { acknowledgements++; true },
        )
        try {
            service.consumeRunResult(runId, reference)
            fail("observer cancellation must propagate")
        } catch (_: CancellationException) {
            // The service must keep the original pointer; cancellation is not a completed result.
        }
        assertPending(service)
        assertNull(committedResult(service))
        assertEquals(0, acknowledgements)
    }

    @Test
    fun replacedServiceDoesNotCommitOrAckItsLateResolvedResult() = runBlocking {
        val original = restoreService()
        var acknowledgements = 0
        var replacement: EtaAssistantOverlayService? = null
        original.resultConsumer = EtaOverlayResultConsumer(
            resolve = { _, _ -> replacement = restoreService(); full },
            acknowledge = { acknowledgements++; true },
        )
        original.consumeRunResult(runId, reference)
        assertPending(checkNotNull(replacement))
        assertNull(committedResult(original))
        assertNull(committedResult(checkNotNull(replacement)))
        assertEquals(0, acknowledgements)
    }

    private fun restoreService(): EtaAssistantOverlayService {
        // Build/attach the real Android service without starting unrelated microphone/window work.
        // Only the transport callbacks are fixtures; consumeRunResult and reattachRun are production.
        val service = Robolectric.buildService(EtaAssistantOverlayService::class.java).get()
        services += service
        ReflectionHelpers.getField<CoroutineScope>(service, "scope").cancel()
        ReflectionHelpers.setField(service, "scope", CoroutineScope(SupervisorJob() + Dispatchers.Unconfined))
        ReflectionHelpers.setStaticField(EtaAssistantOverlayService::class.java, "activeService", service)
        ReflectionHelpers.callInstanceMethod<Unit>(service, "restorePresentation")
        return service
    }

    private fun assertPending(service: EtaAssistantOverlayService) {
        assertEquals(runId, ReflectionHelpers.getField<EtaOverlayRunOwnership>(service, "runOwnership").runId)
        assertEquals(runId, preferences.getString("run_id", null))
        assertEquals(owner, preferences.getString("run_owner", null))
        assertEquals(conversationKey, preferences.getString("conversation_key", null))
        assertEquals(owner, ReflectionHelpers.getField<String?>(service, "activeRunOwnerPayload"))
    }

    private fun assertCommittedBeforeAck(service: EtaAssistantOverlayService) {
        assertPending(service)
        assertEquals(full, committedResult(service))
        assertEquals(EtaVoicePhase.READY, state(service).phase)
        assertEquals(listOf(full.content), state(service).messages.filterIsInstance<AgentMessageUi>().map { it.content })
        assertEquals(listOf(AgentModelClient.buildUserHistoryMessage(prompt, emptyList())) + full.transcript, history(service))
        assertTrue(ReflectionHelpers.getStaticField<Any?>(EtaAssistantOverlayService::class.java, "retainedPresentation") != null)
    }

    private fun assertFinished(service: EtaAssistantOverlayService) {
        assertNull(ReflectionHelpers.getField<EtaOverlayRunOwnership>(service, "runOwnership").runId)
        assertNull(preferences.getString("run_id", null))
        assertNull(preferences.getString("run_owner", null))
        assertNull(preferences.getString("conversation_key", null))
        assertEquals(EtaVoicePhase.READY, state(service).phase)
        assertEquals(listOf(full.content), state(service).messages.filterIsInstance<AgentMessageUi>().map { it.content })
    }

    private fun committedResult(service: EtaAssistantOverlayService): AgentRuntimeWire.RunResult? =
        ReflectionHelpers.getField(service, "committedRunResult")

    private fun history(service: EtaAssistantOverlayService): List<AgentModelClient.ConversationMessage> =
        ReflectionHelpers.getField(service, "conversationHistory")

    private fun state(service: EtaAssistantOverlayService): EtaVoiceUiState =
        ReflectionHelpers.getField<MutableState<EtaVoiceUiState>>(service, "uiState\$delegate").value
}
