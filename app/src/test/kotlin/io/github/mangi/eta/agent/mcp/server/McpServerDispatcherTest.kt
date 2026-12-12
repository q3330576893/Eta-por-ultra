package io.github.mangi.eta.agent.mcp.server

import io.github.mangi.eta.data.model.McpProtocolMode
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.Base64

/** JSON-RPC 分发：两代协议握手、方法路由、工具调用与头部校验。 */
class McpServerDispatcherTest {

    private class FakeBackend : McpServerBackend {
        override val instructions = "fixture instructions"

        private val tool = JSONObject()
            .put("name", "echo")
            .put("description", "echo tool")
            .put("parameters", JSONObject())

        override fun tools(): JSONArray = JSONArray().put(tool)

        override fun callTool(name: String, arguments: JSONObject, clientName: String): JSONObject? {
            if (name != "echo") return null
            return JSONObject().put(
                "content",
                JSONArray().put(JSONObject().put("type", "text").put("text", "ok")),
            )
        }
    }

    private val access = McpServerAccess(token = { "secret" }, lanEnabled = { true })
    private val dispatcher = McpServerDispatcher(FakeBackend(), access, "1.0-test")

    private fun request(
        method: String,
        path: String,
        headers: Map<String, String> = emptyMap(),
        body: String = "",
    ) = McpHttpRequest(
        method = method,
        target = path,
        headers = buildMap { put("host", "127.0.0.1"); headers.forEach { (k, v) -> put(k, v) } },
        body = body.toByteArray(Charsets.UTF_8),
        remoteAddress = InetAddress.getLoopbackAddress(),
    )

    private fun authHeaders(extra: Map<String, String> = emptyMap()) =
        buildMap {
            put("authorization", "Bearer secret")
            putAll(extra)
        }

    private fun parseBody(body: String): JSONObject =
        JSONTokener(body).nextValue() as JSONObject

    @Test
    fun unknownPathReturns404() {
        val response = dispatcher.handle(request("POST", "/other", authHeaders(), "{}"))
        assertEquals(404, response.status)
    }

    @Test
    fun nonPostMethodReturns405() {
        val response = dispatcher.handle(request("GET", "/mcp", authHeaders()))
        assertEquals(405, response.status)
    }

    @Test
    fun unauthorizedRequestIsRejected() {
        val response = dispatcher.handle(request("POST", "/mcp", body = "{}"))
        assertEquals(401, response.status)
    }

    @Test
    fun legacyInitializeIssuesSessionId() {
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put("method", "initialize")
            .put(
                "params",
                JSONObject()
                    .put("protocolVersion", "2025-03-26")
                    .put("clientInfo", JSONObject().put("name", "fixture")),
            )
            .toString()
        val response = dispatcher.handle(request("POST", "/mcp", authHeaders(), body))
        assertEquals(200, response.status)
        assertNotNull(response.headers["Mcp-Session-Id"])
        val result = parseBody(response.body).getJSONObject("result")
        assertEquals("2025-03-26", result.getString("protocolVersion"))
    }

    @Test
    fun legacyPingReturnsEmptyResult() {
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 2)
            .put("method", "ping")
            .put("params", JSONObject())
            .toString()
        val response = dispatcher.handle(request("POST", "/mcp", authHeaders(), body))
        assertEquals(200, response.status)
        // JSONObject 没有重写 equals，不能直接比对象身份；按内容断言 ping 返回空对象结果
        val result = parseBody(response.body).getJSONObject("result")
        assertEquals(0, result.length())
        assertEquals("{}", result.toString())
    }

    @Test
    fun legacyToolsListExposesBackendTools() {
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 3)
            .put("method", "tools/list")
            .put("params", JSONObject())
            .toString()
        val response = dispatcher.handle(request("POST", "/mcp", authHeaders(), body))
        assertEquals(200, response.status)
        val tools = parseBody(response.body).getJSONObject("result").getJSONArray("tools")
        assertEquals("echo", tools.getJSONObject(0).getString("name"))
    }

    @Test
    fun legacyToolCallReturnsContentAndUnknownToolFails() {
        val callBody = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 4)
            .put("method", "tools/call")
            .put("params", JSONObject().put("name", "echo").put("arguments", JSONObject()))
            .toString()
        val ok = dispatcher.handle(request("POST", "/mcp", authHeaders(), callBody))
        assertEquals(200, ok.status)
        val okResult = parseBody(ok.body).getJSONObject("result")
        assertEquals("ok", okResult.getJSONArray("content").getJSONObject(0).getString("text"))

        val badBody = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 5)
            .put("method", "tools/call")
            .put("params", JSONObject().put("name", "missing").put("arguments", JSONObject()))
            .toString()
        val bad = dispatcher.handle(request("POST", "/mcp", authHeaders(), badBody))
        assertEquals(200, bad.status)
        val error = parseBody(bad.body).getJSONObject("error")
        assertEquals(-32602, error.getInt("code"))
    }

    @Test
    fun modernRequestMissingVersionHeaderIsRejected() {
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 6)
            .put("method", "tools/list")
            .put(
                "params",
                JSONObject().put(
                    "_meta",
                    JSONObject().put(
                        "io.modelcontextprotocol/protocolVersion",
                        McpProtocolMode.LATEST,
                    ),
                ),
            )
            .toString()
        val response = dispatcher.handle(request("POST", "/mcp", authHeaders(), body))
        assertEquals(400, response.status)
    }

    @Test
    fun modernToolsListServesBackendTools() {
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 7)
            .put("method", "tools/list")
            .put(
                "params",
                JSONObject().put(
                    "_meta",
                    JSONObject()
                        .put(
                            "io.modelcontextprotocol/protocolVersion",
                            McpProtocolMode.LATEST,
                        )
                        .put(
                            "io.modelcontextprotocol/clientInfo",
                            JSONObject().put("name", "fixture"),
                        ),
                ),
            )
            .toString()
        val headers = authHeaders(
            mapOf(
                "mcp-protocol-version" to McpProtocolMode.LATEST,
                "mcp-method" to "tools/list",
            ),
        )
        val response = dispatcher.handle(request("POST", "/mcp", headers, body))
        assertEquals(200, response.status)
        val result = parseBody(response.body).getJSONObject("result")
        assertEquals("echo", result.getJSONArray("tools").getJSONObject(0).getString("name"))
        assertEquals("complete", result.getString("resultType"))
    }

    @Test
    fun base64SentinelHeaderValueIsDecoded() {
        val encoded = Base64.getEncoder().encodeToString("工具名称".toByteArray(Charsets.UTF_8))
        val decoded = McpServerDispatcher.decodeHeaderValue("=?base64?$encoded?=")
        assertEquals("工具名称", decoded)
        assertEquals("plain", McpServerDispatcher.decodeHeaderValue("plain"))
    }
}
