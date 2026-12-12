package io.github.mangi.eta.agent.runtime

import io.github.mangi.eta.data.datastore.SettingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 「流体云通知降级」开关的进程内快照。
 *
 * 通知卡每秒都可能重建，不能每次构建都去读 DataStore；所以这里缓存一份值，
 * 只在首次访问、设置页切换时更新。
 *
 * ETA2-007：[isDowngraded] 可能在主线程（通知构建、界面生命周期回调）被调用，
 * 以前首次访问会 `runBlocking` 读 DataStore，等于在主线程等磁盘。现在只读
 * [SettingsDataStore.cachedSettings] 这份内存快照：有就用，没有就先按「未降级」处理，
 * 同时在后台把设置快照预热好，下一次构建通知时就是正确值，主线程不再有任何磁盘等待。
 *
 * 开启后，各处通知不再调用 `setShortCriticalText` / `setRequestPromotedOngoing`，
 * 也就是不再申请 promoted ongoing：ColorOS 不会把它放进流体云，
 * 只在通知栏按普通常驻通知呈现，锁屏与状态栏也不会被胶囊接管。
 */
internal object FluidNotificationPolicy {

    @Volatile
    private var downgraded = false

    @Volatile
    private var loaded = false

    /** 后台预热只排一次，避免通知高频重建时反复起协程。 */
    private val warming = AtomicBoolean(false)

    private val warmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 是否已把流体云通知降级为普通通知。 */
    fun isDowngraded(): Boolean {
        if (!loaded) refresh()
        return downgraded
    }

    /** 还允许走流体云（未开启降级）。 */
    fun allowsFluid(): Boolean = !isDowngraded()

    /**
     * 从设置快照重新读一次，返回当前值。
     *
     * 只读内存、不阻塞线程：快照还没预热时保持「未加载」，并在后台触发一次预热，
     * 这样下一次调用能拿到真实值；本次先返回安全默认值（不降级，与历史行为一致）。
     */
    fun refresh(): Boolean {
        val settings = SettingsDataStore.cachedSettings()
        if (settings == null) {
            warmSettings()
            return false
        }
        downgraded = settings.overlayFluidDowngrade
        loaded = true
        return downgraded
    }

    /** 设置页已经拿到新值，直接写入，省掉一次 IO。 */
    fun set(value: Boolean) {
        downgraded = value
        loaded = true
    }

    private fun warmSettings() {
        if (!warming.compareAndSet(false, true)) return
        warmScope.launch {
            try {
                // 读失败（例如还没 init）就保持未加载，下次调用会再试。
                runCatching { SettingsDataStore.settings() }
            } finally {
                warming.set(false)
            }
        }
    }
}
