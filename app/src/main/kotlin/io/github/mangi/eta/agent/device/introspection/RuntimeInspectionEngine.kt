package io.github.mangi.eta.agent.device.introspection

import org.json.JSONArray
import org.json.JSONObject

/**
 * 应用运行时透视的执行层。
 *
 * 责任边界：
 * - 只拼**固定** Root 命令，调用方（模型）能影响的只有包名/类名，且必须过白名单校验，
 *   任何校验失败都不落到 shell；
 * - 输出原样回传，解析与脱敏由 [ViewHierarchyParser] / [RuntimeInspectionMask] 负责；
 * - 不持有 Context、不读设置：是否允许 Standard/Deep 由工具层在调用前判定，
 *   这里只再按 [RuntimeInspectionTier] 做一次「Deep 必须确认」的硬校验。
 */
internal enum class RuntimeInspectionTier {
    STANDARD,
    DEEP,
}

/** 透视一次调用的失败原因；[code] 与 [message] 直接进工具 envelope。 */
internal sealed interface RuntimeInspectionError {
    data object RootRequired : RuntimeInspectionError
    data object DeepTierNotConfirmed : RuntimeInspectionError
    data class InvalidArgument(val field: String) : RuntimeInspectionError
    data class CommandFailed(val errorCode: String, val output: String) : RuntimeInspectionError

    fun code(): String =
        when (this) {
            RootRequired -> "ROOT_REQUIRED"
            DeepTierNotConfirmed -> "DEEP_TIER_NOT_CONFIRMED"
            is InvalidArgument -> "INVALID_ARGUMENT"
            is CommandFailed -> errorCode
        }

    fun message(): String =
        when (this) {
            RootRequired -> "应用运行时透视需要 Root 授权"
            DeepTierNotConfirmed -> "深度透视需要先二次确认风险"
            is InvalidArgument -> "参数不合法：$field"
            is CommandFailed -> output
        }
}

/** 一次透视调用的结果；成功时 [output] 是设备原始输出。 */
internal data class RuntimeInspectionResult(
    val ok: Boolean,
    val error: RuntimeInspectionError? = null,
    val output: String = "",
) {
    companion object {
        fun success(output: String) = RuntimeInspectionResult(ok = true, output = output)
        fun failure(error: RuntimeInspectionError) = RuntimeInspectionResult(ok = false, error = error)
    }
}

/**
 * @param run 执行一条 Root 命令并返回合并后的输出；返回 null 代表 Root 不可用或进程起不来。
 *   真实实现注入 `BoundedRootCommandExecutor`，单测里注入记录器。
 */
