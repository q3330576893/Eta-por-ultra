package io.github.mangi.eta.agent.terminal

import io.github.mangi.eta.agent.runtime.AgentMemoryGate
import io.github.mangi.eta.core.EtaTrace
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * 重任务（编译 / 构建 / 解包 / 长命令）互斥闸门。
 *
 * 多开会话同时跑编译是内存峰值的最大来源，光靠内存阈值来得太晚；这里保证：
 * 1. 重命令同一时间只跑一个；
 * 2. 内存紧张（剩余 <1200MB）时不让重命令开跑，避免在峰值上再叠一个峰值；
 * 3. 一开始等不到槽位就**当场**给出"已排队"提示，而不是拖到超时才报错；
 * 4. 槽位用信号量 + 持有令牌管理：正常结束、异常中断、残留自检三条路径都只释放一次。
 *    残留自检（持锁线程已死或持锁超过 10 分钟）必须先 CAS 抢到令牌才能释放，
 *    抢不到说明原线程正在正常收尾，由它自己释放，避免 Semaphore(1) 被放成 permits=2。
 * 轻命令（ls、cat、grep 之类）完全不受影响。
 */
internal object HeavyCommandGate {

    /** 工具侧等待上限：模型发起的重命令可以排队等，但不无限等。 */
    const val TOOL_WAIT_MS = 120_000L

    /** 用户交互终端只等一小会：等太久会把界面卡住，不如直接告诉他在编译。 */
    const val CONSOLE_WAIT_MS = 5_000L

    private const val POLL_MS = 500L

    /** 持锁超过这个时长就视为残留（正常编译不会跑 10 分钟不释放）。 */
    private const val STALE_HOLD_MS = 10 * 60 * 1000L

    const val TIMEOUT_SLOT_MESSAGE =
        "已有重任务（编译／构建）在运行，本条未执行，等它结束后再试。"

    const val TIMEOUT_MEMORY_MESSAGE =
        "内存紧张，重任务（编译／构建）本轮未执行，等内存回落后再试。"

    private val heavyPatterns = listOf(
        "gradle", "assemble", "javac", "kotlinc", "apktool", "aapt", "aapt2", "d8 ", "r8 ",
        "cmake", "ninja", "make ", " make", "cargo", "npm ", "yarn ", "pnpm", "pip install",
        "python -m", "tar -x", "tar x", "unzip", "zip -r", "7z ", "dd ", "rsync", "git clone",
        "baksmali", "smali", "dex2jar", "jadx", "eta-reverse", "gcc ", "g++ ", "clang",
    )

    /** 用信号量而不是可重入锁：信号量允许任意线程释放，残留时才能被兜底回收。 */
    private val slot = Semaphore(1, true)

    /** 持有令牌：0 表示空闲。每次成功获取槽位都会自增，释放时必须 CAS 回 0。 */
    private val ownerToken = AtomicLong(0L)

    @Volatile
    private var ownerThread: Thread? = null

    @Volatile
    private var acquiredAt: Long = 0L

    fun isHeavy(command: String): Boolean {
        val text = command.lowercase()
        return heavyPatterns.any { pattern -> text.contains(pattern) }
    }

    /** 残留自检：持锁线程已死或持锁过久，就强制把槽位放回去。 */
    private fun releaseIfStale() {
        if (slot.availablePermits() > 0) return
        val token = ownerToken.get()
        if (token == 0L) return
        val owner = ownerThread
        val ownerGone = owner != null && !owner.isAlive
        val heldTooLong = acquiredAt > 0L && System.currentTimeMillis() - acquiredAt > STALE_HOLD_MS
        if (!ownerGone && !heldTooLong) return
        // 先抢占令牌：抢不到说明原持有者正在正常收尾，交给它的 finally 释放。
        if (!ownerToken.compareAndSet(token, 0L)) return
        ownerThread = null
        acquiredAt = 0L
        slot.release()
        EtaTrace.log(
            "heavy.stale-release",
            "检测到重任务槽位残留（owner=${owner?.name.orEmpty()} 已死=$ownerGone 超时=$heldTooLong），已强制释放",
        )
    }

    /** 只释放自己那一次持有；令牌已被残留自检回收时直接返回，绝不重复 release。 */
    private fun release(token: Long) {
        if (!ownerToken.compareAndSet(token, 0L)) return
        ownerThread = null
        acquiredAt = 0L
        slot.release()
    }

    fun <T> guarded(
        command: String,
        waitMs: Long = TOOL_WAIT_MS,
        onNotice: ((String) -> Unit)? = null,
        timeoutMessage: String = TIMEOUT_SLOT_MESSAGE,
        block: () -> T,
    ): T {
        if (!isHeavy(command)) return block()
        releaseIfStale()
        val deadline = System.currentTimeMillis() + waitMs
        var noticed = false
        var blockedByMemory = false
        while (true) {
            val tight = AgentMemoryGate.tier() >= AgentMemoryGate.TIER_QUEUE
            if (!tight && slot.tryAcquire(POLL_MS, TimeUnit.MILLISECONDS)) break
            blockedByMemory = tight
            if (!noticed) {
                noticed = true
                val notice = if (tight) {
                    "内存紧张（${AgentMemoryGate.describe()}），本条重任务已排队等待"
                } else {
                    "当前有编译在跑，本条已排队，结束后自动执行"
                }
                EtaTrace.log("heavy.queue", "$notice：${command.take(60)}")
                onNotice?.invoke(notice)
            }
            if (System.currentTimeMillis() >= deadline) {
                EtaTrace.log(
                    "heavy.reject",
                    "等待 ${waitMs / 1000}s 未获槽位（内存紧张=$blockedByMemory）：${command.take(60)}",
                )
                throw IllegalStateException(
                    if (blockedByMemory) TIMEOUT_MEMORY_MESSAGE else timeoutMessage,
                )
            }
            if (tight) Thread.sleep(POLL_MS)
        }
        // 先占令牌再公布 owner：残留自检看到令牌却看不到 owner/时间时会直接放行。
        val token = ownerToken.incrementAndGet()
        ownerThread = Thread.currentThread()
        acquiredAt = System.currentTimeMillis()
        EtaTrace.log("heavy.start", command.take(80))
        return try {
            block()
        } finally {
            // 正常结束、异常中断、协作取消都只走这一次释放。
            release(token)
            EtaTrace.log("heavy.end", command.take(80))
        }
    }
}
