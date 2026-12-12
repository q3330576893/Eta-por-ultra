package io.github.mangi.eta.agent.display

/**
 * 灵屏多开内存档位（ETA2-022）。
 *
 * 这一段是纯逻辑：不碰 Android 上下文、不读文件、不起线程，方便在纯 JVM 单测里
 * 逐档断言「最多几屏 / 默认分辨率 / 帧率上限 / 空闲回收判据」。
 *
 * 档位按设备总内存划分，可用内存只做二次把关；读取 / 解析 meminfo 的代码留在
 * [VirtualScreenSession] 里，这里只收数字。
 */
internal enum class VirtualScreenMemoryTier(
    /** 同时允许存在的灵屏数量上限。 */
    val maxSessions: Int,
    /** 未显式传宽高时的默认采集宽度（px）。 */
    val defaultWidth: Int,
    /** 未显式传宽高时的默认采集高度（px）。 */
    val defaultHeight: Int,
    /** 合成刷新率上限（Hz），低配压到 30 以省 CPU / 内存。 */
    val refreshHzCap: Int,
    /** 开新屏时要求的最低可用内存（MB），低于此值拒绝。 */
    val minFreeMemMb: Long,
) {
    /** 低配（≤4GB）：只开一屏，720×1600，30Hz，预留 1.5GB 空闲。 */
    LOW(1, 720, 1600, 30, 1500),

    /** 中配（4–8GB）：最多三屏，1080×2400，60Hz，预留 1.2GB 空闲。 */
    NORMAL(3, 1080, 2400, 60, 1200),

    /** 高配（>8GB）：最多六屏，1440×3168，90Hz，预留 1GB 空闲。 */
    HIGH(6, 1440, 3168, 90, 1000);

    companion object {
        const val GIGABYTE_BYTES = 1_073_741_824L

        /** 总内存未知（0 或负数）时按中配兜底，不直接拦正常流程。 */
        fun forTotalBytes(totalBytes: Long): VirtualScreenMemoryTier {
            if (totalBytes <= 0) return NORMAL
            return when {
                totalBytes < 4 * GIGABYTE_BYTES -> LOW
                totalBytes < 8 * GIGABYTE_BYTES -> NORMAL
                else -> HIGH
            }
        }
    }
}

/** 准入结论：[allowed] 为 false 时 [reason] 说明是撞了屏数上限还是可用内存不足。 */
internal data class VirtualScreenAdmission(
    val allowed: Boolean,
    val tier: VirtualScreenMemoryTier,
    val reason: String,
) {
    val denied: Boolean get() = !allowed
}

internal object VirtualScreenMemoryPolicy {
    const val REASON_OK = "ok"
    const val REASON_SESSION_LIMIT = "session_limit"
    const val REASON_LOW_MEMORY = "low_memory"

    /**
     * 判当前能不能再开一块屏。
     *
     * @param tier 按总内存算出的档位
     * @param existingCount 当前已存在的灵屏数量
     * @param availableMemMb 当前可用内存（MB）
     */
    fun admit(
        tier: VirtualScreenMemoryTier,
        existingCount: Int,
        availableMemMb: Long,
    ): VirtualScreenAdmission {
        if (existingCount >= tier.maxSessions) {
            return VirtualScreenAdmission(false, tier, REASON_SESSION_LIMIT)
        }
        if (availableMemMb < tier.minFreeMemMb) {
            return VirtualScreenAdmission(false, tier, REASON_LOW_MEMORY)
        }
        return VirtualScreenAdmission(true, tier, REASON_OK)
    }

    /**
     * 带兜底的准入：meminfo 读不到（缺文件 / 缺行 / 格式坏）时按保守放行，
     * 不再把可用内存当 0 直接拒开。读到了再按档位 + 可用内存二次把关。
     */
    fun admitOrDefault(lines: List<String>, existingCount: Int): VirtualScreenAdmission {
        val (totalKb, availableKb) = parseMemKb(lines)
        val tier = VirtualScreenMemoryTier.forTotalBytes(totalKb * 1024L)
        if (lines.isEmpty() || availableKb <= 0L) {
            return VirtualScreenAdmission(true, tier, REASON_OK)
        }
        return admit(tier, existingCount, availableKb / 1024)
    }

    /**
     * 解析 /proc/meminfo 文本，返回 MemTotal 与 MemAvailable（kB）。
     * 缺行 / 格式坏掉时对应字段返回 0，由调用方按兜底档位处理，不在这里抛异常。
     */
    fun parseMemKb(lines: List<String>): Pair<Long, Long> {
        var total = 0L
        var available = 0L
        for (line in lines) {
            when {
                line.startsWith("MemTotal:") -> total = readKb(line)
                line.startsWith("MemAvailable:") -> available = readKb(line)
            }
        }
        return total to available
    }

    private fun readKb(line: String): Long =
        line.split(Regex("\\s+")).filter { it.isNotBlank() }.getOrNull(1)?.toLongOrNull() ?: 0L
}
