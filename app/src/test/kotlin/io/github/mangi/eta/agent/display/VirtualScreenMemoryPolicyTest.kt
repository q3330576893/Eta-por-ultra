package io.github.mangi.eta.agent.display

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 灵屏多开内存档位纯 JVM 用例（ETA2-022）。
 * 不碰 Android 上下文、不读 meminfo，只断言档位取值与准入判据。
 */
class VirtualScreenMemoryPolicyTest {

    @Test
    fun tierBreaksFollowTotalRamBuckets() {
        val gb = VirtualScreenMemoryTier.GIGABYTE_BYTES
        assertEquals(VirtualScreenMemoryTier.LOW, VirtualScreenMemoryTier.forTotalBytes(2 * gb))
        // 4GB 整落在中配（<4GB 才算低配）。
        assertEquals(VirtualScreenMemoryTier.NORMAL, VirtualScreenMemoryTier.forTotalBytes(4 * gb))
        assertEquals(VirtualScreenMemoryTier.NORMAL, VirtualScreenMemoryTier.forTotalBytes((7.9 * gb).toLong()))
        // 8GB 整起算高配。
        assertEquals(VirtualScreenMemoryTier.HIGH, VirtualScreenMemoryTier.forTotalBytes(8 * gb))
        assertEquals(VirtualScreenMemoryTier.HIGH, VirtualScreenMemoryTier.forTotalBytes(16 * gb))
        // 总内存读不到：按中配兜底，不直接拦。
        assertEquals(VirtualScreenMemoryTier.NORMAL, VirtualScreenMemoryTier.forTotalBytes(0))
        assertEquals(VirtualScreenMemoryTier.NORMAL, VirtualScreenMemoryTier.forTotalBytes(-1))
    }

    @Test
    fun tierProfilesMatchMemoryGoals() {
        assertEquals(1, VirtualScreenMemoryTier.LOW.maxSessions)
        assertEquals(720, VirtualScreenMemoryTier.LOW.defaultWidth)
        assertEquals(1600, VirtualScreenMemoryTier.LOW.defaultHeight)
        assertEquals(30, VirtualScreenMemoryTier.LOW.refreshHzCap)

        assertEquals(3, VirtualScreenMemoryTier.NORMAL.maxSessions)
        assertEquals(1080, VirtualScreenMemoryTier.NORMAL.defaultWidth)
        assertEquals(2400, VirtualScreenMemoryTier.NORMAL.defaultHeight)
        assertEquals(60, VirtualScreenMemoryTier.NORMAL.refreshHzCap)

        assertEquals(6, VirtualScreenMemoryTier.HIGH.maxSessions)
        assertEquals(1440, VirtualScreenMemoryTier.HIGH.defaultWidth)
        assertEquals(3168, VirtualScreenMemoryTier.HIGH.defaultHeight)
        assertEquals(90, VirtualScreenMemoryTier.HIGH.refreshHzCap)
    }

    @Test
    fun admitChecksSessionLimitBeforeFreeMemory() {
        // 低配：还没开屏，空闲内存达标 → 放行。
        val ok = VirtualScreenMemoryPolicy.admit(VirtualScreenMemoryTier.LOW, 0, 1500)
        assertTrue(ok.allowed)
        assertEquals(VirtualScreenMemoryPolicy.REASON_OK, ok.reason)

        // 低配：已经开到上限 → 屏数拒绝，不再看内存。
        val limit = VirtualScreenMemoryPolicy.admit(VirtualScreenMemoryTier.LOW, 1, 9000)
        assertFalse(limit.allowed)
        assertEquals(VirtualScreenMemoryPolicy.REASON_SESSION_LIMIT, limit.reason)

        // 低配：屏数没满但空闲不够 → 内存拒绝。
        val lowMem = VirtualScreenMemoryPolicy.admit(VirtualScreenMemoryTier.LOW, 0, 1499)
        assertFalse(lowMem.allowed)
        assertEquals(VirtualScreenMemoryPolicy.REASON_LOW_MEMORY, lowMem.reason)

        // 高配：5 屏、空闲 1GB 达标 → 放行；6 屏 → 上限拒绝。
        val high = VirtualScreenMemoryPolicy.admit(VirtualScreenMemoryTier.HIGH, 5, 1000)
        assertTrue(high.allowed)
        val highLimit = VirtualScreenMemoryPolicy.admit(VirtualScreenMemoryTier.HIGH, 6, 9000)
        assertFalse(highLimit.allowed)
        assertEquals(VirtualScreenMemoryPolicy.REASON_SESSION_LIMIT, highLimit.reason)
    }

    @Test
    fun parseMemKbReadsTotalAndAvailableLines() {
        val lines = listOf(
            "MemTotal:        7823456 kB",
            "MemFree:         1234567 kB",
            "MemAvailable:    3456789 kB",
            "Buffers:         12345 kB",
        )
        val (totalKb, availableKb) = VirtualScreenMemoryPolicy.parseMemKb(lines)
        assertEquals(7823456L, totalKb)
        assertEquals(3456789L, availableKb)
    }

    @Test
    fun parseMemKbDefaultsMissingLinesToZero() {
        val (totalKb, availableKb) = VirtualScreenMemoryPolicy.parseMemKb(emptyList())
        assertEquals(0L, totalKb)
        assertEquals(0L, availableKb)
    }

    @Test
    fun admitOrDefaultAllowsWhenMeminfoUnreadableInsteadOfTreatingAvailableAsZero() {
        // 读不到 /proc/meminfo（缺文件、缺行、格式坏）：按保守放行，不把可用内存当 0 直接拒开。
        val empty = VirtualScreenMemoryPolicy.admitOrDefault(emptyList(), 0)
        assertTrue(empty.allowed)
        assertEquals(VirtualScreenMemoryPolicy.REASON_OK, empty.reason)

        val missingAvailable = VirtualScreenMemoryPolicy.admitOrDefault(
            listOf("MemTotal:        7823456 kB"), 0,
        )
        assertTrue(missingAvailable.allowed)

        val malformed = VirtualScreenMemoryPolicy.admitOrDefault(
            listOf("MemTotal:        not-a-number kB", "MemAvailable:    ?? kB"), 0,
        )
        assertTrue(malformed.allowed)
    }

    @Test
    fun admitOrDefaultStillDeniesWhenAvailableGenuinelyLow() {
        // 7.8GB 落在中配（阈值 1200MB）：空闲 1199MB 应拒绝（low_memory）。
        val lines = listOf(
            "MemTotal:        7823456 kB",
            "MemAvailable:    ${1199 * 1024} kB",
        )
        val denied = VirtualScreenMemoryPolicy.admitOrDefault(lines, 0)
        assertFalse(denied.allowed)
        assertEquals(VirtualScreenMemoryPolicy.REASON_LOW_MEMORY, denied.reason)
    }
}
