package io.github.mangi.eta.agent.plugin.tool

import android.content.Context
import java.io.File
import io.github.mangi.eta.agent.plugin.model.InstalledPluginRecord
import io.github.mangi.eta.agent.plugin.runtime.PluginManager

/**
 * 把 [PluginManager] 适配成 [PluginToolRuntimePort]，供 [PluginToolExecutor] 使用。
 *
 * 执行器本身不关心持久化与 JS 引擎：它只通过端口读取插件清单、执行已注册工具与
 * 暂存待安装插件；本类把这三类调用转发给单例 [PluginManager]，并把
 * [PendingPluginInstall][io.github.mangi.eta.agent.plugin.model.PendingPluginInstall]
 * 折叠为执行器内部消费的 [StagedPluginInstall]。
 */
internal class PluginManagerToolRuntime(
    private val manager: PluginManager,
) : PluginToolRuntimePort {
    override fun listPlugins(): List<InstalledPluginRecord> = manager.listPlugins()

    override fun executeRegisteredTool(pluginId: String, toolName: String, argsJson: String) =
        manager.executeRegisteredTool(pluginId, toolName, argsJson)

    override fun stageForUserConfirmation(sourceDir: File, sourceLabel: String): StagedPluginInstall {
        val pending = manager.stageForUserConfirmation(sourceDir, sourceLabel)
        return StagedPluginInstall(
            stagingId = pending.stagingId,
            manifest = pending.manifest,
            registeredTools = pending.registeredTools,
        )
    }
}

/**
 * 运行快照装配：从 [PluginManager] 当前注册表构造一次 run 内的 [PluginRunSnapshot]。
 * 快照在 run 开始时装载一次，之后执行器冻结使用该快照，避免 run 中途插件启用/禁用
 * 导致工具目录漂移。
 */
internal object PluginRunSnapshots {
    fun load(context: Context): PluginRunSnapshot =
        PluginRunSnapshot.fromRecords(PluginManager.get(context).listPlugins())
}
