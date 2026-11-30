package io.github.mangi.eta.ui.model

import androidx.compose.runtime.Immutable

/**
 * ETA-17：一次输入投递的三态语义。
 *
 * 过去这件事由 `queueOnly` 与 `immediateInterrupt` 两个布尔拼出来，调用点要自己记住
 * 「false/false 纯文本 = 补充本轮」「true = 停止并重发」这套魔数。这里把三种语义写死成
 * 名字，路由交给 `AgentSendIntentRouter`，UI 也能直接拿它当徽标文案的 key。
 *
 * - [WAIT_FOR_CURRENT_RUN]：等本轮跑完再发，排在队尾。
 * - [APPEND_TO_NEXT_TURN]：当作本轮补充（steering）送进 runtime；带附件时降级为排队，
 *   因为附件不能走 steering 通道。
 * - [STOP_AND_SEND_NOW]：停止当前 run，并把这条插到队首优先发送。
 */
internal enum class AgentSendIntent {
    WAIT_FOR_CURRENT_RUN,
    APPEND_TO_NEXT_TURN,
    STOP_AND_SEND_NOW,
    ;

    /** 这条语义是否要求中断当前 run（UI 用它决定要不要提示「会停掉正在跑的工具」）。 */
    val interruptsCurrentRun: Boolean get() = this == STOP_AND_SEND_NOW

    companion object {
        /**
         * 兼容旧入口：`immediateInterrupt == true` 就是「停止并优先发送」；
         * `queueOnly == true` 才是显式排队。
         */
        fun fromLegacy(immediateInterrupt: Boolean, queueOnly: Boolean = false): AgentSendIntent = when {
            immediateInterrupt -> STOP_AND_SEND_NOW
            queueOnly -> WAIT_FOR_CURRENT_RUN
            else -> APPEND_TO_NEXT_TURN
        }
    }
}

/**
 * ETA-17：一条消息的投递结果。
 *
 * [RECEIVED] 只表示「本地收下了」，绝不能当成已送达展示——排队期间撤回就是它的归宿；
 * 真正开始跑才允许显示 [APPLIED]；被「停止并优先发送」提到新 run 则记 [PROMOTED_TO_NEW_RUN]。
 */
internal enum class AgentSendDeliveryStatus {
    RECEIVED,
    APPLIED,
    PROMOTED_TO_NEW_RUN,
    WITHDRAWN,
    UNCONFIRMED,
    FAILED,
}

/** 队列徽标/投递结果条要展示的一条记录；瞬时状态，不落库。 */
@Immutable
internal data class AgentSendDeliveryUi(
    val messageId: String,
    val intent: AgentSendIntent,
    val status: AgentSendDeliveryStatus,
    val detail: String = "",
    val conversationId: String = "",
    val runId: String = "",
    val content: String = "",
    val index: Int = 0,
) {
    fun movedTo(status: AgentSendDeliveryStatus, detail: String = this.detail): AgentSendDeliveryUi =
        if (this.status == status && this.detail == detail) this else copy(status = status, detail = detail)
}
