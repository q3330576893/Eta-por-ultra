package io.github.mangi.eta.agent.plugin.js

import org.json.JSONObject

/**
 * 一次 JS 求值的结果信封。
 *
 * 所有失败路径都必须落到 [error] 的可读字符串上（包含异常类名与消息），
 * 不允许把 Throwable 直接抛给插件 UI 或模型工具层。
 */
internal data class JsEvalResult(
    val ok: Boolean,
    val valueJson: String? = null,
    val error: String? = null,
    /** 是否因为超时/中断被原生中断器打断。 */
    val interrupted: Boolean = false,
) {
    companion object {
        fun failure(message: String, interrupted: Boolean = false): JsEvalResult =
            JsEvalResult(ok = false, error = message, interrupted = interrupted)
    }
}

internal data class JsSyntaxResult(
    val ok: Boolean,
    val error: String? = null,
)

/**
 * 可测试的 JS 沙箱执行接口。
 *
 * 目标仓库只提供接口与 QuickJS 桥接所需的最小实现；宿主能力（权限、存储、文件、网络）
 * 由 `agent.plugin.runtime.PluginHostBridge` 通过 [QuickJsNativeBridge.HostBridge] 注入，
 * 本包不 import 任何 runtime 层的具体类。
 */
internal interface PluginJsEngine {
    /** 原生库是否可用；为 false 时调用方应走降级路径。 */
    val isNativeAvailable: Boolean

    /**
     * 打开一次 JS 会话：创建 runtime → 注入宿主胶水 → 执行 [block] → 销毁 runtime。
     *
     * @param memoryLimitBytes 单会话内存上限（字节），透传给原生 `JS_SetMemoryLimit`。
     * @param maxStackBytes 单会话栈上限（字节），透传给原生 `JS_SetMaxStackSize`。
     */
    fun runSession(
        memoryLimitBytes: Long = DEFAULT_MEMORY_LIMIT_BYTES,
        maxStackBytes: Long = DEFAULT_MAX_STACK_BYTES,
        block: (PluginJsSession) -> Unit,
    )

    /** 语法检查；原生库不可用时返回 ok=true（视为跳过检查，避免阻塞安装流程）。 */
    fun checkSyntax(code: String, filename: String): JsSyntaxResult

    /**
     * 不抛异常的 [runSession]：任何失败都折叠为可读错误字符串。
     *
     * @return null 表示执行成功，否则为可直接展示的错误文案。
     */
    fun runSessionSafely(
        memoryLimitBytes: Long = DEFAULT_MEMORY_LIMIT_BYTES,
        maxStackBytes: Long = DEFAULT_MAX_STACK_BYTES,
        block: (PluginJsSession) -> Unit,
    ): String? = runCatching {
        runSession(memoryLimitBytes, maxStackBytes, block)
    }.exceptionOrNull()?.let { PluginJsEngine.describeFailure(it) }

    companion object {
        const val DEFAULT_MEMORY_LIMIT_BYTES = 16L * 1024L * 1024L
        const val DEFAULT_MAX_STACK_BYTES = 1024L * 1024L
        const val DEFAULT_UI_TIMEOUT_MS = 3_000L
        const val DEFAULT_TOOL_TIMEOUT_MS = 15_000L

        /** 超时上限，防止调用方传入超大值导致 JS 长时间占用主线程/工作线程。 */
        const val MAX_TIMEOUT_MS = 60_000L

        /** 把任意异常折叠成可读错误字符串（含异常类名，便于定位 .so 缺失与脚本错误）。 */
        fun describeFailure(error: Throwable): String {
            val message = error.message?.takeIf { it.isNotBlank() }
                ?: error.cause?.message?.takeIf { it.isNotBlank() }
            return if (message != null) {
                "${error::class.java.simpleName}: $message"
            } else {
                error::class.java.simpleName
            }
        }
    }
}

/**
 * 单次会话句柄：同一个 QuickJS runtime 内多次 [eval] 共享全局对象与已注册工具。
 */
internal interface PluginJsSession {
    fun eval(
        code: String,
        filename: String,
        bridge: QuickJsNativeBridge.HostBridge?,
        timeoutMs: Long = PluginJsEngine.DEFAULT_UI_TIMEOUT_MS,
    ): JsEvalResult
}

/**
 * 全同步阻塞模型的 JS 宿主引导胶水。
 *
 * 所有网络/存储/文件调用均在后台线程同步返回，避免微任务排空遗漏；
 * 原生侧通过 `__eta_host_call` 回调 [QuickJsNativeBridge.HostBridge.call]。
 */
