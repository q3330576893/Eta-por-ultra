package io.github.mangi.eta.agent.mcp.server

import android.content.Context
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 外部 MCP 会话复用本地工具执行链路时，已有的敏感操作确认与无障碍保护仍然生效：
 * - 高危终端命令先被决策拦截器拦下，返回 NEED_CONFIRM，不执行注入；
 * - 无障碍不可用时返回 ACCESSIBILITY_* 拒绝码，不会静默成功。
 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [33, 34], application = android.app.Application::class)
class McpExternalSessionGuardTest {

    @Before
    fun setUp() {
        // 生产环境由 EtaApp.onCreate 完成初始化；测试里同样先初始化设置仓库，
        // 否则界面工具读取设置会直接抛异常。
        SettingsDataStore.init(RuntimeEnvironment.getApplication())
    }

    private fun newSession() =
        McpExternalSession(RuntimeEnvironment.getApplication() as Context, allowRoot = { false })

    @Test
    fun destructiveTerminalCommandIsBlockedWithNeedConfirm() {
        val session = newSession()
        try {
            val result = session.execute("terminal", JSONObject().put("command", "rm -rf /"))
            val payload = JSONObject(result.content)
            assertEquals("NEED_CONFIRM", payload.getString("code"))
            assertTrue(payload.optBoolean("ok", false) == false)
        } finally {
            session.close()
        }
    }

    @Test
    fun guiToolWithoutAccessibilityIsRejectedNotSilentlySucceeding() {
        val session = newSession()
        try {
            val result = session.execute("tap", JSONObject().put("x", 100).put("y", 200))
            val payload = JSONObject(result.content)
            assertEquals("ACCESSIBILITY_UNAVAILABLE", payload.getString("code"))
            assertTrue(payload.optBoolean("ok", false) == false)
        } finally {
            session.close()
        }
    }
}
