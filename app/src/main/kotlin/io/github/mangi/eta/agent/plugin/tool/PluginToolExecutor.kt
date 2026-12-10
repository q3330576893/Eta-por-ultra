package io.github.mangi.eta.agent.plugin.tool

import android.content.Context
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.model.AgentToolSchema
import io.github.mangi.eta.agent.plugin.js.PluginJsEngine
import io.github.mangi.eta.agent.plugin.js.QuickJsNativeBridge
import io.github.mangi.eta.agent.plugin.js.QuickJsPluginJsEngine
import io.github.mangi.eta.agent.plugin.model.InstalledPluginRecord
import io.github.mangi.eta.agent.plugin.model.PluginManifest
import io.github.mangi.eta.agent.plugin.model.PluginManifestParser
import io.github.mangi.eta.agent.plugin.model.PluginPermission
import io.github.mangi.eta.agent.plugin.model.PluginToolDeclaration
import io.github.mangi.eta.agent.plugin.model.PluginViewParser
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 一个已投影到模型命名空间的插件工具。
 *
 * [modelName] 是暴露给模型的最终函数名（带插件指纹，避免跨插件重名）。
 */
internal data class PluginRunTool(
    val modelName: String,
    val pluginId: String,
    val pluginName: String,
    val declaration: PluginToolDeclaration,
)

/**
 * 一次 run 冻结的已启用插件工具快照。
 *
 * 快照语义：run 期间新装/卸载插件不改变本次可调用集合，保证同一轮对话内工具表稳定。
 */
internal class PluginRunSnapshot(
    val tools: List<PluginRunTool>,
) {
    private val byModelName = tools.associateBy(PluginRunTool::modelName)

    fun resolve(modelName: String): PluginRunTool? = byModelName[modelName]

    fun appendModelTools(destination: JSONArray) {
        tools.forEach { tool ->
            val desc = "插件「${tool.pluginName}」提供的工具。${tool.declaration.description}"
            val params = runCatching { JSONObject(tool.declaration.parametersJson) }
                .getOrElse { JSONObject().put("type", "object").put("properties", JSONObject()) }
            destination.put(
                AgentToolSchema.function(
                    name = tool.modelName,
                    description = desc,
                    parameters = params,
                ),
            )
        }
    }

    companion object {
        val EMPTY = PluginRunSnapshot(emptyList())

        /** 单次 run 最多投影的插件工具数，防止工具表膨胀。 */
        const val MAX_PLUGIN_TOOLS = 32

        /** 从已安装记录投影快照（只取启用且未熔断的插件）。 */
        fun fromRecords(records: List<InstalledPluginRecord>): PluginRunSnapshot {
            val projected = mutableListOf<PluginRunTool>()
            for (rec in records) {
                if (!rec.enabled || rec.circuitBroken) continue
                for (decl in rec.registeredTools) {
                    if (projected.size >= MAX_PLUGIN_TOOLS) break
                    projected += PluginRunTool(
                        modelName = modelToolName(rec.manifest.id, decl.name),
                        pluginId = rec.manifest.id,
                        pluginName = rec.manifest.name,
                        declaration = decl,
                    )
                }
                if (projected.size >= MAX_PLUGIN_TOOLS) break
            }
            return PluginRunSnapshot(projected)
        }

        fun modelToolName(pluginId: String, toolName: String): String {
            val norm = toolName.replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_').take(28).ifBlank { "tool" }
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$pluginId\u0000$toolName".toByteArray())
                .take(4)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            return "plugin_${norm}_$digest"
        }
    }
}

/**
 * 插件工具执行器依赖的运行时端口。
 *
 * 目标仓库当前没有 `agent.plugin.runtime.PluginManager` / `PluginValidator`（并行任务移植中），
 * 因此这里用本包内定义的最小接口承接调用，而不是 import 不存在的类。
 * runtime 层移植完成后，只需提供一个实现该接口的适配器即可接线，无需改动本文件其余逻辑。
 */
internal interface PluginToolRuntimePort {
    /** 当前已安装插件记录（含启用状态、注册工具、熔断状态）。 */
    fun listPlugins(): List<InstalledPluginRecord>

    /** 执行插件注册的 JS 工具；成功返回插件输出的 JSON 字符串。 */
    fun executeRegisteredTool(pluginId: String, toolName: String, argsJson: String): Result<String>

    /**
     * 打包暂存插件目录并生成「安装确认卡」。
     *
     * @return 暂存记录（stagingId / manifest / registeredTools 至少要有值）。
     */
    fun stageForUserConfirmation(sourceDir: File, sourceLabel: String): StagedPluginInstall
}