internal object EtaJsPrelude {
    val SOURCE: String = """
        (function () {
          "use strict";
          if (globalThis.Eta && globalThis.__eta_prelude_installed) return;
          var listeners = Object.create(null);
          var toolRegistry = Object.create(null);

          function invoke(method, args) {
            var raw = __eta_host_call(String(method), JSON.stringify(args || []));
            if (raw === null || raw === undefined || raw === "") return null;
            var envelope;
            try { envelope = JSON.parse(raw); } catch (e) { return raw; }
            if (envelope && envelope.ok === false) {
              throw new Error(envelope.error || ("宿主调用失败: " + method));
            }
            if (envelope && envelope.ok === true) {
              return envelope.value === undefined ? null : envelope.value;
            }
            return envelope;
          }

          globalThis.Eta = {
            version: 1,
            log: function (message) {
              invoke("log", [String(message)]);
            },
            permission: function (key) {
              return invoke("permission.has", [String(key)]) === true;
            },
            include: function (relPath) {
              return invoke("include", [String(relPath)]);
            },
            storage: {
              get: function (key, fallback) {
                var raw = invoke("storage.get", [String(key)]);
                if (raw === null || raw === undefined) {
                  return fallback === undefined ? null : fallback;
                }
                return raw;
              },
              set: function (key, value) {
                invoke("storage.set", [String(key), value === undefined ? null : value]);
                return true;
              },
              remove: function (key) {
                invoke("storage.remove", [String(key)]);
                return true;
              }
            },
            fs: {
              read: function (path) { return invoke("fs.read", [String(path)]); },
              write: function (path, text) {
                return invoke("fs.write", [String(path), String(text)]) === true;
              },
              exists: function (path) { return invoke("fs.exists", [String(path)]) === true; },
              list: function (path) { return invoke("fs.list", [path ? String(path) : ""]) || []; },
              remove: function (path) { return invoke("fs.remove", [String(path)]) === true; },
              mkdir: function (path) { return invoke("fs.mkdir", [String(path)]) === true; },
              readJson: function (path, fallback) {
                var text = invoke("fs.read", [String(path)]);
                if (text === null || text === undefined) {
                  return fallback === undefined ? null : fallback;
                }
                try { return JSON.parse(text); } catch (e) {
                  return fallback === undefined ? null : fallback;
                }
              },
              writeJson: function (path, value) {
                return invoke("fs.write", [String(path), JSON.stringify(value, null, 2)]) === true;
              }
            },
            http: {
              request: function (options) {
                return invoke("http.request", [options || {}]);
              },
              get: function (url, headers) {
                return invoke("http.request", [{ method: "GET", url: String(url), headers: headers || {} }]);
              },
              post: function (url, body, headers) {
                return invoke("http.request", [{ method: "POST", url: String(url), body: body, headers: headers || {} }]);
              },
              download: function (optionsOrUrl, targetPath) {
                if (typeof optionsOrUrl === "string") {
                  return invoke("http.download", [{ url: optionsOrUrl, path: targetPath || "" }]);
                }
                return invoke("http.download", [optionsOrUrl || {}]);
              }
            },
            auth: {
              isConnected: function () {
                return invoke("auth.isConnected", []) === true;
              },
              getField: function (key) {
                return invoke("auth.getField", [String(key)]);
              }
            },
            tools: {
              register: function (spec, handler) {
                var tool;
                if (typeof spec === "string") {
                  var rest = handler && typeof handler === "object" ? handler : {};
                  tool = {
                    name: String(spec),
                    description: rest.description ? String(rest.description) : "",
                    parameters: rest.parameters
                  };
                  handler = arguments.length > 2 ? arguments[2] : null;
                } else if (spec && typeof spec === "object") {
                  tool = {
                    name: String(spec.name || ""),
                    description: spec.description ? String(spec.description) : "",
                    parameters: spec.parameters
                  };
                  handler = typeof handler === "function" ? handler : spec.handler;
                } else {
                  throw new Error("Eta.tools.register 需要描述对象");
                }
                var name = tool.name.replace(/^\s+|\s+$/g, "");
                if (!name) throw new Error("Eta.tools.register 缺少工具名 name");
                toolRegistry[name] = {
                  handler: typeof handler === "function" ? handler : null
                };
                invoke("tools.register", [{
                  name: name,
                  description: tool.description || "",
                  parameters: tool.parameters || { type: "object", properties: {} }
                }]);
                return true;
              }
            },
            ui: {
              render: function (tree) {
                invoke("ui.render", [tree]);
              }
            },
            on: function (name, fn) {
              var key = String(name);
              if (!listeners[key]) listeners[key] = [];
              if (typeof fn === "function") listeners[key].push(fn);
            }
          };

          globalThis.__eta_prelude_installed = true;

          globalThis.__eta_event = function (name, payload) {
            var list = listeners[String(name)] || [];
            var lastOut = null;
            for (var i = 0; i < list.length; i += 1) {
              lastOut = list[i](payload || {});
            }
            return lastOut === undefined ? null : lastOut;
          };

          globalThis.__eta_tool = function (name, argsJson) {
            var entry = toolRegistry[String(name || "")];
            if (!entry) {
              return { ok: false, error: "插件未注册工具: " + name };
            }
            if (!entry.handler) {
              return { ok: false, error: "工具 " + name + " 缺少处理函数" };
            }
            var input = {};
            if (argsJson && typeof argsJson === "string") {
              input = JSON.parse(argsJson);
            }
            var out = entry.handler(input);
            if (out === undefined || out === null) return { ok: true };
            if (typeof out === "string") return { ok: true, content: out };
            return out;
          };
        })();
    """.trimIndent()
}

