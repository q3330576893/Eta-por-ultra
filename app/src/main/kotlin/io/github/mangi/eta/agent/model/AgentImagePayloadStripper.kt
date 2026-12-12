package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * 请求体超限（HTTP 413）时的降级：把**本次请求副本**里的图片去掉，只发文字。
 *
 * 为什么需要它：`AgentLoop` 发送前已经按字节预算裁过观察图片，但预算是固定值，
 * 各家接口的上限不一样（有的网关整体只允许 1MB）。一旦超限，原样重试多少次结果都一样，
 * 整轮任务就直接失败。图片在请求体里占绝大部分体积，所以丢图重发是最稳的自救。
 *
 * 两条约束：
 * 1. **不改会话历史**。这里只产出一份新的消息数组给重试用，`messages` 原对象不动；
 * 2. 去掉图片的位置留一句说明，模型才知道「这次没看到图」，而不是以为工具没返回。
 */
internal object AgentImagePayloadStripper {

    /** 留给模型的说明：图片这次没发过去，需要看图就一次少要几张。 */
    const val OMITTED_NOTE =
        "[Images omitted: the request exceeded the provider size limit (HTTP 413), " +
            "so only text was sent. Ask for at most one screenshot at a time if you need to see the screen.]"

    private val IMAGE_TYPES = setOf("image_url", "input_image", "image")

    /** 请求里一共有多少个图片片段。 */
    fun imageCount(messages: JSONArray): Int {
        var count = 0
        for (index in 0 until messages.length()) {
            val parts = messages.optJSONObject(index)?.optJSONArray("content") ?: continue
            for (part in 0 until parts.length()) {
                if (isImage(parts.optJSONObject(part))) count += 1
            }
        }
        return count
    }

    /** 返回一份去掉图片的新消息数组；没有图片的消息原样复用，不做无谓拷贝。 */
    fun withoutImages(messages: JSONArray): JSONArray {
        val result = JSONArray()
        for (index in 0 until messages.length()) {
            val message = messages.optJSONObject(index)
            result.put(if (message == null) messages.opt(index) else message.withoutImages())
        }
        return result
    }

    private fun isImage(part: JSONObject?): Boolean {
        if (part == null) return false
        return part.optString("type") in IMAGE_TYPES || part.has("inline_data")
    }

    private fun JSONObject.withoutImages(): JSONObject {
        val content = optJSONArray("content") ?: return this
        if ((0 until content.length()).none { isImage(content.optJSONObject(it)) }) return this
        val stripped = JSONArray()
        for (index in 0 until content.length()) {
            val part = content.optJSONObject(index)
            if (part != null && isImage(part)) continue
            stripped.put(content.opt(index))
        }
        stripped.put(JSONObject().put("type", "text").put("text", OMITTED_NOTE))
        // 只换 content，其余字段（角色、工具调用 id、签名等）原样保留。
        return JSONObject(toString()).put("content", stripped)
    }
}