/** [PluginToolRuntimePort.stageForUserConfirmation] 的最小返回结构。 */
internal data class StagedPluginInstall(
    val stagingId: String,
    val manifest: PluginManifest,
    val registeredTools: List<PluginToolDeclaration> = emptyList(),
)

/**
 * 目录级插件校验（本包内最小替代实现）。
 *
 * 复用目标仓库已有的 [PluginManifestParser] / [PluginViewParser] / [PluginJsEngine]，
 * 覆盖参考实现 `PluginValidator.validateDirectory` 的关键检查项：
 * manifest 规范、面板视图 JSON、入口脚本存在性、JS 语法、路径逃逸、权限使用一致性。
 * 参考实现里的额外启发式规则（禁用 API 模式表、include 深度等）待 runtime 层移植时补齐。
 */
internal class PluginDirectoryValidator(
    private val jsEngine: PluginJsEngine = QuickJsPluginJsEngine,
) {
    data class Result(
        val ok: Boolean,
        val errors: List<String> = emptyList(),
        val warnings: List<String> = emptyList(),
        val manifest: PluginManifest? = null,
    )

    fun validateDirectory(dir: File): Result {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        if (!dir.isDirectory) {
            return Result(ok = false, errors = listOf("插件目录不存在或不是目录: ${dir.absolutePath}"))
        }
        val manifestFile = File(dir, "manifest.json")
        if (!manifestFile.isFile) {
            return Result(ok = false, errors = listOf("缺少 manifest.json"))
        }
        val raw = runCatching { manifestFile.readText(Charsets.UTF_8) }.getOrElse {
            return Result(ok = false, errors = listOf("manifest.json 读取失败: ${PluginJsEngine.describeFailure(it)}"))
        }
        val parsed = PluginManifestParser.parse(raw)
        errors += parsed.errors
        warnings += parsed.warnings
        val manifest = parsed.manifest
        if (manifest == null) {
            return Result(ok = false, errors = errors, warnings = warnings, manifest = null)
        }

        val rootCanonical = runCatching { dir.canonicalFile }.getOrElse { dir.absoluteFile }

        // 1) 面板视图文件：必须存在、不逃逸插件目录、且能被 PluginViewParser 解析。
        manifest.contributes.panels.forEach { panel ->
            val viewPath = panel.viewPath ?: return@forEach
            val viewFile = runCatching { File(rootCanonical, viewPath).canonicalFile }.getOrNull()
            if (viewFile == null || !isInside(rootCanonical, viewFile)) {
                errors += "面板 ${panel.id} 的 view 路径越界: $viewPath"
                return@forEach
            }
            if (!viewFile.isFile) {
                errors += "面板 ${panel.id} 的 view 文件不存在: $viewPath"
                return@forEach
            }
            val doc = runCatching { PluginViewParser.parse(viewFile.readText(Charsets.UTF_8)) }
                .getOrElse { err ->
                    errors += "面板 ${panel.id} 视图解析异常: ${PluginJsEngine.describeFailure(err)}"
                    return@forEach
                }
            warnings += doc.warnings.map { "面板 ${panel.id}: $it" }
            if (doc.truncated) {
                warnings += "面板 ${panel.id} 视图因超限被截断"
            }
        }

        // 2) 入口脚本：存在性 + 语法检查（原生库缺失时 checkSyntax 返回 ok=true 跳过）。
        val entry = manifest.entry
        if (entry != null) {
            val entryFile = runCatching { File(rootCanonical, entry).canonicalFile }.getOrNull()
            if (entryFile == null || !isInside(rootCanonical, entryFile)) {
                errors += "entry 路径越界: $entry"
            } else if (!entryFile.isFile) {
                errors += "entry 脚本不存在: $entry"
            } else {
                val code = runCatching { entryFile.readText(Charsets.UTF_8) }.getOrElse {
                    errors += "entry 脚本读取失败: ${PluginJsEngine.describeFailure(it)}"
                    null
                }
                if (code != null) {
                    val syntax = jsEngine.checkSyntax(code, entry)
                    if (!syntax.ok) {
                        errors += "entry 脚本语法错误: ${syntax.error ?: "未知错误"}"
                    }
                    if (code.contains("Eta.tools.register") &&
                        PluginPermission.TOOLS_REGISTER !in manifest.permissions
                    ) {
                        warnings += "脚本调用了 Eta.tools.register，但 manifest 未声明 tools.register 权限"
                    }
                    if (code.contains("Eta.http.") &&
                        PluginPermission.NETWORK !in manifest.permissions &&
                        PluginPermission.NETWORK_LOCAL !in manifest.permissions
                    ) {
                        warnings += "脚本调用了 Eta.http，但 manifest 未声明 network / network.local 权限"
                    }
                }
            }
        }

        if (!QuickJsNativeBridge.isAvailable()) {
            warnings += QuickJsNativeBridge.degradationHint()
        }

        return Result(
            ok = errors.isEmpty(),
            errors = errors,
            warnings = warnings,
            manifest = manifest,
        )
    }

    private fun isInside(root: File, target: File): Boolean {
        val rootPath = root.path.trimEnd(File.separatorChar)
        return target.path == rootPath || target.path.startsWith(rootPath + File.separator)
    }
}

