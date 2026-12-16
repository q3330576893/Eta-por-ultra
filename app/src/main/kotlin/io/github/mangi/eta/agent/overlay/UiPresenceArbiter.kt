package io.github.mangi.eta.agent.overlay

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 进程内顶部视觉位的临时占用者。优先级：结果卡 > 悬浮胶囊 > 顶栏胶囊 > 普通通知。 */
internal enum class EphemeralUiOwner {
    NONE,
    FLOATING_CAPSULE,
    RESULT_CARD,
}

/**
 * 顶部视觉位仲裁器。
 *
 * 上游用 AgentRuntimeOverlayHost 的窗口快照 + GuiControlCoordinator 判断「Eta 自己的浮层
 * 是否已经占了顶部」，从而决定是否把系统通知提升为 Live Update / 流体云胶囊。本地 fork
 * 没有那套系统级胶囊与结果卡，但保留了三类会争抢同一个视觉位的入口：
 *
 * 1. 语音悬浮窗（EtaAssistantOverlayService，TYPE_APPLICATION_OVERLAY）；
 * 2. 会话顶栏胶囊（ConversationStatusCapsules / LocalProfileTopBarCapsule）；
 * 3. 系统通知提升（RunProgressNotifier / TaskCompletionNotifier / AgentLiveActivity）。
 *
 * 没有仲裁时，用户在悬浮窗里跑任务，状态栏胶囊和会话顶栏胶囊会同时冒出来；任务收尾的
 * 瞬间还会因为通知重建出现空窗回弹。这里把「谁占用了顶部」收敛为一个带 token 的状态：
 * 只有占用者本人（同一 token）能释放，迟到的 detach 回调不会把新一任的占用误清掉。
 *
 * [owner] 用 Compose [mutableStateOf] 保存，顶栏胶囊读取它即可随占用变化重组，无需轮询。
 */
internal object UiPresenceArbiter {
    private var ownerState by mutableStateOf(EphemeralUiOwner.NONE)
    private var ownerToken: Any? = null

    /** 灵屏会话存在时，顶部视觉位由灵屏胶囊占用，其余胶囊与提升通知都要让位。 */
    @Volatile
    private var virtualScreenActive = false

    /** 息屏或锁屏时锁屏公开通知脱敏，不展示任何胶囊。 */
    @Volatile
    private var lockScreenRedacted = false

    /** 本地没有 GuiControlCoordinator；保留开关以便后续 fork 接入手势控制权。 */
    @Volatile
    private var hasActiveGuiOwner = false

    /** 所有活动 run 都不需要顶部反馈（例如纯后台任务）。 */
    @Volatile
    private var allActiveRunsSilent = false

    /** 目标 run 已经走过 GUI 浮层（对应上游 targetRunUsedGuiOverlay）。 */
    @Volatile
    private var targetRunUsedGuiOverlay = false

    /** 目标 run 正在收尾，防止通知空窗回弹。 */
    @Volatile
    private var targetRunFinalizing = false

    val owner: EphemeralUiOwner get() = ownerState

    /** 申请占用；[token] 必须是占用者自己持有的实例（如 entryGeneration 的包装对象）。 */
    fun acquire(owner: EphemeralUiOwner, token: Any) {
        if (owner == EphemeralUiOwner.NONE) return
        synchronized(this) {
            ownerToken = token
            ownerState = owner
        }
    }

    /**
     * 释放占用；只有 owner 与 token 同时匹配才生效。
     *
     * 悬浮窗 detach 是异步回调：旧窗口的 onViewDetached 可能在新窗口 present 之后才到，
     * 没有 token 校验就会把新窗口的占用误清掉，导致两个胶囊同时出现。
     */
    fun release(owner: EphemeralUiOwner, token: Any) {
        synchronized(this) {
            if (ownerState == owner && ownerToken === token) {
                ownerState = EphemeralUiOwner.NONE
                ownerToken = null
            }
        }
    }

    /** 全局重置，仅用于测试与服务销毁时清理。 */
    fun reset() {
        synchronized(this) {
            ownerState = EphemeralUiOwner.NONE
            ownerToken = null
            virtualScreenActive = false
            lockScreenRedacted = false
            hasActiveGuiOwner = false
            allActiveRunsSilent = false
            targetRunUsedGuiOverlay = false
            targetRunFinalizing = false
        }
    }

    fun setVirtualScreenActive(active: Boolean) {
        virtualScreenActive = active
    }

    fun setLockScreenRedacted(redacted: Boolean) {
        lockScreenRedacted = redacted
    }

    fun setRunFlags(
        hasActiveGuiOwner: Boolean = false,
        allActiveRunsSilent: Boolean = false,
        targetRunUsedGuiOverlay: Boolean = false,
        targetRunFinalizing: Boolean = false,
    ) {
        this.hasActiveGuiOwner = hasActiveGuiOwner
        this.allActiveRunsSilent = allActiveRunsSilent
        this.targetRunUsedGuiOverlay = targetRunUsedGuiOverlay
        this.targetRunFinalizing = targetRunFinalizing
    }

    /** 会话顶栏胶囊只在顶部视觉位完全空闲、且没有灵屏胶囊、且未锁屏时显示。 */
    fun canShowTopBarCapsules(): Boolean =
        owner == EphemeralUiOwner.NONE && !virtualScreenActive && !lockScreenRedacted

    /** 悬浮胶囊可以抢占顶栏胶囊，但不能与自己重复占用。 */
    fun canShowFloatingCapsule(): Boolean =
        owner != EphemeralUiOwner.FLOATING_CAPSULE && !lockScreenRedacted

    /**
     * 是否允许把系统通知提升为 Live Update / 流体云胶囊。
     *
     * 与上游七条件策略同源，额外叠加上游 fork 已有的用户级降级开关（由调用方再与
     * FluidNotificationPolicy.allowsFluid() 取交集，保持该函数可纯 JVM 测试）。
     */
    fun allowsPromotedLiveUpdate(): Boolean {
        if (lockScreenRedacted) return false
        val current = owner
        return !AgentOverlayVisibilityPolicy.shouldSuppressLiveUpdate(
            capsuleVisible = current == EphemeralUiOwner.FLOATING_CAPSULE,
            resultCardVisible = current == EphemeralUiOwner.RESULT_CARD,
            virtualDisplayActive = virtualScreenActive,
            hasActiveGuiOwner = hasActiveGuiOwner,
            allActiveRunsSilent = allActiveRunsSilent,
            targetRunUsedGuiOverlay = targetRunUsedGuiOverlay,
            targetRunFinalizing = targetRunFinalizing,
        )
    }
}
