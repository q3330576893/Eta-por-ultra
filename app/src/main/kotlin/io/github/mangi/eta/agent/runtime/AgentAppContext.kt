package io.github.mangi.eta.agent.runtime

import android.annotation.SuppressLint
import android.content.Context

internal object AgentAppContext {
    fun resolve(): Context? {
        // 理由：非 Activity 入口取 Application Context，公开 API 拿不到，只能反射 ActivityThread。
        @SuppressLint("PrivateApi")
        val activityThreadClass = runCatching {
            Class.forName("android.app.ActivityThread")
        }.getOrNull()
        runCatching {
            activityThreadClass
                ?.getDeclaredMethod("currentApplication")
                ?.apply { isAccessible = true }
                ?.invoke(null) as? Context
        }.getOrNull()?.let { return it.applicationContext ?: it }

        // 理由：上一步取不到时回退反射 AppGlobals.getInitialApplication（隐藏 API，无公开等价入口）。
        @SuppressLint("DiscouragedPrivateApi")
        val initialApplicationMethod = runCatching {
            Class.forName("android.app.AppGlobals")
                .getDeclaredMethod("getInitialApplication")
                .apply { isAccessible = true }
        }.getOrNull()
        runCatching {
            initialApplicationMethod?.invoke(null) as? Context
        }.getOrNull()?.let { return it.applicationContext ?: it }

        return null
    }
}
