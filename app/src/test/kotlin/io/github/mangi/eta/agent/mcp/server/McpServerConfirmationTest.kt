package io.github.mangi.eta.agent.mcp.server

import android.app.Application
import android.app.NotificationManager
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** 等待中的确认必须使用互不重复的通知编号，且只取消自己那条。 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [33, 34], application = Application::class)
class McpServerConfirmationTest {

    private lateinit var context: android.content.Context
    private lateinit var manager: NotificationManager

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        manager = context.getSystemService(NotificationManager::class.java)
        shadowOf(manager).setNotificationsEnabled(true)
        McpServerConfirmation.reset()
    }

    @Test
    fun concurrentRequestsGetDistinctNotificationIds() {
        val first = McpServerConfirmation.nextNotificationId()
        val second = McpServerConfirmation.nextNotificationId()
        assertTrue("编号不能相同", first != second)
        assertTrue("编号必须在合法通知 ID 区间内", first in 21_000..2_147_483_000)
        assertTrue("编号必须在合法通知 ID 区间内", second in 21_000..2_147_483_000)
    }

    @Test
    fun twoPendingConfirmationsPostAndCancelIndependently() {
        val outcomes = listOf(
            AtomicReference<McpServerConfirmation.Outcome?>(null),
            AtomicReference<McpServerConfirmation.Outcome?>(null),
        )
        val started = CountDownLatch(2)
        val threads = outcomes.map { outcome ->
            Thread {
                started.countDown()
                outcome.set(McpServerConfirmation.request(context, "agent-pc", "tap", McpExposureTier.SCREEN))
            }.apply { start() }
        }
        started.await(5, TimeUnit.SECONDS)

        // 两条都挂起等待用户裁决，通知并存且编号互不相同
        val deadline = System.currentTimeMillis() + 5_000
        while (McpServerConfirmation.pendingRequestIds().size < 2 && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        assertEquals("两条确认都应在等待", 2, McpServerConfirmation.pendingRequestIds().size)
        val pendingIds = McpServerConfirmation.pendingRequestIds().toList()

        // 逐条批准；各自结束后只能取消自己那条通知
        pendingIds.forEach { id -> McpServerConfirmation.resolve(id, "ALLOW") }
        threads.forEach { it.join(5_000) }

        outcomes.forEach { outcome ->
            assertEquals(McpServerConfirmation.Outcome.ALLOWED, outcome.get())
        }
        assertTrue("两条通知结束后都应被取消", shadowOf(manager).allNotifications.isEmpty())
    }
}
