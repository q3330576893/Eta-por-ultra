package io.github.mangi.eta.agent.mcp.server

import android.app.Application
import android.content.Intent
import android.app.Service
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 前台服务：启动令牌校验与按 startId 停止。 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [33, 34], application = Application::class)
class McpServerForegroundServiceTest {

    @Test
    fun startWithoutMatchingTokenIsStoppedByStartIdAndNotSticky() {
        val controller = Robolectric.buildService(McpServerForegroundService::class.java)
        val service = controller.create().get()
        try {
            val startId = 17
            val intent = Intent(service, McpServerForegroundService::class.java)
            val result = service.onStartCommand(intent, 0, startId)
            assertEquals(Service.START_NOT_STICKY, result)
            assertTrue(shadowOf(service).isStoppedBySelf)
            assertEquals(startId, shadowOf(service).stopSelfId)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun createdServicePublishesForegroundNotification() {
        val controller = Robolectric.buildService(McpServerForegroundService::class.java)
        val service = controller.create().get()
        try {
            val notification = shadowOf(service).lastForegroundNotification
            assertTrue(notification != null)
        } finally {
            controller.destroy()
        }
    }
}
