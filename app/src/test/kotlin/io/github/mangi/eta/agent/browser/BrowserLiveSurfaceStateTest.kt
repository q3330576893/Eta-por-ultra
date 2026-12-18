package io.github.mangi.eta.agent.browser

import io.github.mangi.eta.agent.browser.BrowserLiveEvent.ActionFinished
import io.github.mangi.eta.agent.browser.BrowserLiveEvent.ActionStarted
import io.github.mangi.eta.agent.browser.BrowserLiveEvent.CaptureFailed
import io.github.mangi.eta.agent.browser.BrowserLiveEvent.Closed
import io.github.mangi.eta.agent.browser.BrowserLiveEvent.FrameCaptured
import io.github.mangi.eta.agent.browser.BrowserLiveEvent.NavigationStarted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 纯 JVM (JUnit4) 测试：实时画面状态机不依赖 Robolectric / Android / 协程调度器。
 *
 * 时间戳一律由事件带入，reducer 不读系统时钟，所以每个断言都是确定性的。
 */
class BrowserLiveSurfaceStateTest {

    @Test
    fun `idle starts from a zeroed surface with the fallback title`() {
        val state = BrowserLiveSurfaceState.idle()

        assertEquals(BrowserLivePhase.IDLE, state.phase)
        assertEquals("浏览器", state.title)
        assertEquals("", state.url)
        assertNull(state.lastAction)
        assertNull(state.lastError)
        assertEquals(0L, state.frameCount)
        assertEquals(0L, state.updatedAtEpochMs)
        assertEquals("浏览器", state.displayTitle)
        assertFalse(state.hasPage)
    }

    @Test
    fun `navigation replaces the url and enters NAVIGATING`() {
        val navigated = reduce(
            BrowserLiveSurfaceState.idle(),
            NavigationStarted(" https://example.com/docs "),
        )

        assertEquals(BrowserLivePhase.NAVIGATING, navigated.phase)
        // 两端空白被裁掉，剩下的是原样地址。
        assertEquals("https://example.com/docs", navigated.url)
        assertTrue(navigated.hasPage)
        // 标题事件还没来，读侧继续给占位文案，写侧不被污染。
        assertEquals("浏览器", navigated.title)
        assertEquals("浏览器", navigated.displayTitle)
    }

    @Test
    fun `navigation keeps the previous title until the host copies a new one`() {
        val titled = BrowserLiveSurfaceState.idle().copy(title = "登录")
        val navigated = reduce(titled, NavigationStarted("https://example.com/login"))

        // 事件集里没有 TitleChanged，reducer 不猜标题；宿主用 copy(title = ...) 更新。
        assertEquals("登录", navigated.title)
        assertEquals("https://example.com/login", navigated.url)
    }

    @Test
    fun `frame captured increments the counter and refreshes the timestamp`() {
        val navigated = reduce(
            BrowserLiveSurfaceState.idle(),
            NavigationStarted("https://example.com"),
        )
        val first = reduce(navigated, FrameCaptured(byteSize = 48_000, atEpochMs = 1_000L))
        val second = reduce(first, FrameCaptured(byteSize = 52_000, atEpochMs = 1_240L))

        assertEquals(1L, first.frameCount)
        assertEquals(1_000L, first.updatedAtEpochMs)
        assertEquals(BrowserLivePhase.CAPTURING, first.phase)
        assertEquals(2L, second.frameCount)
        assertEquals(1_240L, second.updatedAtEpochMs)
        // 帧事件只动计数与时间戳，地址、标题、动作都保持原样。
        assertEquals("https://example.com", second.url)
        assertNull(second.lastAction)
    }

    @Test
    fun `empty frame is ignored so a failed encode does not count`() {
        val idle = BrowserLiveSurfaceState.idle()

        assertEquals(idle, reduce(idle, FrameCaptured(byteSize = 0, atEpochMs = 10L)))
        assertEquals(idle, reduce(idle, FrameCaptured(byteSize = -1, atEpochMs = 20L)))
    }