internal class RuntimeInspectionEngine(
    private val run: (command: String, timeoutMillis: Long) -> String?,
) {
    /** 透视支持的动作；与工具 schema 的 `target` 枚举一一对应。 */
    enum class Action(val wireName: String) {
        VIEW_TREE("view_tree"),
        WINDOWS("windows"),
        LIST("list"),
        FIND("find"),
        HEAP_INSTANCES("heap_instances"),
        SELF_CHECK("self_check"),
        ;

        companion object {
            fun fromWire(raw: String): Action? = entries.firstOrNull { it.wireName == raw.trim().lowercase() }
        }
    }

    /**
     * 统一入口：工具层只需要给 action + 原始参数 + 档位。
     *
     * @param arguments 模型给的参数对象，只读取 `package`/`class`/`query`/`confirmed`。
     * @param tier 当前启用的档位；[RuntimeInspectionTier.DEEP] 的动作必须带 `confirmed=true`。
     */
    fun execute(action: String, arguments: JSONObject, tier: RuntimeInspectionTier): RuntimeInspectionResult {
        val resolved = Action.fromWire(action)
            ?: return RuntimeInspectionResult.failure(
                RuntimeInspectionError.CommandFailed("UNKNOWN_ACTION", action),
            )
        val packageName = arguments.optString("package").trim().ifEmpty { null }
        if (packageName != null && !isValidPackage(packageName)) {
            return RuntimeInspectionResult.failure(RuntimeInspectionError.InvalidArgument("package"))
        }
        val className = arguments.optString("class").trim().ifEmpty { null }
        if (className != null && !isValidClass(className)) {
            return RuntimeInspectionResult.failure(RuntimeInspectionError.InvalidArgument("class"))
        }
        val confirmed = arguments.optBoolean("confirmed", false)
        // 只有深度动作（堆下钻）才要求二次确认；标准透视的只读动作不打扰用户。
        return when (resolved) {
            Action.VIEW_TREE -> viewTree(packageName)
            Action.LIST -> list(packageName)
            Action.FIND -> find(packageName, arguments.optString("query").trim())
            Action.WINDOWS -> windows()
            Action.HEAP_INSTANCES -> heapInstances(packageName, className, tier, confirmed)
            Action.SELF_CHECK -> selfCheck()
        }
    }

    private fun viewTree(packageName: String?): RuntimeInspectionResult =
        runCommand(viewTreeCommand(packageName), DEFAULT_TIMEOUT_MS)

    private fun list(packageName: String?): RuntimeInspectionResult =
        runCommand(viewTreeCommand(packageName), DEFAULT_TIMEOUT_MS)

    private fun find(packageName: String?, query: String): RuntimeInspectionResult {
        if (query.isBlank()) {
            return RuntimeInspectionResult.failure(RuntimeInspectionError.InvalidArgument("query"))
        }
        return runCommand(viewTreeCommand(packageName), DEFAULT_TIMEOUT_MS)
    }

    private fun windows(): RuntimeInspectionResult = runCommand(WINDOWS_COMMAND, DEFAULT_TIMEOUT_MS)

    private fun selfCheck(): RuntimeInspectionResult {
        val parts = JSONArray()
        for (command in SELF_CHECK_COMMANDS) {
            val output = run(command, DEFAULT_TIMEOUT_MS) ?: return RuntimeInspectionResult.failure(
                RuntimeInspectionError.RootRequired,
            )
            parts.put(JSONObject().put("command", command).put("output", output.trim()))
        }
        return RuntimeInspectionResult.success(JSONObject().put("checks", parts).toString())
    }

    private fun heapInstances(
        packageName: String?,
        className: String?,
        tier: RuntimeInspectionTier,
        confirmed: Boolean,
    ): RuntimeInspectionResult {
        if (tier != RuntimeInspectionTier.DEEP || !confirmed) {
            return RuntimeInspectionResult.failure(RuntimeInspectionError.DeepTierNotConfirmed)
        }
        if (packageName == null) {
            return RuntimeInspectionResult.failure(RuntimeInspectionError.InvalidArgument("package"))
        }
        if (className != null && !isValidClass(className)) {
            return RuntimeInspectionResult.failure(RuntimeInspectionError.InvalidArgument("class"))
        }
        val pidOutput = run(pidCommand(packageName), DEFAULT_TIMEOUT_MS)
            ?: return RuntimeInspectionResult.failure(RuntimeInspectionError.RootRequired)
        val pid = pidOutput.trim().lineSequence().firstOrNull()?.trim()?.toIntOrNull()
            ?: return RuntimeInspectionResult.failure(
                RuntimeInspectionError.CommandFailed("PID_NOT_FOUND", pidOutput.trim().take(200)),
            )
        val dumpPath = "$HEAP_DUMP_DIR/eta-hprof-$pid.hprof"
        val dumpOutput = run(heapDumpCommand(pid, dumpPath), HEAP_TIMEOUT_MS)
            ?: return RuntimeInspectionResult.failure(RuntimeInspectionError.RootRequired)
        return RuntimeInspectionResult.success(
            JSONObject()
                .put("pid", pid)
                .put("path", dumpPath)
                .put("class", className ?: "")
                .put("output", dumpOutput.trim().take(2000))
                .toString(),
        )
    }

    private fun runCommand(command: String, timeoutMillis: Long): RuntimeInspectionResult {
        val output = run(command, timeoutMillis)
            ?: return RuntimeInspectionResult.failure(RuntimeInspectionError.RootRequired)
        if (output.isBlank()) {
            return RuntimeInspectionResult.failure(
                RuntimeInspectionError.CommandFailed("EMPTY_OUTPUT", command.substringBefore(' ')),
            )
        }
        return RuntimeInspectionResult.success(output)
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 12_000L
        const val HEAP_TIMEOUT_MS = 60_000L
        const val HEAP_DUMP_DIR = "/data/local/tmp"
        const val WINDOWS_COMMAND = "dumpsys window windows"

        internal val SELF_CHECK_COMMANDS = listOf(
            "id",
            "which dumpsys",
            "getprop ro.build.version.release",
            "getprop ro.build.version.sdk",
            "getprop persist.sys.dalvik.vm.lib.2",
            "getprop ro.build.version.art",
        )

        private val packagePattern = Regex("""^[A-Za-z0-9_.]{1,120}$""")
        private val classPattern = Regex("""^[A-Za-z_$][\w.$]{0,200}$""")

        fun isValidPackage(raw: String): Boolean = packagePattern.matches(raw)

        fun isValidClass(raw: String): Boolean = classPattern.matches(raw)

        /** 读当前前台 Activity 的视图树；带包名时只保留该应用的段。 */
        fun viewTreeCommand(packageName: String?): String =
            if (packageName == null) {
                "dumpsys activity top"
            } else {
                // 包名已过白名单，只含 [A-Za-z0-9_.]，不会破坏引号
                "dumpsys activity top | grep -A 4000 -E 'ACTIVITY $packageName/'"
            }

        fun pidCommand(packageName: String): String = "pidof $packageName"

        fun heapDumpCommand(pid: Int, path: String): String = "am dumpheap -n $pid $path"
    }
}
