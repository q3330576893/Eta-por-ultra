package io.github.mangi.eta.agent.terminal

/**
 * 终端环境启动失败的可读诊断分类。
 *
 * 对应上游 v4.0.2 `agent/terminal/linux/LinuxLaunchDiagnostics.kt` 的
 * `LaunchFailureKind`，并补齐目录浏览前置检查中的 [LINUX_NOT_READY] 与 [ROOT_REQUIRED]。
 */
enum class TerminalEnvironmentIssue {
    LINUX_NOT_READY,
    ROOT_REQUIRED,
    BUSYBOX_MISSING,
    SHARED_MOUNT_FAILED,
    PROOT_UNAVAILABLE,
}

/**
 * 根据一次终端启动失败的 stderr、退出码和当前环境状态，归并出可读的诊断分类。
 *
 * 纯函数：不访问 Android API、文件系统或全局状态，可直接在 JVM 单测中调用。
 * 返回 null 表示没有可识别的环境问题（包括 exitCode == 0 的成功场景），
 * 调用方应保留原始报错，不要覆盖真实错误信息。
 */
fun diagnose(stderr: String, exitCode: Int?, linuxReady: Boolean, rootAvailable: Boolean): TerminalEnvironmentIssue? {
    if (exitCode == 0) return null
    if (!linuxReady) return TerminalEnvironmentIssue.LINUX_NOT_READY
    if (!rootAvailable) return TerminalEnvironmentIssue.ROOT_REQUIRED

    val text = stderr.lowercase()

    // 上游 LinuxLaunchDiagnostics 的受控标记优先，避免被同样包含 proot / mount 的普通单词误判。
    return when {
        text.contains("eta_linux_mount_failed") -> TerminalEnvironmentIssue.SHARED_MOUNT_FAILED
        text.contains("eta_linux_busybox_missing") -> TerminalEnvironmentIssue.BUSYBOX_MISSING
        text.contains("eta_linux_environment_not_ready") -> TerminalEnvironmentIssue.LINUX_NOT_READY
        text.contains("eta_proot_unavailable") -> TerminalEnvironmentIssue.PROOT_UNAVAILABLE
        looksLikeBusyboxMissing(text) -> TerminalEnvironmentIssue.BUSYBOX_MISSING
        looksLikeMountFailed(text) -> TerminalEnvironmentIssue.SHARED_MOUNT_FAILED
        looksLikeProotUnavailable(text) -> TerminalEnvironmentIssue.PROOT_UNAVAILABLE
        looksLikeLinuxNotReady(text) -> TerminalEnvironmentIssue.LINUX_NOT_READY
        looksLikeRootRequired(text) -> TerminalEnvironmentIssue.ROOT_REQUIRED
        exitCode == 125 -> TerminalEnvironmentIssue.SHARED_MOUNT_FAILED
        else -> null
    }
}

/**
 * 面向用户的中文可读提示：每条一句，包含下一步该怎么做。
 */
fun TerminalEnvironmentIssue.message(): String = when (this) {
    TerminalEnvironmentIssue.LINUX_NOT_READY ->
        "Linux 环境启动失败：工具环境未就绪，请先在环境页重新检查并安装 Linux 工具环境。"
    TerminalEnvironmentIssue.ROOT_REQUIRED ->
        "此操作需要 Root 授权，请先授予 Root 权限后重试。"
    TerminalEnvironmentIssue.BUSYBOX_MISSING ->
        "Linux 环境启动失败：Root 环境缺少可用的 BusyBox 或必要 applet，请检查 Magisk、KernelSU 或 APatch 的 BusyBox。"
    TerminalEnvironmentIssue.SHARED_MOUNT_FAILED ->
        "Linux 环境启动失败：挂载步骤未完成，请确认 Root 与 BusyBox 可用，并检查 /data/local/tmp 及共享文件夹的挂载权限。"
    TerminalEnvironmentIssue.PROOT_UNAVAILABLE ->
        "Linux 环境启动失败：当前设备未找到可用的 PRoot 组件，请重新安装 PRoot 或检查工具环境。"
}

private fun looksLikeBusyboxMissing(text: String): Boolean =
    text.contains("busybox") || text.contains("busy box") || text.contains("applet not found")

private fun looksLikeMountFailed(text: String): Boolean {
    val mentionsMount = text.contains("mount") || text.contains("挂载")
    val mentionsFailure = listOf(
        "fail", "error", "denied", "not permitted", "permission", "no such file", "not found",
        "unavailable", "cannot", "can't", "unable", "失败", "错误", "拒绝", "权限", "无法",
    ).any { text.contains(it) }
    return mentionsMount && mentionsFailure
}

private fun looksLikeProotUnavailable(text: String): Boolean = text.contains("proot")

private fun looksLikeLinuxNotReady(text: String): Boolean =
    text.contains("environment_not_ready") ||
        text.contains("environment not ready") ||
        text.contains("linux_not_ready") ||
        text.contains("linux not ready") ||
        text.contains("env not ready") ||
        text.contains("not installed") ||
        text.contains("尚未安装") ||
        text.contains("未就绪") ||
        text.contains("未安装")

private fun looksLikeRootRequired(text: String): Boolean =
    text.contains("root_required") ||
        text.contains("root required") ||
        text.contains("requires root") ||
        text.contains("need root") ||
        text.contains("需要 root") ||
        text.contains("需要root") ||
        text.contains("root 授权")
