package io.github.mangi.eta.agent.model

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * 请求快照：把每一轮真正发给模型的请求留一份本地副本。
 *
 * 记录内容：既有 system 消息全文、每个工具的名称与描述全文、其余消息只记 role 与长度。
 * 请求 Hook 只记通道、短哈希与估计 token；新增 system 段正文省略。不记 API key、鉴权头与图片字节。
 *
 * 用途：确认提示词与工具描述真的生效、切换预设前后对比、排查"模型像用了旧提示词"、
 * 量化 system 与 tools 各占多少上下文。
 */
internal object AgentRequestSnapshot {
    private const val DIR = "prompt-snapshots"
    private const val DEFAULT_RETAIN = 20

    /** 上限：0 表示不记录快照；最高 30 份。 */
    const val MAX_RETAIN = 30
    private const val KEY_RETAIN = "agent_snapshot_retain"
    private const val MAX_BYTES = 8L * 1024 * 1024

    /**
     * 大块正文（system 全文 + 全部工具描述，约 200KB）的共用文件前缀。
     *
     * 同一套配置下每次请求的这部分几乎逐字相同，以前每份快照都整份复制一遍，
     * 20 份就是 4MB 起步。现在按配置指纹只存一份，快照本身只留指纹、计数和各条消息的长度。
     */
    private const val BUNDLE_PREFIX = "bundle-"
    private val BUNDLE_NAME = Regex("^$BUNDLE_PREFIX[0-9a-f]{1,32}\\.json$")

