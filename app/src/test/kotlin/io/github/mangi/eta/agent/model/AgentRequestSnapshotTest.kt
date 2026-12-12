package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 请求快照的体积回归。
 *
 * 以前每份快照都把 system 全文和全部工具描述整份复制一遍（约 200KB × 保留份数），
 * 而且统计消息长度时会把带截图的消息整段 base64 拼成字符串，只为取一个长度。
 */
class AgentRequestSnapshotTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun sharedPromptTextIsDetachedAndMergedBackWithoutChangingShape() {
        val description = "工具说明。".repeat(8_000)
        val summary = AgentRequestSnapshot.summarize(request(systemText = "系统提示", toolDescription = description))

        val systemText = summary.getJSONArray("system").getJSONObject(0).getString("text")
        assertEquals("系统提示", systemText)
        assertEquals(description, summary.getJSONArray("tools").getJSONObject(0).getString("description"))
        val fullSize = summary.toString().length

        val payload = AgentRequestSnapshot.detachPayload(summary)

        assertNotNull(payload)
        val bundleName = summary.getString("bundle")
        assertTrue("共用文件名必须是固定格式：$bundleName", Regex("^bundle-[0-9a-f]{1,32}\\.json$").matches(bundleName))
        assertFalse("快照里不再放大段正文", summary.has("system"))
        assertFalse(summary.has("tools"))
        assertTrue(
            "快照本身应远小于整份正文：${summary.toString().length} vs $fullSize",
            summary.toString().length < fullSize / 20,
        )
        // 计数仍留在快照里，列表页不用读正文就能显示摘要。
        assertEquals(1, summary.getJSONObject("counts").getInt("tools"))
        assertEquals(description.length, summary.getJSONObject("counts").getInt("tools_chars"))

        val merged = AgentRequestSnapshot.attachPayload(summary, payload)
        assertEquals("系统提示", merged.getJSONArray("system").getJSONObject(0).getString("text"))
        assertEquals(description, merged.getJSONArray("tools").getJSONObject(0).getString("description"))
    }

    @Test
    fun readMergesTheSharedFileAndDegradesWhenItIsMissing() {
        val dir = folder.newFolder("prompt-snapshots")
        val summary = AgentRequestSnapshot.summarize(request(systemText = "系统提示", toolDescription = "说明"))
        val payload = AgentRequestSnapshot.detachPayload(summary)!!
        val snapshotFile = folder.newFile("prompt-snapshots/snapshot-1.json")
        snapshotFile.writeText(summary.toString())
        val bundleFile = folder.newFile("prompt-snapshots/${summary.getString("bundle")}")
        bundleFile.writeText(payload.toString())

        val merged = AgentRequestSnapshot.read(snapshotFile)!!
        assertEquals("系统提示", merged.getJSONArray("system").getJSONObject(0).getString("text"))
        assertEquals("说明", merged.getJSONArray("tools").getJSONObject(0).getString("description"))

        // 共用正文丢了：至少还能读到计数，不能整份快照打不开。
        assertTrue(bundleFile.delete())
        val degraded = AgentRequestSnapshot.read(snapshotFile)!!
        assertEquals(1, degraded.getJSONObject("counts").getInt("system"))
        assertNull(degraded.optJSONArray("system"))
    }

    @Test
    fun oldSnapshotsWithoutSharedFileStillReadAsBefore() {
        folder.newFolder("prompt-snapshots")
        val legacy = folder.newFile("prompt-snapshots/snapshot-0.json")
        legacy.writeText(
            JSONObject().put("at", 1L).put("system", JSONArray().put(JSONObject().put("text", "旧版"))).toString(),
        )
        val json = AgentRequestSnapshot.read(legacy)!!
        assertEquals("旧版", json.getJSONArray("system").getJSONObject(0).getString("text"))
    }

    @Test
    fun bundleNameFromASnapshotCannotPointOutsideTheSnapshotDirectory() {
        // 快照文件可能来自还原的备份：里面的文件名不能被当成路径用。
        val dir = folder.newFolder("escape")
        val outside = folder.newFile("secret.json")
        outside.writeText(JSONObject().put("system", JSONArray().put(JSONObject().put("text", "越界"))).toString())
        val snapshot = folder.newFile("escape/snapshot-2.json")
        snapshot.writeText(
            JSONObject().put("at", 2L).put("bundle", "../secret.json")
                .put("counts", JSONObject().put("system", 1)).toString(),
        )
        val json = AgentRequestSnapshot.read(snapshot)!!
        assertNull(json.optJSONArray("system"))
    }

    @Test
    fun snapshotWithoutPromptOrToolsKeepsEverythingInline() {
        // 纯聊天、没有工具的请求本来就没多少内容，不必再拆出一个共用文件。
        val summary = AgentRequestSnapshot.summarize(
            ProviderRequest(
                config(),
                JSONArray().put(JSONObject().put("role", "user").put("content", "你好")),
                JSONArray(),
                purpose = ProviderRequestPurpose.REPLY_REWRITE,
            ),
        )
        assertNull(AgentRequestSnapshot.detachPayload(summary))
        assertFalse(summary.has("bundle"))
        assertEquals(1, summary.getJSONObject("counts").getInt("messages"))
    }

    @Test
    fun imageMessagesAreMeasuredWithoutSerialisingTheImageBytes() {
        val image = JSONObject().put("type", "image_url")
            .put("image_url", JSONObject().put("url", "data:image/png;base64," + "A".repeat(200_000)))
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", "看这张图")).put(image)
        val summary = AgentRequestSnapshot.summarize(
            ProviderRequest(
                config(),
                JSONArray().put(JSONObject().put("role", "user").put("content", content)),
                JSONArray(),
            ),
        )
        // 只算文字：图片的 20 万个 base64 字符不应被算进消息长度。
        assertEquals(4, summary.getJSONArray("messages").getJSONObject(0).getInt("chars"))
    }

    private fun request(systemText: String, toolDescription: String) = ProviderRequest(
        config(),
        JSONArray()
            .put(JSONObject().put("role", "system").put("content", systemText))
            .put(JSONObject().put("role", "user").put("content", "任务")),
        JSONArray().put(
            JSONObject().put("type", "function").put(
                "function",
                JSONObject().put("name", "read_file").put("description", toolDescription),
            ),
        ),
    )

    private fun config() = AgentModelClient.ModelConfig(
        baseUrl = "https://example.invalid",
        apiKey = "test-key",
        model = "test-model",
        systemPrompt = "",
    )
}
