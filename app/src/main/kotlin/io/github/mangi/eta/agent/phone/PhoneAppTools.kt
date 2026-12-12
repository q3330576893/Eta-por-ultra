package io.github.mangi.eta.agent.phone

import android.content.Context
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.DeviceToolContract
import org.json.JSONObject

internal class PhoneAppTools(
    private val context: Context,
    private val root: BoundedRootCommandExecutor,
    private val rootAvailable: () -> Boolean,
    private val colorOs: () -> Boolean,
) {
    fun execute(tool: String, arguments: JSONObject): JSONObject? {
        if (tool !in PhoneOperation.tools) return null
        val calendar = tool.contains("calendar")
        val system =
            tool in NativePersonalQueries.sources.keys ||
                tool in
                    setOf(
                        "get_night_light",
                        "get_mobile_data",
                        "set_night_light",
                        "set_mobile_data",
                        "get_hotspot",
                        "set_hotspot",
                        "set_sound_mode",
                    )
        if (tool == "set_sound_mode" && !rootAvailable())
            return PhoneOperations.execute(context, tool, arguments)
        // 闹钟不再按厂商白名单丢弃：无论是否 ColorOS，都先尝试厂商直写/直读通道，
        // 有 Root 走 root 子进程，无 Root 走应用内 Provider。
        if (tool in ALARM_TOOLS) {
            val native =
                if (rootAvailable()) executeRoot(tool, arguments)
                else PhoneOperations.execute(context, tool, arguments)
            // 接口明确不可用（不支持 / 无权限 / 通道没回话）时返回 null，让上层继续试后备的
            // 本地时钟库读取；真正读到数据（哪怕空列表）或业务上被拒绝（找不到目标、参数错）
            // 都直接返回，不再回退。
            return if (!native.optBoolean("ok") && native.optString("code") in ALARM_UNAVAILABLE_CODES) null
            else native
        }
        if (!calendar && !system && !colorOs())
            return PhoneOperation.failure("DEVICE_UNSUPPORTED", "当前设备没有兼容的一方应用接口")
        if (calendar && hasCalendarAccess(tool in PhoneOperation.writes))
            return PhoneOperations.execute(context, tool, arguments)
        if (!rootAvailable())
            return PhoneOperation.failure(
                if (calendar) "CALENDAR_PERMISSION_REQUIRED" else "ROOT_REQUIRED",
                if (calendar) "请在权限健康页授予日历读取和写入权限" else "此一方应用接口需要 Root",
            )
        return executeRoot(tool, arguments)
    }

    fun executeVivoPersonal(tool: String, arguments: JSONObject): JSONObject {
        if (!rootAvailable()) return PhoneOperation.failure("ROOT_REQUIRED", "vivo 个人数据接口需要 Root")
        return executeRoot(tool, arguments, "vivo_personal")
    }

    private fun executeRoot(tool: String, arguments: JSONObject, backend: String? = null): JSONObject {
        val request =
            JSONObject()
                .put("version", 1)
                .put("tool", tool)
                .put("user_id", DeviceToolContract.appUserId(context))
                .put("arguments", arguments)
        backend?.let { request.put("backend", it) }
        val command =
            "CLASSPATH=${DeviceToolContract.quote(context.applicationInfo.sourceDir)} app_process /system/bin io.github.mangi.eta.agent.phone.PhoneCommandMain"
        val result =
            root.execute(
                command,
                timeoutMillis = 25000,
                maxOutputBytes = 768 * 1024,
                input = request.toString().toByteArray(Charsets.UTF_8),
            )
        if (!result.ok || result.truncated)
            return PhoneOperation.failure(
                    result.errorCode.ifBlank { "PHONE_OPERATION_UNCONFIRMED" },
                    "原生操作通道未返回完整结果，请先核对状态",
                )
                .put("status", if (tool in PhoneOperation.writes) "unconfirmed" else "failed")
                .put("verified", false)
        val payload =
            result.stdout
                .lineSequence()
                .singleOrNull { it.startsWith(PhoneCommandMain.MARKER) }
                ?.removePrefix(PhoneCommandMain.MARKER)
                ?: return PhoneOperation.failure("PHONE_OPERATION_UNCONFIRMED", "未收到可验证的操作结果")
                    .put("status", "unconfirmed")
        return try {
            JSONObject(payload)
        } catch (_: org.json.JSONException) {
            PhoneOperation.failure("PHONE_OPERATION_UNCONFIRMED", "操作结果格式不完整")
                .put("status", "unconfirmed")
        }
    }

    private fun hasCalendarAccess(write: Boolean) =
        io.github.mangi.eta.agent.device.CalendarPermissions.granted(context, write)

    companion object {
        /** 闹钟五个工具：不参与厂商白名单拦截。 */
        internal val ALARM_TOOLS = setOf(
            "list_alarms",
            "set_alarm",
            "update_alarm_time",
            "set_alarm_enabled",
            "delete_alarm",
        )

        /**
         * 闹钟通道「接口不可用」的错误码：命中后返回 null，上层继续走后备的本地时钟库读取。
         * 业务错误（ALARM_NOT_FOUND / INVALID_ARGUMENT / CLOCK_OPERATION_REJECTED 等）
         * 不在此列，直接把结果回给模型。
         */
        internal val ALARM_UNAVAILABLE_CODES = setOf(
            "DEVICE_UNSUPPORTED",
            "CLOCK_UNAVAILABLE",
            "CLOCK_RESULT_UNCONFIRMED",
            "CLOCK_PROTOCOL_UNSUPPORTED",
            "PHONE_ACCESS_DENIED",
            "PHONE_OPERATION_FAILED",
            "PHONE_OPERATION_UNCONFIRMED",
            "PERSONAL_DATA_UNAVAILABLE",
            "PHONE_PROVIDER_UNAVAILABLE",
        )
    }
}
