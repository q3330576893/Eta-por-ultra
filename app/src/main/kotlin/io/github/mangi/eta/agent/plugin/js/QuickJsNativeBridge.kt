package io.github.mangi.eta.agent.plugin.js

import java.util.concurrent.atomic.AtomicBoolean

/**
 * QuickJS-NG 原生库 JNI 桥接。
 *
 * 设计约束：
 * 1. 惰性加载：只在首次真正需要执行 JS 时才调用 [System.loadLibrary]，
 *    避免纯 JVM 单元测试或未打包 .so 的变体在类初始化阶段就触发 UnsatisfiedLinkError。
 * 2. 失败不抛：加载失败只记录到 [loadError]，对外通过 [isAvailable] 返回 Boolean，
 *    使插件子系统在缺少 `libeta_quickjs.so` 时优雅降级（插件入口报可读错误），而不是让进程崩溃。
 * 3. 符号与参考实现保持一致，原生侧导出：
 *    `Java_io_github_mangi_eta_agent_plugin_js_QuickJsNativeBridge_nativeCreate`
 *    `..._nativeDestroy` / `..._nativeSetTimeoutMs` / `..._nativeEval` / `..._nativeCheckSyntax`。
 *    因此本文件的包名、类名、方法名不可重命名，否则 JNI 链接会失败。
 */
internal object QuickJsNativeBridge {
    /** 原生库名，对应 jniLibs/<abi>/libeta_quickjs.so。 */
    const val LIBRARY_NAME = "eta_quickjs"

    /**
     * JS 侧 `__eta_host_call(method, argsJson)` 的宿主实现契约。
     *
     * 实现方（agent.plugin.runtime.PluginHostBridge，由并行任务移植）负责权限门控、
     * 存储/文件隔离与同步网络请求；本包只持有接口引用，不依赖任何具体实现类。
     * 返回值为 JSON 信封字符串，约定：`{"ok":true,"value":...}` 或 `{"ok":false,"error":"..."}`。
     */
    interface HostBridge {
        fun call(method: String, argsJson: String): String
    }

    private val loaded = AtomicBoolean(false)
    private val loadLock = Any()

    @Volatile
    private var loadError: Throwable? = null

    /** 是否可用；等价于 [ensureLoaded]，供外部做能力探测。 */
    fun isAvailable(): Boolean = ensureLoaded()

    /**
     * 确保原生库已加载。
     *
     * 成功返回 true；失败返回 false 并缓存异常，后续调用直接短路，不重复尝试、不抛异常。
     */
    fun ensureLoaded(): Boolean {
        if (loaded.get()) return true
        if (loadError != null) return false
        return synchronized(loadLock) {
            if (loaded.get()) return@synchronized true
            if (loadError != null) return@synchronized false
            try {
                System.loadLibrary(LIBRARY_NAME)
                loaded.set(true)
                true
            } catch (t: Throwable) {
                // 典型情况：UnsatisfiedLinkError（.so 未打包 / ABI 不匹配）
                loadError = t
                false
            }
        }
    }

    /** 加载失败原因（可读字符串）；未失败时返回 null。 */
    fun unavailableReason(): String? = loadError?.let { err ->
        val detail = err.message?.takeIf { it.isNotBlank() }
        if (detail != null) {
            "${err::class.java.simpleName}: $detail"
        } else {
            err::class.java.simpleName
        }
    }

    /** 加载失败原因的默认降级文案，供 UI / 工具结果直接展示。 */
    fun degradationHint(): String =
        "QuickJS 原生库不可用（${unavailableReason() ?: "libeta_quickjs.so 未打包"}），" +
            "插件 JS 能力已降级：安装与静态面板仍可用，入口脚本与插件工具将返回可读错误。"

    external fun nativeCreate(memoryLimitBytes: Long, maxStackSizeBytes: Long): Long

    external fun nativeDestroy(handle: Long)

    external fun nativeSetTimeoutMs(handle: Long, timeoutMs: Long)

    external fun nativeEval(handle: Long, code: String, filename: String, bridge: HostBridge?): String?

    external fun nativeCheckSyntax(code: String, filename: String): String?
}
