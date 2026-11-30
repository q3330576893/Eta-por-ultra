package io.github.mangi.eta.agent.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ETA-05：语音窗「隐藏（后台继续）」与「停止」的纯逻辑契约。
 *
 * 这些用例只跑 [VoiceOverlayState.reduce]，不涉及 Service/Android 生命周期，
 * 用来固定「动作 → 期望副作用」：隐藏不取消 run、停止只取消一次、隐藏后按 runId 接回同一 run。
 */
class VoiceOverlayActionMachineTest {
    private val runId = "run-eta-05"

    @Test
    fun `hide dismisses the surface without cancelling the run`() {
        val transition = VoiceOverlayState().reduce(VoiceOverlayAction.HIDE, runId)

        assertTrue(transition.effects.contains(VoiceOverlayEffect.DismissSurface))
        assertTrue(transition.effects.contains(VoiceOverlayEffect.NotifyBackground))
        assertTrue(transition.effects.filterIsInstance<VoiceOverlayEffect.CancelRun>().isEmpty())
        assertFalse(transition.state.isPresented)
        assertTrue(transition.state.cancelledRunIds.isEmpty())
    }

    @Test
    fun `stop cancels the run exactly once`() {
        val first = VoiceOverlayState().reduce(VoiceOverlayAction.STOP, runId)
        assertEquals(listOf(runId), first.effects.filterIsInstance<VoiceOverlayEffect.CancelRun>().map { it.runId })
        assertTrue(first.state.cancelledRunIds.contains(runId))
        assertFalse(first.state.isPresented)

        val repeated = first.state.reduce(VoiceOverlayAction.STOP, runId)
        assertTrue(repeated.effects.isEmpty())
        assertEquals(first.state, repeated.state)
    }

    @Test
    fun `stop after hide cancels once and hides nothing twice`() {
        val hidden = VoiceOverlayState().reduce(VoiceOverlayAction.HIDE, runId)
        val stopped = hidden.state.reduce(VoiceOverlayAction.STOP, runId)

        assertEquals(listOf(runId), stopped.effects.filterIsInstance<VoiceOverlayEffect.CancelRun>().map { it.runId })
        assertFalse(stopped.effects.contains(VoiceOverlayEffect.DismissSurface))
        assertTrue(stopped.effects.contains(VoiceOverlayEffect.ClearBackgroundNotice))

        val again = stopped.state.reduce(VoiceOverlayAction.STOP, runId)
        assertTrue(again.effects.isEmpty())
    }

    @Test
    fun `hide after stop is idempotent and keeps the run cancelled`() {
        val stopped = VoiceOverlayState().reduce(VoiceOverlayAction.STOP, runId)

        val hiddenAgain = stopped.state.reduce(VoiceOverlayAction.HIDE, runId)

        assertTrue(hiddenAgain.effects.isEmpty())
        assertEquals(stopped.state, hiddenAgain.state)
        assertEquals(setOf(runId), hiddenAgain.state.cancelledRunIds)
    }

    @Test
    fun `repeat hide only dismisses once`() {
        val first = VoiceOverlayState().reduce(VoiceOverlayAction.HIDE, runId)
        val second = first.state.reduce(VoiceOverlayAction.HIDE, runId)

        assertTrue(first.effects.isNotEmpty())
        assertTrue(second.effects.isEmpty())
        assertEquals(first.state, second.state)
    }

    @Test
    fun `reopen restores the same run instead of starting a new one`() {
        val hidden = VoiceOverlayState().reduce(VoiceOverlayAction.HIDE, runId)
        val reopened = hidden.state.reduce(VoiceOverlayAction.REOPEN, runId)

        assertEquals(listOf(runId), reopened.effects.filterIsInstance<VoiceOverlayEffect.RestoreRun>().map { it.runId })
        assertTrue(reopened.effects.contains(VoiceOverlayEffect.PresentSurface))
        assertTrue(reopened.effects.contains(VoiceOverlayEffect.ClearBackgroundNotice))
        assertTrue(reopened.effects.filterIsInstance<VoiceOverlayEffect.CancelRun>().isEmpty())
        assertTrue(reopened.state.isPresented)
    }

    @Test
    fun `reopen while already presented has no effects`() {
        val transition = VoiceOverlayState().reduce(VoiceOverlayAction.REOPEN, runId)

        assertTrue(transition.effects.isEmpty())
        assertTrue(transition.state.isPresented)
    }

    @Test
    fun `reopen after stop does not revive the cancelled run`() {
        val stopped = VoiceOverlayState().reduce(VoiceOverlayAction.STOP, runId)
        val reopened = stopped.state.reduce(VoiceOverlayAction.REOPEN, runId)

        assertTrue(reopened.effects.contains(VoiceOverlayEffect.PresentSurface))
        assertTrue(reopened.effects.filterIsInstance<VoiceOverlayEffect.RestoreRun>().isEmpty())
        assertTrue(reopened.effects.filterIsInstance<VoiceOverlayEffect.CancelRun>().isEmpty())
        assertTrue(reopened.state.isPresented)
    }

    @Test
    fun `hide after the run finished still dismisses the window`() {
        val transition = VoiceOverlayState().reduce(VoiceOverlayAction.HIDE, runId = null)

        assertTrue(transition.effects.contains(VoiceOverlayEffect.DismissSurface))
        assertTrue(transition.effects.filterIsInstance<VoiceOverlayEffect.CancelRun>().isEmpty())
        assertFalse(transition.state.isPresented)
    }

    @Test
    fun `stop without an active run only closes the window`() {
        val transition = VoiceOverlayState().reduce(VoiceOverlayAction.STOP, runId = null)

        assertTrue(transition.effects.contains(VoiceOverlayEffect.DismissSurface))
        assertTrue(transition.effects.contains(VoiceOverlayEffect.ClearBackgroundNotice))
        assertTrue(transition.effects.filterIsInstance<VoiceOverlayEffect.CancelRun>().isEmpty())
        assertFalse(transition.state.isPresented)
    }

    @Test
    fun `stop twice without an active run is idempotent`() {
        val first = VoiceOverlayState().reduce(VoiceOverlayAction.STOP, runId = null)
        val second = first.state.reduce(VoiceOverlayAction.STOP, runId = null)

        assertTrue(second.effects.isEmpty())
    }

    @Test
    fun `run ownership still cancels the same run only once`() {
        val ownership = EtaOverlayRunOwnership()
        ownership.bind(runId)
        var calls = 0
        val first = ownership.cancelOnce(runId) { calls++ }
        val second = ownership.cancelOnce(runId) { calls++ }
        val other = ownership.cancelOnce("run-other") { calls++ }

        assertTrue(first)
        assertFalse(second)
        assertFalse(other)
        assertEquals(1, calls)
    }
}
