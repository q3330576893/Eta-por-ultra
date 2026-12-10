package io.github.mangi.eta.data.update

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 更新状态持久化：最近一次成功检查时间与用户忽略过的版本。 */
internal interface AppUpdateStore {
    var lastSuccessfulCheckMs: Long
    var dismissedVersionCode: Long
    var dismissedVersionName: String
}

/** 基于 SharedPreferences 的默认实现，读写失败一律降级为 0/空串，不向调用方抛异常。 */
private class SharedPreferencesAppUpdateStore(context: Context) : AppUpdateStore {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override var lastSuccessfulCheckMs: Long
        get() = prefs.getLong(KEY_LAST_SUCCESSFUL_CHECK_MS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_LAST_SUCCESSFUL_CHECK_MS, value).apply()
        }

    override var dismissedVersionCode: Long
        get() = prefs.getLong(KEY_DISMISSED_VERSION_CODE, 0L)
        set(value) {
            prefs.edit().putLong(KEY_DISMISSED_VERSION_CODE, value).apply()
        }

    override var dismissedVersionName: String
        get() = prefs.getString(KEY_DISMISSED_VERSION_NAME, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_DISMISSED_VERSION_NAME, value).apply()
        }

    private companion object {
        const val PREFS_NAME = "eta_update_check"
        const val KEY_LAST_SUCCESSFUL_CHECK_MS = "last_successful_check_ms"
        const val KEY_DISMISSED_VERSION_CODE = "dismissed_version_code"
        const val KEY_DISMISSED_VERSION_NAME = "dismissed_version_name"
    }
}

/** UI 侧的更新提示状态。 */
internal data class AppUpdateBadgeState(
    val availableRelease: AppLatestRelease? = null,
    val showBadge: Boolean = false,
    val isChecking: Boolean = false,
)

/** 手动检查结果，UI 据此弹不同提示。 */
internal sealed interface ManualUpdateCheckResult {
    data class Available(val release: AppLatestRelease) : ManualUpdateCheckResult
    data object UpToDate : ManualUpdateCheckResult
    data object Failed : ManualUpdateCheckResult
}

/** 静默检查最短间隔：12 小时。 */
private const val SILENT_CHECK_COOLDOWN_MS: Long = 12L * 60L * 60L * 1000L

/**
 * 更新检查控制器：静默检查按 [cooldownMs] 节流，忽略过的版本不再提示。
 *
 * 所有网络与磁盘操作都在 [ioDispatcher] 上执行，异常统一收敛为 [ManualUpdateCheckResult.Failed]，
 * 不向上抛到 UI。
 */
