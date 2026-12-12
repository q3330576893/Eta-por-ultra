package io.github.mangi.eta.agent.mcp.server

import android.content.Context
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * MCP 桥接的确认闸门：需要确认的分级在未拿到手机主人批准前不执行会话，
 * 直接回需要确认的结果码；会话懒加载被调用即说明闸门漏放。
 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [33, 34], application = android.app.Application::class)
class McpServerToolBridgeConfirmTest {

    private fun settings() = McpServerHostSettings(
        tiers = setOf(McpExposureTier.SYSTEM_MODIFY),
        confirmSensitive = true,
    )

    private fun newBridge(confirm: (String, String, McpExposureTier) -> McpServerConfirmation.Outcome) =
        McpServerToolBridge(
            context = RuntimeEnvironment.getApplication() as Context,
            settings = ::settings,
            session = { throw IllegalStateException("会话在确认前不得执行") },
            confirm = confirm,
            onCall = { },
        )

    @Test
    fun deniedOpenUriIsNotExecutedAndReturnsUserDenied() {
        var recordedTool: String? = null
        var recordedTier: McpExposureTier? = null
        val bridge = newBridge { _, tool, tier ->
            recordedTool = tool
            recordedTier = tier
            McpServerConfirmation.Outcome.DENIED
        }

        val result = bridge.callTool("open_uri", JSONObject().put("uri", "intent://host/path"), "test-client")
        requireNotNull(result)
        assertTrue(result.getBoolean("isError"))
        val payload = JSONObject(result.getJSONArray("content").getJSONObject(0).getString("text"))
        assertEquals("USER_DENIED", payload.getString("code"))
        assertEquals("open_uri", recordedTool)
        assertEquals(McpExposureTier.SYSTEM_MODIFY, recordedTier)
    }

    @Test
    fun unavailableConfirmationReturnsConfirmationUnavailable() {
        val bridge = newBridge { _, _, _ -> McpServerConfirmation.Outcome.UNAVAILABLE }

        val result = bridge.callTool("open_uri", JSONObject().put("uri", "intent://host/path"), "test-client")
        requireNotNull(result)
        assertTrue(result.getBoolean("isError"))
        val payload = JSONObject(result.getJSONArray("content").getJSONObject(0).getString("text"))
        assertEquals("CONFIRMATION_UNAVAILABLE", payload.getString("code"))
    }
}
