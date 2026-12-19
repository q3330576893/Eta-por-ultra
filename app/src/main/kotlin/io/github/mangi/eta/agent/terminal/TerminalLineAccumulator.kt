package io.github.mangi.eta.agent.terminal

/**
 * PTY 输出分片 → 整行的累加器。
 *
 * 终端是字节流：一次读取可能停在半行、也可能一次带来几十行，而且 `\r\n` 会被拆到两个分片里。
 * [TerminalScrollbackWindow.apply] 要求 `incoming` 按行边界对齐，所以必须先经过这里补全整行。
 *
 * 本类不做 ANSI 转义处理，字符串原样保留（行内单独的 `\r` 交给上层渲染做覆盖效果），
 * 也不做字节裁剪——那是滚动窗口的职责。
 */
class TerminalLineAccumulator(maxLineChars: Int = DEFAULT_MAX_LINE_CHARS) {

    /** 单行上限（字符数）。非正值按 1 处理，否则超长行永远无法产出。 */
    val maxLineChars: Int = if (maxLineChars <= 0) 1 else maxLineChars

    private val pending = StringBuilder()

    /** 尚未以换行结束的残余字符数。 */
    fun pendingChars(): Int = pending.length

    /** 取出残余并清空；没有残余返回 null。 */
    fun flush(): String? {
        if (pending.isEmpty()) return null
        val text = pending.toString()
        pending.setLength(0)
        return text
    }

    /** 清空全部状态。 */
    fun reset() {
        pending.setLength(0)
    }

    /**
     * 喂入一个分片，返回本次补全的整行（不含行尾换行符）。
     *
     * - `\n` 结束一行；尾部紧邻的 `\r` 一并去掉，因此 `\r\n` 只产生一个换行。
     * - 行内单独的 `\r` 保留在文本里。
     * - 空分片不改变状态。
     * - 单行超过 [maxLineChars] 时立刻切出一行，剩余字符继续累加，不丢字符。
     */
    fun feed(chunk: String): List<String> {
        if (chunk.isEmpty()) return emptyList()
        val lines = ArrayList<String>()
        for (char in chunk) {
            if (char == '\n') {
                if (pending.isNotEmpty() && pending[pending.length - 1] == '\r') {
                    pending.setLength(pending.length - 1)
                }
                lines += pending.toString()
                pending.setLength(0)
                continue
            }
            pending.append(char)
            while (pending.length >= maxLineChars) {
                lines += pending.substring(0, maxLineChars)
                pending.delete(0, maxLineChars)
            }
        }
        return lines
    }

    companion object {
        /** 常见终端一行 4 KB 足够；更长的多是二进制输出或未换行的日志炸弹。 */
        const val DEFAULT_MAX_LINE_CHARS: Int = 4096
    }
}
