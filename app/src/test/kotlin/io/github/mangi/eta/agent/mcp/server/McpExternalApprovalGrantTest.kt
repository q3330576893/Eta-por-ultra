package io.github.mangi.eta.agent.mcp.server

import android.app.Application
import io.github.mangi.eta.agent.display.dashboard.AgentConfirmGuard
import io.github.mangi.eta.agent.display.dashboard.PromptOptionId
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.json.JSONObject
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 外部 MCP 会话触发的审批不写入全局宽限：批准之后，后续同类外部调用仍需在 MCP 确认通知上确认，
 * 不能借用本地会话之前留下的宽限记录。
 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [33, 34], application = Application::class)
class McpExternalApprovalGrantTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        AgentConfirmGuard.init(context)
        AgentConfirmGuard.clearGrants()
    }

    private fun destructiveCommand() = JSONObject().put("command", "rm -rf /")

    @Test
    fun externalApprovalDoesNotGrantGlobalGrace() {
        val externalRun = "mcp-external-test-1"
        val first = AgentConfirmGuard.inspectTool(context, "terminal", destructiveCommand(), externalRun)
        assertNotNull("外部会话的高危命令必须先拦下", first)
        val pending = AgentConfirmGuard.pendingApprovalForRun(externalRun)
        assertNotNull(pending)
        AgentConfirmGuard.resolve(context, pending!!.token, PromptOptionId.APPROVE, pending.conversationKey)

        // 批准后再次命中同一外部会话：没有写全局宽限，仍应被拦下
        val second = AgentConfirmGuard.inspectTool(context, "terminal", destructiveCommand(), externalRun)
        assertNotNull("外部会话不应借用全局宽限直接通过", second)
    }

    @Test
    fun localApprovalStillGrantsGraceWithinWindow() {
        val localRun = "local-run-1"
        val first = AgentConfirmGuard.inspectTool(context, "terminal", destructiveCommand(), localRun)
        assertNotNull(first)
        val pending = AgentConfirmGuard.pendingApprovalForRun(localRun)
        assertNotNull(pending)
        AgentConfirmGuard.resolve(context, pending!!.token, PromptOptionId.APPROVE, pending.conversationKey)

        // 本地会话在宽限期内同一主体直接放行，作为对照基线
        val second = AgentConfirmGuard.inspectTool(context, "terminal", destructiveCommand(), localRun)
        assertNull("本地会话宽限期内应直接放行", second)
    }
}
