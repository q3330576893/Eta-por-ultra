package io.github.mangi.eta.agent.voice

/**
 * 语音窗上可区分的两种用户意图。
 *
 * ETA-05：过去「关掉小窗」只有一个含义（既收窗又结束 run），用户无法表达「我只是想把它收起来」。
 * 现在拆成两个结构上独立的动作，Service 只负责执行副作用，判定全部收敛到 [VoiceOverlayState.reduce]。
 */
internal enum class VoiceOverlayAction {
    /** 收起悬浮窗，run 继续在后台运行；从通知/桌面回来时按同一个 runId 接回。 */
    HIDE,

    /** 真正结束当前 run（走既有取消路径），窗口与后台都不再活动。 */
    STOP,

    /** 用户（或通知「打开」动作）重新把语音窗叫回前台，不新建 run。 */
    REOPEN,
}

/** 语音窗表面（窗口 + 音频/输入资源）是否可见。 */
internal enum class VoiceOverlaySurface {
    PRESENTED,
    HIDDEN,
}

/**
 * 语音窗动作的纯状态：只记录表面可见性和已经取消过的 runId，不持有 Android 上下文。
 *
 * @param cancelledRunIds 已经发出过取消的 runId。用它保证「停止」对同一个 run 只执行一次，
 *   重复点击、先隐藏后停止、先停止后隐藏都不会重复结束。
 */
internal data class VoiceOverlayState(
    val surface: VoiceOverlaySurface = VoiceOverlaySurface.PRESENTED,
    val cancelledRunIds: Set<String> = emptySet(),
) {
    val isPresented: Boolean get() = surface == VoiceOverlaySurface.PRESENTED

    /**
     * 动作 → 期望副作用的纯函数。
     *
     * @param action 用户意图
     * @param runId 当前 Service 持有的 run；为 null 表示 run 已结束或从未开始
     */
    fun reduce(action: VoiceOverlayAction, runId: String?): VoiceOverlayTransition = when (action) {
        VoiceOverlayAction.HIDE -> hide()
        VoiceOverlayAction.STOP -> stop(runId)
        VoiceOverlayAction.REOPEN -> reopen(runId)
    }

    private fun hide(): VoiceOverlayTransition {
        // 重复隐藏幂等：窗口已经收起时不再收窗、不再弹提示，更不会碰 run。
        if (!isPresented) return VoiceOverlayTransition(this, emptyList())
        return VoiceOverlayTransition(
            copy(surface = VoiceOverlaySurface.HIDDEN),
            listOf(VoiceOverlayEffect.DismissSurface, VoiceOverlayEffect.NotifyBackground),
        )
    }

    private fun stop(runId: String?): VoiceOverlayTransition {
        // 同一个 run 只取消一次；已经停止过就直接幂等返回。
        if (runId != null && runId in cancelledRunIds) return VoiceOverlayTransition(this, emptyList())
        // 窗已收起且没有 run：重复「停止」没有可收的东西，也不再发取消。
        if (runId == null && !isPresented) return VoiceOverlayTransition(this, emptyList())
        val effects = buildList {
            if (runId != null) add(VoiceOverlayEffect.CancelRun(runId))
            if (isPresented) add(VoiceOverlayEffect.DismissSurface)
            add(VoiceOverlayEffect.ClearBackgroundNotice)
        }
        return VoiceOverlayTransition(
            copy(
                surface = VoiceOverlaySurface.HIDDEN,
                cancelledRunIds = if (runId == null) cancelledRunIds else cancelledRunIds + runId,
            ),
            effects,
        )
    }

    private fun reopen(runId: String?): VoiceOverlayTransition {
        // 已经在前台：无副作用，避免重复 attach 同一次 run。
        if (isPresented) return VoiceOverlayTransition(this, emptyList())
        val restore = runId != null && runId !in cancelledRunIds
        return VoiceOverlayTransition(
            copy(surface = VoiceOverlaySurface.PRESENTED),
            buildList {
                add(VoiceOverlayEffect.PresentSurface)
                if (restore) add(VoiceOverlayEffect.RestoreRun(runId!!))
                add(VoiceOverlayEffect.ClearBackgroundNotice)
            },
        )
    }
}

/** Service 需要执行的具体副作用。 */
internal sealed interface VoiceOverlayEffect {
    /** 收起悬浮窗并释放窗口/音频/输入资源；不影响 run。 */
    data object DismissSurface : VoiceOverlayEffect

    /** 把窗口重新挂回前台。 */
    data object PresentSurface : VoiceOverlayEffect

    /** 给出「仍在后台运行」的可见反馈（通知或提示文案）。 */
    data object NotifyBackground : VoiceOverlayEffect

    /** 收掉后台提示与通知。 */
    data object ClearBackgroundNotice : VoiceOverlayEffect

    /** 结束指定 run；同一个 runId 最多发出一次。 */
    data class CancelRun(val runId: String) : VoiceOverlayEffect

    /** 按 runId 接回原会话与界面状态，不新建 run。 */
    data class RestoreRun(val runId: String) : VoiceOverlayEffect
}

internal data class VoiceOverlayTransition(
    val state: VoiceOverlayState,
    val effects: List<VoiceOverlayEffect>,
)
