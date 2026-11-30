package io.github.mangi.eta.ui.app

import io.github.mangi.eta.ui.model.AgentSendIntent

/**
 * ETA-17：一次发送落到哪里。
 *
 * 这里刻意把「排队」拆成队首/队尾两种，因为「停止并优先发送」就是把消息插到队首再停当前 run；
 * 拆开之后调用点不再需要自己拼 `listOf(item) + rest`。
 */
internal enum class AgentSendRoute {
    /** 没有 run 在跑：直接开新 run。 */
    SEND_NOW,

    /** 排到队尾，等本轮结束后按顺序发。 */
    QUEUE_AT_TAIL,

    /** 插到队首：本轮被停掉后这条第一个发。 */
    QUEUE_AT_FRONT,

    /** 走 runtime steering，作为本轮补充内容注入，不占队列。 */
    STEER_INLINE,
}

/** 路由结果；字段直接对应 UI 要展示的东西。 */
internal data class AgentSendPlan(
    val intent: AgentSendIntent,
    val route: AgentSendRoute,
    /** 是否需要中断当前 run。 */
    val stopCurrentRun: Boolean,
    /** 入队时写进 [io.github.mangi.eta.ui.model.QueuedMessageUi] 的语义（徽标文案用）。 */
    val queuedIntent: AgentSendIntent,
) {
    val enqueues: Boolean get() = route == AgentSendRoute.QUEUE_AT_TAIL || route == AgentSendRoute.QUEUE_AT_FRONT
    val atFront: Boolean get() = route == AgentSendRoute.QUEUE_AT_FRONT
}

/**
 * ETA-17：三态语义 → 实际落点的唯一决策点。
 *
 * 纯函数，无状态；测试直接断言三种语义 × 四种现场（空闲/流式/压缩中/带附件）的结果。
 */
internal object AgentSendIntentRouter {

    fun plan(
        intent: AgentSendIntent,
        isStreaming: Boolean,
        isCompacting: Boolean = false,
        hasAttachments: Boolean = false,
    ): AgentSendPlan {
        // 空闲且没在压缩：三种语义结果相同，都是立刻发；语义仍然记录下来给投递结果条用。
        if (!isStreaming && !isCompacting) {
            return AgentSendPlan(intent, AgentSendRoute.SEND_NOW, stopCurrentRun = false, queuedIntent = intent)
        }
        return when (intent) {
            AgentSendIntent.WAIT_FOR_CURRENT_RUN -> queued(AgentSendIntent.WAIT_FOR_CURRENT_RUN, atFront = false)
            AgentSendIntent.APPEND_TO_NEXT_TURN ->
                // 附件进不了 steering 通道；压缩请求在飞的时候也不该往里插话，降级成排队。
                if (hasAttachments || isCompacting) {
                    queued(AgentSendIntent.APPEND_TO_NEXT_TURN, atFront = false)
                } else {
                    AgentSendPlan(intent, AgentSendRoute.STEER_INLINE, stopCurrentRun = false, queuedIntent = intent)
                }
            AgentSendIntent.STOP_AND_SEND_NOW ->
                AgentSendPlan(intent, AgentSendRoute.QUEUE_AT_FRONT, stopCurrentRun = true, queuedIntent = intent)
        }
    }

    private fun queued(intent: AgentSendIntent, atFront: Boolean) = AgentSendPlan(
        intent = intent,
        route = if (atFront) AgentSendRoute.QUEUE_AT_FRONT else AgentSendRoute.QUEUE_AT_TAIL,
        stopCurrentRun = false,
        queuedIntent = intent,
    )
}
