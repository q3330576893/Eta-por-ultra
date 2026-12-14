package io.github.mangi.eta.agent.terminal

import java.io.File
import org.json.JSONObject

/** 同一次运行固定目录和 Linux 环境；Android 默认身份根据已确认的授权选择。 */
internal data class TerminalExecutionContext(
    val linuxEnvironment: TerminalEnvironment,
    val linuxRootfsPath: String?,
    val userWorkspacePath: String = TerminalRuntime.userWorkspacePath,
    /** 项目绑定的 Android 侧工作目录；为空时回落到默认工作区。 */
    val projectAndroidCwd: String? = null,
    /** 项目绑定的 Linux 侧工作目录；为空时回落到 Linux 默认工作区。 */
    val projectLinuxCwd: String? = null,
    /** 本次运行可见的共享文件夹挂载，用于把 Android 绝对路径映射成 Linux 路径。 */
    val sharedMounts: List<SharedFolderMount> = emptyList(),
) {
    init {
        require(linuxEnvironment.isLinux)
    }

    val androidWorkspacePath: String
        get() = userWorkspacePath

    /** 本次运行实际生效的 Android 默认目录（项目目录优先）。 */
    val effectiveAndroidCwd: String
        get() = projectAndroidCwd?.takeIf { it.isNotBlank() } ?: androidWorkspacePath

    /** 本次运行实际生效的 Linux 默认目录（项目目录优先）。 */
    val effectiveLinuxCwd: String
        get() = projectLinuxCwd?.takeIf { it.isNotBlank() } ?: linuxWorkspacePath

    val linuxBackend: LinuxExecutionBackend
        get() = LinuxEnvironmentPaths.backendOf(linuxRootfsPath)

    val linuxIdentity: String
        get() = if (linuxBackend == LinuxExecutionBackend.PROOT) "user" else "root"

    val linuxWorkspacePath: String
        get() = TerminalRuntime.LINUX_WORKSPACE_PATH

    val linuxHostWorkspacePath: String
        get() = if (linuxIdentity == "root") TerminalRuntime.ROOT_WORKSPACE_PATH else userWorkspacePath

    val linuxReady: Boolean
        get() = LinuxEnvironmentPaths.rootfsReady(linuxRootfsPath)

    /** 常用工具（curl/git/jq/rg/fd/sqlite3/wget/ps 等）是否已安装，供提示词说明。 */
    val linuxCommonToolsReady: Boolean
        get() = AlpineEnvironmentPaths.commonToolsReady(linuxRootfsPath)

    /** 已安装的可选组件（python/node/ssh/apk_analysis 等）。 */
    val linuxInstalledProfiles: List<String>
        get() {
            if (!linuxReady || linuxRootfsPath.isNullOrBlank()) return emptyList()
            val rootfs = File(linuxRootfsPath)
            return buildList {
                LinuxPackageProfiles.ALL.forEach { profile ->
                    if (linuxPackageProfileReady(rootfs, profile)) add(profile.id)
                }
                if (linuxApkAnalysisReady(rootfs)) add(APK_ANALYSIS_PROFILE_ID)
            }
        }

    fun identityFor(environment: TerminalEnvironment, rootAvailable: Boolean): String =
        if (environment.isLinux) linuxIdentity else if (rootAvailable) "root" else "user"

    fun description(rootAvailable: Boolean): String = buildString {
        append("本次运行的命令和文件工具共用默认执行上下文：environment=android，identity=")
        append(identityFor(TerminalEnvironment.ANDROID, rootAvailable))
        append("，默认工作目录=")
        append(JSONObject.quote(effectiveAndroidCwd))
        if (effectiveAndroidCwd != androidWorkspacePath) {
            append("（项目目录，默认工作区=")
            append(JSONObject.quote(androidWorkspacePath))
            append("）")
        }
        append("。已授权 Root 时直接使用 Root，未确认授权时使用 App 身份。identity=user 可显式选择普通身份；工作目录不因身份变化而移动。\n")
        append("environment=linux 使用已选择的 ")
        append(linuxEnvironment.wireName)
        append("，backend=")
        append(linuxBackend.wireName)
        append("，identity=")
        append(linuxIdentity)
        append("，ready=")
        append(linuxReady)
        append("，common_tools=")
        append(linuxCommonToolsReady)
        append("，profiles=")
        append(linuxInstalledProfiles.ifEmpty { listOf("none") }.joinToString("/"))
        append("。Linux 工作区 ")
        append(JSONObject.quote(linuxWorkspacePath))
        if (effectiveLinuxCwd != linuxWorkspacePath) {
            append("（本次项目默认 cwd=")
            append(JSONObject.quote(effectiveLinuxCwd))
            append("）")
        }
        append(" 映射宿主目录 ")
        append(JSONObject.quote(linuxHostWorkspacePath))
        append("；只有宿主目录相同时才与默认 Android 工作区共享文件。Linux 路径按 Linux 环境解释。")
    }

    companion object {
        private const val APK_ANALYSIS_PROFILE_ID = "apk_analysis"

        /** 按当前设置快照构造一次运行的执行上下文，避免各处重复拼装。 */
        fun capture(context: android.content.Context): TerminalExecutionContext {
            val appContext = context.applicationContext
            val environment = io.github.mangi.eta.data.repository.LinuxEnvironmentSettingsRepository
                .current(appContext).terminalEnvironment
            return TerminalExecutionContext(
                linuxEnvironment = environment,
                linuxRootfsPath = LinuxEnvironmentPaths.rootfsDir(
                    appContext,
                    checkNotNull(environment.linuxDistribution),
                ).absolutePath,
                sharedMounts = SharedFolderMounts.current(),
            )
        }
    }
}