    @Volatile
    private var appContext: Context? = null

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "eta-request-snapshot").apply { isDaemon = true }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        runCatching { prune() }
    }

    fun directory(): File? {
        val context = appContext ?: return null
        return File(context.filesDir, DIR)
    }

    /** 发请求前调用；写盘在独立线程，不阻塞对话。 */
    fun capture(request: ProviderRequest, now: Long = System.currentTimeMillis()) {
        val context = appContext ?: return
        // 保留 0 份 = 不记录：直接不写盘，也不再清理（此时目录应当是空的/由 prune 清空）。
        if (retainLimit() == 0) return
        // 调用线程只做「读请求」这一步：summarize 产出的树里全是不可变值（字符串、数字、新建容器），
        // 已经和请求脱钩，所以把它序列化成文本的开销可以留给写盘线程。
        val summary = runCatching { summarize(request, now) }.getOrNull() ?: return
        executor.execute { runCatching { write(context, summary, now) } }
    }

    /** 最新在前。 */
    fun list(): List<File> {
        val dir = directory() ?: return emptyList()
        return snapshotsIn(dir)
    }

    /**
     * 读一份快照，并把共用的大块正文合并回去。
     *
     * 调用方拿到的形状和以前完全一样（`system` / `tools` 都在），所以详情页、对比页和
     * [io.github.mangi.eta.agent.security.PromptIntegrityGuard] 都不用关心正文存在哪里。
     * 共用文件缺失或损坏时退回「只有计数」的快照，不影响列表展示。
     */
    fun read(file: File): JSONObject? {
        val snapshot = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        val bundleName = snapshot.optString(BUNDLE_KEY)
        if (bundleName.isBlank()) return snapshot
        if (!BUNDLE_NAME.matches(bundleName)) return snapshot
        val bundle = runCatching { JSONObject(File(file.parentFile, bundleName).readText()) }.getOrNull()
        return attachPayload(snapshot, bundle)
    }

    /** 保留份数：界面上可选 0~30，取不到就用默认 20。 */
    fun retainLimit(): Int {
        val raw = runCatching {
            io.github.mangi.eta.config.Prefs.localAgentPreferences()?.getString(KEY_RETAIN, null)
        }.getOrNull()
        return raw?.toIntOrNull()?.coerceIn(0, MAX_RETAIN) ?: DEFAULT_RETAIN
    }

    fun setRetainLimit(limit: Int) {
        val value = limit.coerceIn(0, MAX_RETAIN).toString()
        runCatching {
            io.github.mangi.eta.config.Prefs.localAgentPreferences()
                ?.edit()?.putString(KEY_RETAIN, value)?.commit()
        }
        prune()
    }

    /** 对比基准跨页面共享：存在私有配置里，切页不会丢。 */
    fun baseName(): String? = runCatching {
        io.github.mangi.eta.config.Prefs.localAgentPreferences()?.getString("agent_snapshot_base", null)
    }.getOrNull()?.takeIf { it.isNotBlank() }

    fun setBase(name: String?) {
        runCatching {
            val editor = io.github.mangi.eta.config.Prefs.localAgentPreferences()?.edit() ?: return
            if (name == null) editor.remove("agent_snapshot_base") else editor.putString("agent_snapshot_base", name)
            editor.commit()
        }
    }

    /** 删掉一份快照；没有快照再引用的共用正文会一起清掉。 */
    fun delete(file: File): Boolean {
        val deleted = runCatching { file.delete() }.getOrDefault(false)
        if (deleted) file.parentFile?.let(::pruneOrphanBundles)
        return deleted
    }

    fun clearAll(): Int {
        val dir = directory()
        val files = list()
        files.forEach { runCatching { it.delete() } }
        if (dir != null) {
            // 快照全删了，共用正文也不再有人引用。
            bundlesIn(dir).forEach { runCatching { it.delete() } }
        }
        return files.size
    }

    /** Build detached diagnostics before handing the frozen JSON to the file worker. */
    internal fun summarize(request: ProviderRequest, now: Long = System.currentTimeMillis()): JSONObject {
        val effectiveMessages = request.effectiveMessages
        val config = request.effectiveConfig
        val system = JSONArray()
        val tools = JSONArray()
        val messages = JSONArray()
        var systemChars = 0
        var toolsChars = 0

        for (index in 0 until effectiveMessages.length()) {
            val message = effectiveMessages.optJSONObject(index) ?: continue
            val role = message.optString("role")
            val chars = contentChars(message)
            if (role == "system") {
                system.put(JSONObject().put("i", index).put("chars", chars).put("text", message.optString("content")))
                systemChars += chars
            } else {
                messages.put(JSONObject().put("role", role).put("chars", chars))
            }
        }

        val effectiveTools = request.effectiveTools
        for (index in 0 until effectiveTools.length()) {
            val function = effectiveTools.optJSONObject(index)?.optJSONObject("function") ?: continue
            val description = function.optString("description")
            tools.put(
                JSONObject()
                    .put("name", function.optString("name"))
                    .put("chars", description.length)
                    .put("description", description),
            )
            toolsChars += description.length
        }

        // 同一次对话里会混着不同工具集的请求（主对话 185 个、自动复盘 2 个、纯聊天 0 个）。
        // 抓一个"配置指纹"，让对比只跟同配置的请求比，不会拿 185 个工具的去比 2 个工具的。
        val signature = runCatching {
            val joined = (0 until tools.length())
                .map { tools.getJSONObject(it).optString("name") }
                .sorted()
                .joinToString(",")
            java.security.MessageDigest.getInstance("SHA-256")
                .digest((request.purpose.name + "|" + joined).toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> "%02x".format(byte) }
                .take(10)
        }.getOrDefault("")

        return JSONObject()
            .put("at", now)
            .put("signature", signature)
            .put("session", request.sessionId)
            .put("purpose", request.purpose.name)
            .put("provider", config.providerType)
            .put("model", config.model)
            .put("endpoint", config.openAiEndpointMode)
            .put("system", system)
            .put("tools", tools)
            .put("messages", messages)
            .put(
                "counts",
                JSONObject()
                    .put("system", system.length())
                    .put("system_chars", systemChars)
                    .put("tools", tools.length())
                    .put("tools_chars", toolsChars)
                    .put("messages", messages.length()),
            )
    }

    /**
     * 统计一条消息的文字长度。
     *
     * 不能直接 `optString("content")`：content 是数组时（带截图的工具结果、用户发的图），
     * 它会把整段 base64 图片先拼成一个几 MB 的字符串，只为取一个长度。
     * 这里只累加各段 `text`，图片段不计。
     */
    private fun contentChars(message: JSONObject): Int = when (val content = message.opt("content")) {
        is String -> content.length
        is JSONArray -> {
            var chars = 0
            for (index in 0 until content.length()) {
                when (val part = content.opt(index)) {
                    is String -> chars += part.length
                    is JSONObject -> chars += part.optString("text").length
                }
            }
            chars
        }
        else -> 0
    }

    private fun write(context: Context, summary: JSONObject, now: Long) {
        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        val payload = detachPayload(summary)
        val bundleName = summary.optString(BUNDLE_KEY)
        // 先写快照再写共用正文：清理与写盘分别在不同线程，即使清理恰好插在中间，
        // 也只会多留一份没人引用的正文（下次清理掉），不会出现「快照在、正文没了」。
        File(dir, "snapshot-$now.json").writeText(summary.toString())
        if (payload != null && bundleName.isNotBlank()) {
            // 同一配置只写一次；先写临时文件再改名，避免读到写了一半的正文。
            val bundleFile = File(dir, bundleName)
            if (!bundleFile.isFile || bundleFile.length() == 0L) {
                val pending = File(dir, "$bundleName.tmp")
                pending.writeText(payload.toString())
                if (!pending.renameTo(bundleFile)) {
                    bundleFile.delete()
                    if (!pending.renameTo(bundleFile)) pending.delete()
                }
            }
        }
        prune(dir)
    }

    private fun snapshotsIn(dir: File): List<File> =
        dir.listFiles { file -> file.isFile && file.name.startsWith("snapshot-") }
            ?.sortedByDescending { it.name }
            .orEmpty()

    private fun bundlesIn(dir: File): List<File> =
        dir.listFiles { file -> file.isFile && file.name.startsWith(BUNDLE_PREFIX) }?.toList().orEmpty()

    private fun prune(target: File? = directory()) {
        val dir = target ?: return
        val files = snapshotsIn(dir)
        var total = 0L
        val limit = retainLimit()
        files.forEachIndexed { index, file ->
            total += file.length()
            if (index >= limit || total > MAX_BYTES) runCatching { file.delete() }
        }
        pruneOrphanBundles(dir)
    }

    /** 没有任何快照再引用的共用正文直接删掉，不让旧配置的提示词一直占着盘。 */
    private fun pruneOrphanBundles(dir: File) {
        val referenced = snapshotsIn(dir).mapNotNullTo(HashSet()) { file ->
            runCatching { JSONObject(file.readText()).optString(BUNDLE_KEY) }.getOrNull()
        }
        bundlesIn(dir).forEach { bundle ->
            if (bundle.name !in referenced) runCatching { bundle.delete() }
        }
    }

    private const val BUNDLE_KEY = "bundle"

    /**
     * 把大块正文从快照里拆出去：快照里只留共用文件名。
     *
     * @return 需要单独落盘的正文；没有可拆的内容时返回 null（快照保持原样）。
     */
    internal fun detachPayload(summary: JSONObject): JSONObject? {
        val system = summary.optJSONArray("system")
        val tools = summary.optJSONArray("tools")
        val signature = summary.optString("signature")
        if (signature.isBlank() || system == null || tools == null) return null
        if (system.length() == 0 && tools.length() == 0) return null
        summary.put(BUNDLE_KEY, "$BUNDLE_PREFIX$signature.json")
        summary.remove("system")
        summary.remove("tools")
        return JSONObject().put("system", system).put("tools", tools)
    }

    /** 把共用正文合并回快照；正文缺失时原样返回，调用方至少还能看到计数。 */
    internal fun attachPayload(snapshot: JSONObject, bundle: JSONObject?): JSONObject {
        if (bundle == null) return snapshot
        val system = bundle.optJSONArray("system") ?: return snapshot
        val tools = bundle.optJSONArray("tools") ?: JSONArray()
        return snapshot.put("system", system).put("tools", tools)
    }
}