    @Test
    fun `frame captured never downgrades an action in flight`() {
        val acting = reduce(
            BrowserLiveSurfaceState.idle().copy(url = "https://example.com"),
            ActionStarted("click"),
        )
        val framed = reduce(acting, FrameCaptured(byteSize = 4_096, atEpochMs = 2_000L))

        // 动作进行中照样会出帧，但阶段不能被帧回调打回“正在抓帧”。
        assertEquals(BrowserLivePhase.ACTING, framed.phase)
        assertEquals(1L, framed.frameCount)
        assertEquals(2_000L, framed.updatedAtEpochMs)
    }

    @Test
    fun `action started records the action name and clears the previous error`() {
        val state = BrowserLiveSurfaceState.idle().copy(
            url = "https://example.com",
            lastError = "上一次失败",
        )
        val acting = reduce(state, ActionStarted(" click "))

        assertEquals(BrowserLivePhase.ACTING, acting.phase)
        assertEquals("click", acting.lastAction)
        assertNull(acting.lastError)
        assertEquals("https://example.com", acting.url)
    }

    @Test
    fun `wait_for_selector parks the surface in WAITING`() {
        val waiting = reduce(BrowserLiveSurfaceState.idle(), ActionStarted(" wait_for_selector "))
        val framed = reduce(waiting, FrameCaptured(byteSize = 1_024, atEpochMs = 700L))

        assertEquals(BrowserLivePhase.WAITING, waiting.phase)
        assertEquals("wait_for_selector", waiting.lastAction)
        // 等待条件时出的帧同样不改变阶段。
        assertEquals(BrowserLivePhase.WAITING, framed.phase)
    }

    @Test
    fun `successful action finishes back to IDLE and clears the error`() {
        val acting = reduce(BrowserLiveSurfaceState.idle(), ActionStarted("snapshot"))
        val done = reduce(acting, ActionFinished("snapshot", failed = false))

        assertEquals(BrowserLivePhase.IDLE, done.phase)
        assertEquals("snapshot", done.lastAction)
        assertNull(done.lastError)
        assertEquals(0L, done.frameCount)
    }

    @Test
    fun `failed action finishes in FAILED and keeps the message`() {
        val acting = reduce(
            BrowserLiveSurfaceState.idle().copy(url = "https://example.com"),
            ActionStarted("click"),
        )
        val failed = reduce(
            acting,
            ActionFinished("click", failed = true, message = "目标网页元素不可见或被其他内容遮挡"),
        )

        assertEquals(BrowserLivePhase.FAILED, failed.phase)
        assertEquals("click", failed.lastAction)
        assertEquals("目标网页元素不可见或被其他内容遮挡", failed.lastError)
        // 失败不改地址，也不会把上一次的帧数清掉。
        assertEquals("https://example.com", failed.url)
        assertEquals(0L, failed.frameCount)
    }

    @Test
    fun `failed action without a message keeps the error slot empty`() {
        // 也顺带证明 reducer 不校验 ActionStarted/ActionFinished 配对：
        // 被 interrupt 打断的动作可能只有结束事件，严格配对会把界面卡在 ACTING。
        val failed = reduce(
            BrowserLiveSurfaceState.idle(),
            ActionFinished("click", failed = true, message = "   "),
        )

        assertEquals(BrowserLivePhase.FAILED, failed.phase)
        assertNull(failed.lastError)
    }

    @Test
    fun `capture failure fails the surface without touching the frame counter`() {
        val capturing = reduce(
            reduce(
                BrowserLiveSurfaceState.idle(),
                NavigationStarted("https://example.com"),
            ),
            FrameCaptured(byteSize = 48_000, atEpochMs = 1_000L),
        )
        val failed = reduce(capturing, CaptureFailed("画面编码失败"))

        assertEquals(BrowserLivePhase.FAILED, failed.phase)
        assertEquals("画面编码失败", failed.lastError)
        assertEquals(1L, failed.frameCount)
        // 抓帧失败不带时间戳，最后更新时间保持上一帧的时刻。
        assertEquals(1_000L, failed.updatedAtEpochMs)
        assertEquals("https://example.com", failed.url)
        assertNull(failed.lastAction)
    }