internal class AppUpdateController(
    private val store: AppUpdateStore,
    private val fetcher: () -> AppLatestRelease = AppUpdateChecker::fetchLatest,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val cooldownMs: Long = SILENT_CHECK_COOLDOWN_MS,
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val _stateFlow = MutableStateFlow(AppUpdateBadgeState())
    val stateFlow: StateFlow<AppUpdateBadgeState> = _stateFlow.asStateFlow()

    @Volatile
    private var silentCheckAttemptedInProcess = false

    fun checkSilentlyIfDue(currentVersionName: String, currentVersionCode: Long) {
        if (silentCheckAttemptedInProcess) return
        val now = clock()
        val lastCheck = store.lastSuccessfulCheckMs
        if (lastCheck > 0L && now - lastCheck < cooldownMs) return
        silentCheckAttemptedInProcess = true
        scope.launch {
            try {
                val release = withContext(ioDispatcher) { fetcher() }
                store.lastSuccessfulCheckMs = clock()
                applyFetchedRelease(release, currentVersionName, currentVersionCode)
            } catch (cancelled: CancellationException) {
                // 进程/作用域取消不算“已检查”，下次进入前台可以重试。
                silentCheckAttemptedInProcess = false
                throw cancelled
            } catch (_: Throwable) {
                // 静默检查失败不打扰用户，也不更新成功时间，下个周期自然会重试。
            }
        }
    }

    suspend fun checkManually(
        currentVersionName: String,
        currentVersionCode: Long,
    ): ManualUpdateCheckResult {
        _stateFlow.update { it.copy(isChecking = true) }
        return try {
            val release = withContext(ioDispatcher) { fetcher() }
            store.lastSuccessfulCheckMs = clock()
            if (AppUpdateChecker.isNewer(release, currentVersionName, currentVersionCode)) {
                val dismissed = isDismissed(release)
                _stateFlow.value = AppUpdateBadgeState(
                    availableRelease = release,
                    showBadge = !dismissed,
                    isChecking = false,
                )
                ManualUpdateCheckResult.Available(release)
            } else {
                _stateFlow.value = AppUpdateBadgeState(isChecking = false)
                ManualUpdateCheckResult.UpToDate
            }
        } catch (cancelled: CancellationException) {
            _stateFlow.update { it.copy(isChecking = false) }
            throw cancelled
        } catch (_: Throwable) {
            _stateFlow.update { it.copy(isChecking = false) }
            ManualUpdateCheckResult.Failed
        }
    }

    fun dismissUpdate(release: AppLatestRelease) {
        store.dismissedVersionCode = release.versionCode
        store.dismissedVersionName = release.version
        _stateFlow.update { current ->
            if (current.availableRelease?.version == release.version) {
                current.copy(showBadge = false)
            } else {
                current
            }
        }
    }

    private fun applyFetchedRelease(
        release: AppLatestRelease,
        currentVersionName: String,
        currentVersionCode: Long,
    ) {
        if (!AppUpdateChecker.isNewer(release, currentVersionName, currentVersionCode)) {
            _stateFlow.update { it.copy(showBadge = false, availableRelease = null, isChecking = false) }
            return
        }
        val dismissed = isDismissed(release)
        _stateFlow.value = AppUpdateBadgeState(
            availableRelease = release,
            showBadge = !dismissed,
            isChecking = false,
        )
    }

    private fun isDismissed(release: AppLatestRelease): Boolean {
        if (release.versionCode > 0L && store.dismissedVersionCode == release.versionCode) {
            return true
        }
        return release.version.isNotEmpty() && release.version == store.dismissedVersionName
    }
}

/**
 * 更新子系统的进程内入口。
 *
 * [init] 之后所有状态共享同一个 [StateFlow] 实例（不再每次 getter 重新包一层），
 * 未初始化时读取到的是稳定的空状态，手动检查直接返回 [ManualUpdateCheckResult.Failed]。
 */
internal object AppUpdateManager {
    @Volatile
    private var controller: AppUpdateController? = null

    @Volatile
    private var relayStarted = false

    /** 固定实例，供 Compose 安全收集；初始化后转发到 controller 的真实状态。 */
    private val stateFlowInstance = MutableStateFlow(AppUpdateBadgeState())

    val stateFlow: StateFlow<AppUpdateBadgeState> = stateFlowInstance.asStateFlow()

    fun init(context: Context) {
        if (controller != null) return
        val appContext = context.applicationContext
        val created = AppUpdateController(SharedPreferencesAppUpdateStore(appContext))
        controller = created
        stateFlowInstance.value = created.stateFlow.value
        if (relayStarted) return
        relayStarted = true
        // 用 Default 而不是 Main：初始化可能发生在任意线程，也不希望测试环境依赖主线程调度器。
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            created.stateFlow.collect { latest ->
                stateFlowInstance.value = latest
            }
        }
    }

    fun checkSilentlyIfDue(currentVersionName: String, currentVersionCode: Long) {
        val active = controller ?: return
        active.checkSilentlyIfDue(currentVersionName, currentVersionCode)
    }

    suspend fun checkManually(
        currentVersionName: String,
        currentVersionCode: Long,
    ): ManualUpdateCheckResult {
        val active = controller ?: return ManualUpdateCheckResult.Failed
        return active.checkManually(currentVersionName, currentVersionCode)
    }

    fun dismissUpdate(release: AppLatestRelease) {
        val active = controller
        if (active != null) {
            active.dismissUpdate(release)
            return
        }
        // 未初始化（例如后台组件直接调用）时也要生效：清掉兜底徽标，不静默丢失用户操作。
        stateFlowInstance.update { current ->
            if (current.availableRelease?.version == release.version) {
                current.copy(showBadge = false)
            } else {
                current
            }
        }
    }
}