/**
 * 插件工具执行器。
 *
 * 负责三件事：
 * 1. 暴露 `plugin_list` / `plugin_validate` / `plugin_stage_install` 三个管理工具；
 * 2. 把本次 run 快照里的插件注册工具路由到 [PluginToolRuntimePort.executeRegisteredTool]；
 * 3. 所有异常折叠成可读 JSON 结果，绝不把 Throwable 抛给 Agent loop。
 */
internal class PluginToolExecutor(
    context: Context,
    private val snapshot: PluginRunSnapshot,
    private val runtime: PluginToolRuntimePort,
    private val validator: PluginDirectoryValidator = PluginDirectoryValidator(),
    private val userWorkspacePath: String = TerminalRuntime.userWorkspacePath,
) : AgentModelClient.ToolExecutor, AutoCloseable {
    @Suppress("unused")
    private val appContext = context.applicationContext
    private var closed = false

    fun contains(toolName: String): Boolean =
        toolName in AgentPluginToolCatalog.names || snapshot.resolve(toolName) != null

    override fun execute(toolCall: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
        if (closed) {
            return failure("PLUGIN_EXECUTOR_CLOSED", "插件执行器已关闭")
        }
        val args = runCatching { JSONObject(toolCall.argumentsJson.ifBlank { "{}" }) }
            .getOrElse { return failure("INVALID_ARGUMENT", "工具参数不是合法 JSON 对象") }

        return try {
            when (toolCall.name) {
                AgentPluginToolCatalog.TOOL_LIST -> executeList()
                AgentPluginToolCatalog.TOOL_VALIDATE -> executeValidate(args)
                AgentPluginToolCatalog.TOOL_STAGE_INSTALL -> executeStageInstall(args)
                else -> executeRegisteredTool(toolCall.name, args)
            }
        } catch (t: Throwable) {
            failure("PLUGIN_TOOL_EXCEPTION", PluginJsEngine.describeFailure(t))
        }
    }

    private fun executeList(): AgentModelClient.ToolResult {
        val plugins = runtime.listPlugins()
        val arr = JSONArray()
        plugins.forEach { rec ->
            arr.put(
                JSONObject()
                    .put("id", rec.manifest.id)
                    .put("name", rec.manifest.name)
                    .put("version", rec.manifest.version)
                    .put("enabled", rec.enabled)
                    .put("circuit_broken", rec.circuitBroken)
                    .put("last_error", rec.lastError ?: JSONObject.NULL)
                    .put("permissions", JSONArray(rec.manifest.permissions.map { it.key }))
                    .put("tools", JSONArray(rec.registeredTools.map { it.name }))
                    .put("panels", JSONArray(rec.manifest.contributes.panels.map { it.id })),
            )
        }
        return AgentModelClient.ToolResult(
            JSONObject()
                .put("ok", true)
                .put("count", plugins.size)
                .put("js_native_available", QuickJsNativeBridge.isAvailable())
                .put("plugins", arr)
                .toString(),
        )
    }

    private fun executeValidate(args: JSONObject): AgentModelClient.ToolResult {
        val rawPath = args.optString("dir_path", "").trim()
        if (rawPath.isEmpty()) {
            return failure("INVALID_ARGUMENT", "缺少 dir_path 参数")
        }
        val dir = resolveDir(rawPath)
        val res = validator.validateDirectory(dir)
        val payload = JSONObject()
            .put("ok", res.ok)
            .put("dir_path", dir.absolutePath)
            .put("errors", JSONArray(res.errors))
            .put("warnings", JSONArray(res.warnings))
            .put("js_native_available", QuickJsNativeBridge.isAvailable())
        res.manifest?.let { m ->
            payload.put(
                "manifest",
                JSONObject()
                    .put("id", m.id)
                    .put("name", m.name)
                    .put("version", m.version)
                    .put("permissions", JSONArray(m.permissions.map { it.key })),
            )
        }
        return AgentModelClient.ToolResult(payload.toString())
    }

    private fun executeStageInstall(args: JSONObject): AgentModelClient.ToolResult {
        val rawPath = args.optString("dir_path", "").trim()
        if (rawPath.isEmpty()) {
            return failure("INVALID_ARGUMENT", "缺少 dir_path 参数")
        }
        val sourceLabel = args.optString("source_label", "").trim().ifEmpty { "AI 构建" }.take(40)
        val dir = resolveDir(rawPath)
        val res = validator.validateDirectory(dir)
        if (!res.ok) {
            return AgentModelClient.ToolResult(
                JSONObject()
                    .put("ok", false)
                    .put("code", "PLUGIN_VALIDATION_FAILED")
                    .put("message", "插件未通过校验，请先修复以下错误再提交安装")
                    .put("errors", JSONArray(res.errors))
                    .put("warnings", JSONArray(res.warnings))
                    .toString(),
            )
        }
        return runCatching {
            val pending = runtime.stageForUserConfirmation(dir, sourceLabel)
            AgentModelClient.ToolResult(
                JSONObject()
                    .put("ok", true)
                    .put("staging_id", pending.stagingId)
                    .put("plugin_id", pending.manifest.id)
                    .put("plugin_name", pending.manifest.name)
                    .put("version", pending.manifest.version)
                    .put("permissions", JSONArray(pending.manifest.permissions.map { it.key }))
                    .put("tools", JSONArray(pending.registeredTools.map { it.name }))
                    .put("message", "已校验打包并生成「安装确认卡」，请提示用户在界面点击「确认安装」完成安装。")
                    .toString(),
            )
        }.getOrElse { err ->
            failure("PLUGIN_STAGE_FAILED", err.message ?: "打包暂存失败")
        }
    }

    private fun executeRegisteredTool(modelToolName: String, args: JSONObject): AgentModelClient.ToolResult {
        val tool = snapshot.resolve(modelToolName)
            ?: return failure("UNKNOWN_PLUGIN_TOOL", "插件工具未在本次运行中启用")
        return runtime.executeRegisteredTool(tool.pluginId, tool.declaration.name, args.toString())
            .fold(
                onSuccess = { jsonStr -> AgentModelClient.ToolResult(jsonStr) },
                onFailure = { err ->
                    failure("PLUGIN_TOOL_FAILED", err.message ?: "插件工具执行失败")
                },
            )
    }

    private fun resolveDir(rawPath: String): File {
        val clean = rawPath.trim()
        val workspaceDir = File(userWorkspacePath)
        val mapped = when {
            clean == "/workspace" -> workspaceDir
            clean.startsWith("/workspace/") -> File(workspaceDir, clean.removePrefix("/workspace/"))
            File(clean).isAbsolute -> File(clean)
            else -> File(workspaceDir, clean)
        }
        return mapped.canonicalFile
    }

    private fun failure(code: String, message: String): AgentModelClient.ToolResult =
        AgentModelClient.ToolResult(
            JSONObject()
                .put("ok", false)
                .put("code", code)
                .put("message", message)
                .toString(),
        )

    override fun close() {
        closed = true
    }

    companion object {
        /**
         * 把插件目录打包为 zip 并落到暂存区，返回暂存 id。
         *
         * 这是参考实现 `PluginManager.stageForUserConfirmation` 在本包内的最小替代：
         * 只做「校验后打包 + 生成暂存标识」，确认安装/写入 plugins 目录仍由 runtime 层负责。
         */
        fun packToStaging(
            sourceDir: File,
            stagingRoot: File,
            sourceLabel: String,
        ): StagedPluginInstall {
            val manifestFile = File(sourceDir, "manifest.json")
            require(manifestFile.isFile) { "缺少 manifest.json" }
            val manifestRaw = manifestFile.readText(Charsets.UTF_8)
            val manifest = PluginManifestParser.parse(manifestRaw).manifest
                ?: throw IllegalArgumentException("manifest.json 校验失败")
            val stagingId = "stage_" + System.currentTimeMillis().toString(36) + "_" +
                MessageDigest.getInstance("SHA-256")
                    .digest("${sourceDir.absolutePath}\u0000$manifestRaw".toByteArray())
                    .take(4)
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val stagingDir = File(stagingRoot, stagingId)
            stagingDir.mkdirs()
            val archive = File(stagingDir, "plugin.zip")
            val rootCanonical = sourceDir.canonicalFile
            ZipOutputStream(archive.outputStream().buffered()).use { zip ->
                rootCanonical.walkTopDown()
                    .filter { it.isFile }
                    .forEach { file ->
                        val rel = file.relativeTo(rootCanonical).invariantSeparatorsPath
                        zip.putNextEntry(ZipEntry(rel))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
            }
            File(stagingDir, "source_label.txt").writeText(sourceLabel, Charsets.UTF_8)
            return StagedPluginInstall(
                stagingId = stagingId,
                manifest = manifest,
                registeredTools = emptyList(),
            )
        }
    }
}
