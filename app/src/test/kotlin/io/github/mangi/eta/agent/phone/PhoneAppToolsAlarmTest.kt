package io.github.mangi.eta.agent.phone

import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.core.AgentLogger
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 闹钟通道与后备读取路径对齐（ETA2-022 闹钟部分，P2-A）。
 *
 * 旧回归：闹钟这一步无论成败都返回非空结果，上层再也不会走“读本地时钟数据”的后备路径。
 * 现在：厂商接口明确不可用（不支持 / 无权限 / 通道没回话）时返回 null，让上层继续试后备；
 * 真正读到数据（哪怕空列表）或业务被拒绝（找不到目标、参数错）都直接返回，不回退。
 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36])
class PhoneAppToolsAlarmTest {
    private val context get() = RuntimeEnvironment.getApplication()

    private fun tools(rootAvailable: Boolean, colorOs: Boolean) =
        PhoneAppTools(
            context,
            BoundedRootCommandExecutor(NoOpLogger, rootAvailable = { rootAvailable }),
            rootAvailable = { rootAvailable },
            colorOs = { colorOs },
        )

    @Test
    fun listAlarmsFallsThroughToFallbackWhenChannelUnavailableOnNonColorOs() {
        val tools = tools(rootAvailable = false, colorOs = false)
        // 读闹钟：本机没有 OPlus 接口，返回 null，上层继续走后备的本地时钟库读取。
        assertNull("list_alarms 接口不可用时应返回 null 以走后备路径", tools.execute("list_alarms", JSONObject()))
    }

    @Test
    fun listAlarmsFallsThroughToFallbackOnColorOsWithoutRoot() {
        val tools = tools(rootAvailable = false, colorOs = true)
        assertNull("list_alarms 无 Root 且通道不可用时应返回 null", tools.execute("list_alarms", JSONObject()))
    }

    @Test
    fun writeAlarmBadArgsReturnBusinessErrorInsteadOfNull() {
        val tools = tools(rootAvailable = false, colorOs = false)
        // 写工具缺参数属于业务错误：必须把错误结果回给模型，不能被吞成“不可用”回退。
        for (tool in PhoneAppTools.ALARM_TOOLS - "list_alarms") {
            val result = tools.execute(tool, JSONObject())
            assertNotNull("$tool 业务失败不应返回 null", result)
            val json = JSONObject(result!!.toString())
            assertFalse(json.getBoolean("ok"))
            assertEquals("$tool 应报参数错误", "INVALID_ARGUMENT", json.optString("code"))
        }
    }

    @Test
    fun unavailableCodeSetCoversInterfaceDownFailures() {
        // 业务错误不在兜底集合里；接口不可用类错误才允许回退。
        assertNotNull(PhoneAppTools.ALARM_UNAVAILABLE_CODES)
        assertEquals(
            setOf(
                "DEVICE_UNSUPPORTED",
                "CLOCK_UNAVAILABLE",
                "CLOCK_RESULT_UNCONFIRMED",
                "CLOCK_PROTOCOL_UNSUPPORTED",
                "PHONE_ACCESS_DENIED",
                "PHONE_OPERATION_FAILED",
                "PHONE_OPERATION_UNCONFIRMED",
                "PERSONAL_DATA_UNAVAILABLE",
                "PHONE_PROVIDER_UNAVAILABLE",
            ),
            PhoneAppTools.ALARM_UNAVAILABLE_CODES,
        )
    }

    @Test
    fun unrelatedToolsStillFollowDeviceGate() {
        val tools = tools(rootAvailable = false, colorOs = false)
        // create_note 既不是日历、也不在系统开关集、更不是闹钟：非 ColorOS 仍应被拦在门外。
        val result = tools.execute("create_note", JSONObject().put("content", "正文"))
        assertNotNull(result)
        assertEquals("DEVICE_UNSUPPORTED", JSONObject(result!!.toString()).getString("code"))
    }

    private object NoOpLogger : AgentLogger {
        override fun debug(message: () -> String) = Unit
        override fun info(message: String) = Unit
        override fun warn(message: String) = Unit
        override fun error(message: String, throwable: Throwable?) = Unit
    }
}
