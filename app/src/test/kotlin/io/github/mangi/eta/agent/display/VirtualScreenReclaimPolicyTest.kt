package io.github.mangi.eta.agent.display

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test


/**
 * 空闲灵屏回收判据纯 JVM 用例（ETA2-022）。
 */
class VirtualScreenReclaimPolicyTest {
    private val minuteMs = 60_000L

    @Test
    fun sessionWithActiveRunIsNeverReclaimed() {
        val now = 10 * minuteMs
        assertFalse(
            VirtualScreenReclaimPolicy.shouldReclaim(
                lastActiveAtMs = 0L,
                nowMs = now,
                hasActiveRun = true,
                timeoutMinutes = 5,
            ),
        )
        assertFalse(
            VirtualScreenReclaimPolicy.shouldReclaim(
                lastActiveAtMs = now - 100 * minuteMs,
                nowMs = now,
                hasActiveRun = true,
                timeoutMinutes = 5,
            ),
        )
    }

    @Test
    fun zeroTimeoutMeansNeverReclaim() {
        val now = 10 * minuteMs
        assertFalse(
            VirtualScreenReclaimPolicy.shouldReclaim(
                lastActiveAtMs = now - 100 * minuteMs,
                nowMs = now,
                hasActiveRun = false,
                timeoutMinutes = 0,
            ),
        )
    }

    @Test
    fun sessionWithoutActivityTimestampIsKept() {
        assertFalse(
            VirtualScreenReclaimPolicy.shouldReclaim(
                lastActiveAtMs = 0L,
                nowMs = 10 * minuteMs,
                hasActiveRun = false,
                timeoutMinutes = 5,
            ),
        )
        assertFalse(
            VirtualScreenReclaimPolicy.shouldReclaim(
                lastActiveAtMs = -1L,
                nowMs = 10 * minuteMs,
                hasActiveRun = false,
                timeoutMinutes = 5,
            ),
        )
    }

    @Test
    fun reclaimAfterIdleTimeoutBoundaries() {
        // 取一个足够晚的“现在”，保证各用例的最近活动时间都是正数（<=0 表示尚未记录，不回收）。
        val now = 60 * minuteMs
        // 刚好到点：回收。
        assertTrue(
            VirtualScreenReclaimPolicy.shouldReclaim(
                lastActiveAtMs = now - 5 * minuteMs,
                nowMs = now,
                hasActiveRun = false,
                timeoutMinutes = 5,
            ),
        )
        // 还差一点：不回收。
        assertFalse(
            VirtualScreenReclaimPolicy.shouldReclaim(
                lastActiveAtMs = now - 5 * minuteMs + 1_000,
                nowMs = now,
                hasActiveRun = false,
                timeoutMinutes = 5,
            ),
        )
        // 超过时长：回收。
        assertTrue(
            VirtualScreenReclaimPolicy.shouldReclaim(
                lastActiveAtMs = now - 20 * minuteMs,
                nowMs = now,
                hasActiveRun = false,
                timeoutMinutes = 5,
            ),
        )
    }

    @Test
    fun clockGoingBackwardsDoesNotReclaim() {
        val now = 10 * minuteMs
        assertFalse(
            VirtualScreenReclaimPolicy.shouldReclaim(
                lastActiveAtMs = now + minuteMs,
                nowMs = now,
                hasActiveRun = false,
                timeoutMinutes = 5,
            ),
        )
    }

    @Test
    fun negativeTimeoutFallsBackToDefaultTenMinutes() {
        val now = 20 * minuteMs
        // 负数按兜底 10 分钟算：9 分钟前不回收。
        assertFalse(
            VirtualScreenReclaimPolicy.shouldReclaim(
                lastActiveAtMs = now - 9 * minuteMs,
                nowMs = now,
                hasActiveRun = false,
                timeoutMinutes = -1,
            ),
        )
        // 11 分钟前回收。
        assertTrue(
            VirtualScreenReclaimPolicy.shouldReclaim(
                lastActiveAtMs = now - 11 * minuteMs,
                nowMs = now,
                hasActiveRun = false,
                timeoutMinutes = -1,
            ),
        )
    }
}