    @Test
    fun `navigation after a failure recovers to NAVIGATING`() {
        val failed = reduce(
            reduce(
                BrowserLiveSurfaceState.idle().copy(url = "https://example.com/a"),
                ActionStarted("click"),
            ),
            ActionFinished("click", failed = true, message = "网页响应超时"),
        )
        val recovered = reduce(failed, NavigationStarted("https://example.com/next"))

        assertEquals(BrowserLivePhase.NAVIGATING, recovered.phase)
        assertEquals("https://example.com/next", recovered.url)
        assertNull(recovered.lastError)
        // 动作名留着，方便回看“失败前在做什么”。
        assertEquals("click", recovered.lastAction)
    }

    @Test
    fun `closed resets every field to idle`() {
        val busy = reduce(
            reduce(
                reduce(
                    BrowserLiveSurfaceState.idle(),
                    NavigationStarted("https://example.com"),
                ),
                FrameCaptured(byteSize = 4_096, atEpochMs = 2_000L),
            ).copy(title = "首页", lastAction = "snapshot"),
            ActionFinished("snapshot", failed = true, message = "网页响应超时"),
        )
        assertEquals(BrowserLivePhase.FAILED, busy.phase)

        val closed = reduce(busy, Closed)

        assertEquals(BrowserLiveSurfaceState.idle(), closed)
        assertEquals(0L, closed.frameCount)
        assertEquals(0L, closed.updatedAtEpochMs)
        assertEquals("", closed.url)
        assertNull(closed.lastAction)
        assertNull(closed.lastError)
    }

    @Test
    fun `summarize keeps phase and frames and only appends filled slots`() {
        assertEquals("IDLE · frames=0", BrowserLiveTelemetry.summarize(BrowserLiveSurfaceState.idle()))

        val acting = reduce(BrowserLiveSurfaceState.idle(), ActionStarted("snapshot"))
        assertEquals(
            "ACTING · frames=0 · action=snapshot",
            BrowserLiveTelemetry.summarize(acting),
        )

        val failed = reduce(acting, ActionFinished("snapshot", failed = true, message = "网页响应超时"))
        assertEquals(
            "FAILED · frames=0 · action=snapshot · error=网页响应超时",
            BrowserLiveTelemetry.summarize(failed),
        )

        val capturing = reduce(
            reduce(
                BrowserLiveSurfaceState.idle(),
                NavigationStarted("https://example.com"),
            ),
            FrameCaptured(byteSize = 12_345, atEpochMs = 5_000L),
        )
        assertEquals("CAPTURING · frames=1", BrowserLiveTelemetry.summarize(capturing))

        // 空白槽位不占位，不会出现 action=null / error= 这类噪声。
        val blank = BrowserLiveSurfaceState.idle().copy(lastAction = "  ", lastError = " ")
        assertEquals("IDLE · frames=0", BrowserLiveTelemetry.summarize(blank))
    }

    @Test
    fun `blank title falls back to the placeholder`() {
        val blank = BrowserLiveSurfaceState.idle().copy(title = "   ")

        assertEquals("浏览器", blank.displayTitle)
        // 兜底只在读侧，原始字段保持上游原值。
        assertEquals("   ", blank.title)
        assertEquals(
            "订单详情",
            BrowserLiveSurfaceState.idle().copy(title = " 订单详情 ").displayTitle,
        )
    }

    private fun reduce(
        state: BrowserLiveSurfaceState,
        event: BrowserLiveEvent,
    ): BrowserLiveSurfaceState = BrowserLiveSurfaceReducer.reduce(state, event)
}