/**
 * 基于 QuickJS-NG 原生库的最小实现。
 *
 * 降级语义：原生库缺失时 [runSession] 抛出带可读消息的 [IllegalStateException]，
 * 调用方应优先用 [isNativeAvailable] 或 [runSessionSafely] 判断，避免崩溃。
 */
internal object QuickJsPluginJsEngine : PluginJsEngine {
    override val isNativeAvailable: Boolean
        get() = QuickJsNativeBridge.isAvailable()

    override fun runSession(
        memoryLimitBytes: Long,
        maxStackBytes: Long,
        block: (PluginJsSession) -> Unit,
    ) {
        if (!QuickJsNativeBridge.ensureLoaded()) {
            throw IllegalStateException(QuickJsNativeBridge.degradationHint())
        }
        val safeMemory = memoryLimitBytes.coerceIn(MIN_MEMORY_LIMIT_BYTES, MAX_MEMORY_LIMIT_BYTES)
        val safeStack = maxStackBytes.coerceIn(MIN_STACK_BYTES, safeMemory)
        val handle = runCatching {
            QuickJsNativeBridge.nativeCreate(safeMemory, safeStack)
        }.getOrElse { err ->
            throw IllegalStateException("创建 QuickJS Runtime 失败: ${PluginJsEngine.describeFailure(err)}")
        }
        if (handle == 0L) {
            throw IllegalStateException("创建 QuickJS Runtime 失败: 原生返回空句柄（内存上限 $safeMemory 字节）")
        }
        try {
            val session = object : PluginJsSession {
                override fun eval(
                    code: String,
                    filename: String,
                    bridge: QuickJsNativeBridge.HostBridge?,
                    timeoutMs: Long,
                ): JsEvalResult {
                    val safeTimeout = timeoutMs.coerceIn(MIN_TIMEOUT_MS, PluginJsEngine.MAX_TIMEOUT_MS)
                    return try {
                        // 每次求值都重设截止时间，避免上一轮的长任务吃掉本轮预算。
                        QuickJsNativeBridge.nativeSetTimeoutMs(handle, safeTimeout)
                        val raw = QuickJsNativeBridge.nativeEval(handle, code, filename, bridge)
                        QuickJsPluginJsEngine.parseEvalEnvelope(raw)
                    } catch (t: Throwable) {
                        JsEvalResult.failure(
                            "JS 执行异常($filename): ${PluginJsEngine.describeFailure(t)}",
                        )
                    }
                }
            }
            val preludeRes = session.eval(EtaJsPrelude.SOURCE, "<eta-prelude>", null, PRELUDE_TIMEOUT_MS)
            if (!preludeRes.ok) {
                throw IllegalStateException("JS 宿主胶水初始化失败: ${preludeRes.error ?: "未知错误"}")
            }
            block(session)
        } finally {
            runCatching { QuickJsNativeBridge.nativeDestroy(handle) }
        }
    }

    override fun checkSyntax(code: String, filename: String): JsSyntaxResult {
        if (!QuickJsNativeBridge.ensureLoaded()) {
            // 原生库缺失时不阻断安装流程，交给运行时降级。
            return JsSyntaxResult(ok = true, error = null)
        }
        return try {
            val raw = QuickJsNativeBridge.nativeCheckSyntax(code, filename)
            val parsed = parseEvalEnvelope(raw)
            JsSyntaxResult(ok = parsed.ok, error = parsed.error)
        } catch (t: Throwable) {
            JsSyntaxResult(
                ok = false,
                error = "语法检查失败($filename): ${PluginJsEngine.describeFailure(t)}",
            )
        }
    }

    /** 解析原生返回的 JSON 信封：`{"ok":true,"value":...}` / `{"ok":false,"error":"..."}`。 */
    fun parseEvalEnvelope(raw: String?): JsEvalResult {
        if (raw.isNullOrBlank()) {
            return JsEvalResult.failure("原生层返回空结果（可能已超时或 runtime 已销毁）", interrupted = true)
        }
        val obj = runCatching { JSONObject(raw) }.getOrNull()
            ?: return JsEvalResult.failure("非法 JS 返回信封: ${raw.take(200)}")
        val ok = obj.optBoolean("ok", false)
        return if (ok) {
            val valueNode = obj.opt("value")
            val valueJson = when {
                valueNode == null || valueNode === JSONObject.NULL -> null
                valueNode is String -> JSONObject.quote(valueNode)
                else -> valueNode.toString()
            }
            JsEvalResult(ok = true, valueJson = valueJson)
        } else {
            JsEvalResult(
                ok = false,
                error = obj.optString("error", "JS 执行异常").ifBlank { "JS 执行异常" },
                interrupted = obj.optBoolean("interrupted", false),
            )
        }
    }

    private const val PRELUDE_TIMEOUT_MS = 2_000L
    private const val MIN_TIMEOUT_MS = 100L
    private const val MIN_MEMORY_LIMIT_BYTES = 1024L * 1024L
    private const val MAX_MEMORY_LIMIT_BYTES = 256L * 1024L * 1024L
    private const val MIN_STACK_BYTES = 64L * 1024L
}
