package io.github.mangi.eta.agent.mcp.server

import android.app.Application
import android.view.MotionEvent
import io.github.mangi.eta.agent.mcp.server.McpServerSelfCheck.StepKey
import io.github.mangi.eta.agent.mcp.server.McpServerSelfCheck.Verdict
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.screens.mcp.McpHostTouchGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** 服务自检：每一步的通过 / 失败 / 跳过判定；页面触摸拦截只针对无障碍注入的事件。 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class McpServerSelfCheckTest {

    private fun probes(
        enabled: Boolean = true,
        status: EtaMcpServerHost.Status = EtaMcpServerHost.Status(),
        token: String? = "unit-test-token",
        portLine: String? = "HTTP/1.1 401 Unauthorized",
        touches: Pair<Int, Int> = 3 to 0,
        lanEnabled: Boolean = false,
        lanAddresses: List<String> = listOf("192.168.1.8"),
    ) = McpServerSelfCheck.Probes(
        settings = { McpServerHostSettings(enabled = enabled, lanEnabled = lanEnabled) },
        status = { status },
        token = { token },
        tokenFailure = { if (token == null) "timeout" else null },
        lanAddresses = { lanAddresses },
        portStatusLine = { _, _, _ -> portLine },
        foregroundActive = { status.running },
        notificationsEnabled = { true },
        touches = { touches },
        events = { listOf("t=1 start ready") },
        clock = { System.nanoTime() },
    )

    private fun verdict(report: McpServerSelfCheck.Report, key: StepKey) =
        report.steps.single { it.key == key }.verdict

    @Test
    fun runningServicePassesEveryStep() {
        val report = McpServerSelfCheck.run(
            probes(status = EtaMcpServerHost.Status(running = true, port = 8790)),
        )

        assertFalse(report.failed)
        StepKey.entries.forEach { key ->
            assertEquals("$key 应通过", Verdict.PASS, verdict(report, key))
        }
        assertTrue("每一步都要带耗时", report.steps.all { it.durationMs >= 0 })
        assertEquals(listOf("t=1 start ready"), report.events)
    }

    @Test
    fun unreachableTokenAndUnexpectedPortAnswerAreProblems() {
        val report = McpServerSelfCheck.run(
            probes(
                status = EtaMcpServerHost.Status(running = true, port = 8790),
                token = null,
                portLine = "HTTP/1.1 200 OK",
            ),
        )

        assertTrue(report.failed)
        assertEquals(Verdict.FAIL, verdict(report, StepKey.TOKEN))
        assertEquals(Verdict.FAIL, verdict(report, StepKey.PORT))
        assertTrue("令牌内容不能出现在自检结果里", report.steps.none { it.detail.contains("unit-test-token") })
    }

    @Test
    fun unreachablePortIsAProblemEvenThoughTheServiceThinksItIsRunning() {
        val report = McpServerSelfCheck.run(
            probes(status = EtaMcpServerHost.Status(running = true, port = 8790), portLine = null),
        )

        assertEquals(Verdict.FAIL, verdict(report, StepKey.PORT))
    }

    @Test
    fun stoppedServiceSkipsPortProbe() {
        val report = McpServerSelfCheck.run(probes())

        assertEquals(Verdict.SKIPPED, verdict(report, StepKey.PORT))
    }

    @Test
    fun disabledServiceSkipsPortAndForegroundProbes() {
        val report = McpServerSelfCheck.run(probes(enabled = false))

        assertEquals(Verdict.PASS, verdict(report, StepKey.SETTINGS))
        assertEquals(Verdict.SKIPPED, verdict(report, StepKey.FOREGROUND))
        assertEquals(Verdict.SKIPPED, verdict(report, StepKey.PORT))
        assertFalse(report.failed)
    }

    @Test
    fun enabledButStoppedWithoutReportedFailureIsAProblem() {
        // 开关开着、服务却没在跑、也没有失败原因：这正是用户遇到的「开了却没反应」，自检必须指出来
        val report = McpServerSelfCheck.run(probes(enabled = true))

        assertEquals(Verdict.FAIL, verdict(report, StepKey.SETTINGS))
        assertEquals(Verdict.FAIL, verdict(report, StepKey.FOREGROUND))
    }

    @Test
    fun enabledAndStartingOrFailedCountsAsConsistentSettings() {
        val starting = McpServerSelfCheck.run(probes(status = EtaMcpServerHost.Status(starting = true)))
        assertEquals(Verdict.PASS, verdict(starting, StepKey.SETTINGS))

        val failed = McpServerSelfCheck.run(
            probes(status = EtaMcpServerHost.Status(error = EtaMcpServerHost.StatusError.BIND_FAILED)),
        )
        assertEquals(Verdict.PASS, verdict(failed, StepKey.SETTINGS))
    }

    @Test
    fun lanWithoutAddressAndBlockedTouchesAreProblems() {
        val blockedTouches = McpServerSelfCheck.run(probes(touches = 4 to 4))
        assertEquals(Verdict.FAIL, verdict(blockedTouches, StepKey.TOUCH))

        val noAddress = McpServerSelfCheck.run(probes(lanEnabled = true, lanAddresses = emptyList()))
        assertEquals(Verdict.FAIL, verdict(noAddress, StepKey.ADDRESS))

        val withAddress = McpServerSelfCheck.run(probes(lanEnabled = true))
        assertEquals(Verdict.PASS, verdict(withAddress, StepKey.ADDRESS))
    }

    @Test
    fun crashingProbeIsReportedAsFailureInsteadOfBreakingTheCheck() {
        val report = McpServerSelfCheck.run(
            probes().copy(lanAddresses = { throw IllegalStateException("network stack down") }),
        )

        assertEquals(Verdict.FAIL, verdict(report, StepKey.ADDRESS))
        assertTrue(report.steps.single { it.key == StepKey.ADDRESS }.detail.contains("IllegalStateException"))
        // 后面的步骤照常检查
        assertEquals(StepKey.entries.size, report.steps.size)
    }

    @Test
    fun touchGuardOnlyDropsAccessibilityInjectedEvents() {
        // 标记位判定：只有 0x800 算无障碍注入，系统手势（0x8）与污染标记（最高位）都不算
        assertTrue(McpServerTouchGuard.isAccessibilityInjected(0x800))
        assertTrue(McpServerTouchGuard.isAccessibilityInjected(0x808))
        assertFalse(McpServerTouchGuard.isAccessibilityInjected(0x8))
        assertFalse(McpServerTouchGuard.isAccessibilityInjected(0x80000000.toInt()))
        assertFalse(McpServerTouchGuard.isAccessibilityInjected(0))

        McpHostTouchGuard.screens = 1
        val finger = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_DOWN, 100f, 200f, 0)
        try {
            // Robolectric 的事件都不带隐藏的「无障碍注入」标记：手指触摸原样放行
            assertFalse("手指触摸不能被拦", McpHostTouchGuard.blocks(finger))
            // 带标记的事件走同一条登记路径，被拦下并计数，页面上能看到提示
            assertTrue(McpServerTouchGuard.record(true))
            assertEquals(2 to 1, McpServerTouchGuard.counts())
            assertEquals("被拦截次数要能让页面看到", 1, McpServerTouchGuard.blockedCount.value)
        } finally {
            McpHostTouchGuard.screens = 0
            McpServerTouchGuard.reset()
        }
    }
}
