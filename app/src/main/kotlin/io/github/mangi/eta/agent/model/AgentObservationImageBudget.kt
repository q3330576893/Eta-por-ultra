package io.github.mangi.eta.agent.model

/**
 * 一次工具观察允许携带的图片总字节预算。
 *
 * 默认值是按常见接口给的经验值；但各家网关的请求体上限不同，固定预算没法保证不超限。
 * 模型侧回过一次 HTTP 413，就说明这个接口的上限比当前预算低：之后按比例收紧，
 * 避免每一轮都先把大包发出去、再被拒一次。
 *
 * 收紧只影响「一次观察带几张图」：循环里裁剪图片时始终至少保留最新一张，
 * 所以单张截图不会被裁掉。
 */
internal class AgentObservationImageBudget(initialBytes: Int = DEFAULT_BYTES) {

    var bytes: Int = initialBytes.coerceAtLeast(MIN_BYTES)
        private set

    /** 接口回过 413 后调用一次：预算减半，最低不低于 [MIN_BYTES]。 */
    fun tighten() {
        bytes = (bytes / 2).coerceAtLeast(MIN_BYTES)
    }

    companion object {
        const val DEFAULT_BYTES = 10 * 1024 * 1024
        const val MIN_BYTES = 512 * 1024
    }
}
