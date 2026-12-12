package io.github.mangi.eta.agent.model

/**
 * 一次运行内的「已解锁延迟工具」集合。
 *
 * 自动档下没常驻下发的工具，模型先用 `tool_search` 检索；回执里出现过的工具在本轮运行的
 * 后续轮次保持可调用，不必每轮重新检索。集合只活在本次 run 内，运行结束由 [AgentLoop] 调
 * [clear] 清掉，不跨会话残留。
 *
 * 线程安全：工具批次在协程并发里执行，读写都加同一把锁。
 */
internal class AgentToolUnlockState {

    private val unlocked = mutableSetOf<String>()

    fun unlock(name: String) {
        if (name.isBlank()) return
        synchronized(this) { unlocked += name }
    }

    fun unlockAll(names: Collection<String>) {
        synchronized(this) { names.forEach { if (it.isNotBlank()) unlocked += it } }
    }

    fun isUnlocked(name: String): Boolean = synchronized(this) { name in unlocked }

    /** 闸口判定：常驻目录里的工具直接放行；已解锁的延迟工具也放行。 */
    fun allows(name: String, available: Set<String>): Boolean =
        name in available || isUnlocked(name)

    fun snapshot(): Set<String> = synchronized(this) { unlocked.toSet() }

    fun clear() {
        synchronized(this) { unlocked.clear() }
    }
}
