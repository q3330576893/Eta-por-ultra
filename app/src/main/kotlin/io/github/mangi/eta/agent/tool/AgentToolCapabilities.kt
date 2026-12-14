package io.github.mangi.eta.agent.tool

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityService
import io.github.mangi.eta.agent.accessibility.AccessibilityProtectionClient
import io.github.mangi.eta.agent.device.AgentNotificationHistoryService
import io.github.mangi.eta.agent.device.RootAccessState
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.display.VirtualScreenRoutingPolicy
import java.util.Locale
import org.json.JSONArray

/** 每轮冻结的运行条件；不包含用户开关，也不触发授权请求。 */
internal data class AgentToolCapabilities(
    val rootAvailable: Boolean,
    val rootState: RootAccessState? = null,
    val lsposedAvailable: Boolean = false,
    val accessibilityAvailable: Boolean = true,
    val accessibilityRecoveryAvailable: Boolean = false,
    val notificationsAllowed: Boolean = true,
    val usageAllowed: Boolean = true,
    val locationAllowed: Boolean = true,
    val colorOs: Boolean = true,
    val calendarReadable: Boolean = true,
    val calendarWritable: Boolean = true,
    val flashlightAvailable: Boolean = true,
    val hotspotAvailable: Boolean = true,
    val nfcAvailable: Boolean = true,
    val nightLightAvailable: Boolean = true,
    val vivo: Boolean = false,
    val virtualDisplayAvailable: Boolean = true,
    val virtualScreenEnabled: Boolean = false,
    val virtualScreenFallbackEnabled: Boolean = false,
    val virtualUiTreeAvailable: Boolean = true,
) {
    fun unavailableCode(name: String): String? {
        AgentConsolidatedTools.find(name)?.let { spec ->
            val codes = spec.members.map { unavailableCode(it.legacyName) }
            if (codes.any { it == null }) return null
            return codes.firstOrNull { it in PERMISSION_UNAVAILABLE_CODES }
                ?: codes.firstOrNull { it == "ROOT_REQUIRED" }
                ?: codes.firstOrNull()
        }
        if (virtualScreenEnabled && name in VirtualScreenRoutingPolicy.uiTools) {
            if (!virtualUiTreeAvailable && name in VirtualScreenRoutingPolicy.nodeTools) return "VIRTUAL_UI_TREE_UNAVAILABLE"
            if (!virtualScreenFallbackEnabled) {
                if (!rootAvailable) return "ROOT_REQUIRED"
                if (!virtualDisplayAvailable) return "DEVICE_UNSUPPORTED"
                if (name in VirtualScreenRoutingPolicy.unavailableTools) return "VIRTUAL_ACTION_UNSUPPORTED"
            }
        }
        if (name == "virtual_screen" && !virtualDisplayAvailable) return "DEVICE_UNSUPPORTED"
        if (name in FLASHLIGHT_TOOLS && !flashlightAvailable) return "DEVICE_UNSUPPORTED"
        if (name in HOTSPOT_TOOLS && !hotspotAvailable) return "DEVICE_UNSUPPORTED"
        val requirement = AgentToolRequirements.find(name) ?: return "UNKNOWN_TOOL"
        if (requirement.rootRequirement == RootRequirement.REQUIRED && !rootAvailable) return "ROOT_REQUIRED"
        if (requirement.lsposedRequirement == LsposedRequirement.REQUIRED && !lsposedAvailable) return "LSPOSED_REQUIRED"
        if (requirement.colorOs && !colorOs && !(vivo && requirement.vivoAlternative)) return "DEVICE_UNSUPPORTED"
        if (requirement.accessibility && !accessibilityAvailable && !accessibilityRecoveryAvailable &&
            !(virtualScreenEnabled && name in VirtualScreenRoutingPolicy.coordinateTools)
        ) {
            return "ACCESSIBILITY_UNAVAILABLE"
        }
        return when (requirement.systemAccess) {
            ToolSystemAccess.CALENDAR_READ -> if (rootAvailable || calendarReadable) null else "CALENDAR_PERMISSION_REQUIRED"
            ToolSystemAccess.CALENDAR_WRITE -> if (rootAvailable || calendarWritable) null else "CALENDAR_PERMISSION_REQUIRED"
            ToolSystemAccess.NONE -> null
            ToolSystemAccess.NOTIFICATIONS -> if (notificationsAllowed ||
                (rootAvailable && (name == "recent_notifications" ||
                        (name == "search_personal_orders" && colorOs)))
            ) null else "NOTIFICATION_ACCESS_REQUIRED"

            ToolSystemAccess.USAGE -> if (usageAllowed) null else "APP_USAGE_ACCESS_REQUIRED"
            ToolSystemAccess.LOCATION -> if (locationAllowed) null else "LOCATION_PERMISSION_REQUIRED"
        }
    }

    /** 带参数的精确可用性复核：归并工具按具体判别器检查对应子动作，非法判别器留给执行器返回 INVALID_ARGUMENT。 */
    fun unavailableCode(name: String, arguments: org.json.JSONObject): String? {
        if (AgentConsolidatedTools.find(name) != null) {
            return when (val resolved = AgentConsolidatedTools.resolve(name, arguments)) {
                is AgentConsolidatedTools.Resolution.Matched -> unavailableCode(resolved.legacyName)
                is AgentConsolidatedTools.Resolution.InvalidSelector -> null
            }
        }
        return unavailableCode(name)
    }

    fun project(tools: JSONArray): JSONArray {
        val rootProjected = AgentToolRequirements.project(tools, rootAvailable)
        return JSONArray().also { visible ->
            for (index in 0 until rootProjected.length()) {
                val tool = rootProjected.getJSONObject(index)
                val function = tool.getJSONObject("function")
                val name = function.getString("name")
                val projectedTool = if (AgentConsolidatedTools.find(name) != null) {
                    AgentConsolidatedTools.filterTool(tool) { member ->
                        unavailableCode(member.legacyName) == null
                    } ?: continue
                } else {
                    if (unavailableCode(name) != null) continue
                    tool
                }
                val projectedFunction = projectedTool.getJSONObject("function")
                if (virtualScreenEnabled && name in VirtualScreenRoutingPolicy.uiTools) {
                    projectedFunction.put(
                        "description",
                        projectedFunction.getString("description") + if (virtualScreenFallbackEnabled)
                            " 当前优先使用灵屏；不兼容时暂停并等待通知授权。仅用户点击允许后，本次任务才能改用主屏；切换后必须重新观察。"
                        else " 当前已启用灵屏：此工具只作用于独立 display，自动创建会话；不会操作主屏。"
                    )
                    if (name == "press_key" && !virtualScreenFallbackEnabled) projectedFunction.getJSONObject(
                        "parameters"
                    ).getJSONObject("properties")
                        .getJSONObject("button")
                        .put("enum", JSONArray().put("BACK").put("ENTER").put("PASTE"))
                    if (name in CLIPBOARD_TOOLS) {
                        projectedFunction.put(
                            "description",
                            "仅访问本次灵屏运行的临时剪贴板，不读取或修改用户系统剪贴板。"
                        )
                    }
                }
                narrowSwitchTargetsIfNeeded(projectedFunction, name)
                visible.put(projectedTool)
            }
        }
    }

    /**
     * 设备不支持 NFC / 夜间模式时把判别器 enum 收窄，避免模型挑到必然失败的动作。
     * 归并工具的 `device_info` 用的是 `switch_target`，其余仍叫 `target`。
     */
    private fun narrowSwitchTargetsIfNeeded(function: org.json.JSONObject, name: String) {
        if (nfcAvailable && nightLightAvailable) return
        val propertyKey = when (name) {
            "get_device_state", "set_device_state", "device_control" -> "target"
            "device_info" -> "switch_target"
            else -> return
        }
        val target = function.optJSONObject("parameters")
            ?.optJSONObject("properties")
            ?.optJSONObject(propertyKey)
            ?: return
        target.put(
            "enum",
            JSONArray(SystemStateControls.targets.filterNot { it == "nfc" && !nfcAvailable || it == "night_light" && !nightLightAvailable })
        )
    }

    companion object {
        private val PERMISSION_UNAVAILABLE_CODES = setOf(
            "NOTIFICATION_ACCESS_REQUIRED",
            "APP_USAGE_ACCESS_REQUIRED",
            "LOCATION_PERMISSION_REQUIRED",
            "CALENDAR_PERMISSION_REQUIRED",
        )
        /** 逐工具调用的常量集合：原先每次 unavailableCode 都新建两个 HashSet。 */
        private val FLASHLIGHT_TOOLS = setOf("get_flashlight", "set_flashlight")
        private val HOTSPOT_TOOLS = setOf("get_hotspot", "set_hotspot")
        private val DEVICE_STATE_TOOLS = setOf("get_device_state", "set_device_state")
        private val CLIPBOARD_TOOLS = setOf("set_clipboard", "get_clipboard")

        fun isVivoDevice(): Boolean = Build.MANUFACTURER.equals("vivo", ignoreCase = true)

        fun isColorOsDevice(): Boolean = Build.MANUFACTURER.lowercase(Locale.ROOT) in
                setOf("oppo", "oneplus", "realme")

        fun capture(context: Context): AgentToolCapabilities {
            val root = RootAccess.state.value
            // ETA2-007：设置页、能力面板会在主线程（组合 / onResume）调用这里，以前每次都
            // runBlocking 读 DataStore，等于主线程等磁盘。现在优先用进程内已预热的设置快照；
            // 快照还没有时：主线程直接用默认设置（只影响这一次的工具目录展示，不做磁盘等待），
            // 后台线程（运行中的工具调用）才允许同步读一次，保证灵屏开关的真实值不被默认值掩盖。
            val settings =
                io.github.mangi.eta.data.datastore.SettingsDataStore.cachedSettings()
                    ?: if (android.os.Looper.getMainLooper().isCurrentThread) {
                        io.github.mangi.eta.data.model.Settings()
                    } else {
                        kotlinx.coroutines.runBlocking {
                            io.github.mangi.eta.data.datastore.SettingsDataStore.settings()
                        }
                    }
            return AgentToolCapabilities(
                rootAvailable = root.isGranted,
                rootState = root,
                lsposedAvailable = EtaApp.serviceInstance != null,
                accessibilityAvailable = AgentAccessibilityService.isAvailable(),
                accessibilityRecoveryAvailable = EtaApp.serviceInstance != null &&
                    AccessibilityProtectionClient.isEnabled(context),
                notificationsAllowed = AgentNotificationHistoryService.isEnabled(context),
                usageAllowed = AgentPersonalContextTools.hasUsageAccess(context),
                // 读取最近位置只需要前台定位权限；后台定位不是这个工具的前置条件。
                locationAllowed = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED,
                colorOs = isColorOsDevice(),
                vivo = isVivoDevice(),
                virtualDisplayAvailable = Build.VERSION.SDK_INT >= 34,
                virtualScreenEnabled = settings.virtualScreenEnabled,
                virtualScreenFallbackEnabled = settings.virtualScreenFallbackEnabled,
                calendarReadable = io.github.mangi.eta.agent.device.CalendarPermissions.granted(context, false),
                calendarWritable = io.github.mangi.eta.agent.device.CalendarPermissions.granted(context, true),
                flashlightAvailable = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH),
                hotspotAvailable = Build.VERSION.SDK_INT >= 36,
                nfcAvailable = context.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC),
                nightLightAvailable = context.resources.getIdentifier("config_nightDisplayAvailable", "bool", "android").let { it != 0 && context.resources.getBoolean(it) },
            )
        }
    }
}
