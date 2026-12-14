package io.github.mangi.eta.data.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.mangi.eta.data.model.AppearanceAccentColor
import io.github.mangi.eta.data.model.AppearancePaletteStyle
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.model.AppearanceThemeMode
import io.github.mangi.eta.data.model.AppearanceTopBarBlurStyle
import io.github.mangi.eta.data.model.ChatBackgroundSettings
import io.github.mangi.eta.data.model.ChatChromeStyle
import io.github.mangi.eta.data.model.DEFAULT_INTERFACE_SCALE
import io.github.mangi.eta.data.model.SpeechSettings
import io.github.mangi.eta.data.model.SubagentSettings
import io.github.mangi.eta.data.model.WebToolsSettings
import kotlinx.serialization.json.Json
import io.github.mangi.eta.data.model.Settings
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

internal object SettingsDataStore {
    private val SPEECH_SETTINGS = stringPreferencesKey("speech_settings_v1")
    private val WEB_TOOLS_SETTINGS = stringPreferencesKey("web_tools_settings_v1")
    private val SUBAGENT_SETTINGS = stringPreferencesKey("subagent_settings_v1")
    private val speechJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun speechSettingsFlow(): Flow<SpeechSettings> {
        ensureInitialized()
        return dataStore.data.map { prefs ->
            prefs[SPEECH_SETTINGS]?.let { speechJson.decodeFromString<SpeechSettings>(it) }
                ?: SpeechSettings()
        }
    }

    suspend fun speechSettings() = speechSettingsFlow().first()

    suspend fun setSpeechSettings(settings: SpeechSettings) {
        ensureInitialized()
        writePreferences { it[SPEECH_SETTINGS] = speechJson.encodeToString(settings) }
    }

    fun webToolsSettingsFlow(): Flow<WebToolsSettings> {
        ensureInitialized()
        return dataStore.data
            .catch { cause ->
                if (cause is IOException) emit(emptyPreferences()) else throw cause
            }
            .map { prefs ->
                prefs[WEB_TOOLS_SETTINGS]?.let { raw ->
                    runCatching { speechJson.decodeFromString<WebToolsSettings>(raw) }.getOrNull()
                } ?: WebToolsSettings()
            }
    }

    suspend fun webToolsSettings(): WebToolsSettings = webToolsSettingsFlow().first()

    suspend fun setWebToolsSettings(settings: WebToolsSettings) {
        ensureInitialized()
        writePreferences { it[WEB_TOOLS_SETTINGS] = speechJson.encodeToString(settings) }
    }

    fun subagentSettingsFlow(): Flow<SubagentSettings> {
        ensureInitialized()
        return dataStore.data
            .catch { cause ->
                if (cause is IOException) emit(emptyPreferences()) else throw cause
            }
            .map { prefs ->
                prefs[SUBAGENT_SETTINGS]?.let { raw ->
                    runCatching { speechJson.decodeFromString<SubagentSettings>(raw) }.getOrNull()
                } ?: SubagentSettings()
            }
    }

    suspend fun subagentSettings(): SubagentSettings = subagentSettingsFlow().first()

    suspend fun setSubagentSettings(settings: SubagentSettings) {
        ensureInitialized()
        writePreferences { it[SUBAGENT_SETTINGS] = speechJson.encodeToString(settings) }
    }

    private val EXTERNAL_APP_LINK_MEMORY = stringPreferencesKey("external_app_link_memory_v1")

    /** Independent of appearance settings, so updating either never replaces the other. */
    suspend fun externalAppLinkMemory(): String? {
        ensureInitialized()
        return dataStore.data.first()[EXTERNAL_APP_LINK_MEMORY]
    }

    suspend fun updateExternalAppLinkMemory(transform: (String?) -> String?) {
        ensureInitialized()
        writePreferences { prefs ->
            val previous = prefs[EXTERNAL_APP_LINK_MEMORY]
            val next = transform(previous)
            if (next == null) prefs.remove(EXTERNAL_APP_LINK_MEMORY)
            else if (next != previous) prefs[EXTERNAL_APP_LINK_MEMORY] = next
        }
    }

    private const val STORE_NAME = "eta_settings"

    private val SELECTED_PROVIDER_ID = stringPreferencesKey("selected_provider_id")
    private val SELECTED_MODEL_ID = stringPreferencesKey("selected_model_id")
    private val OFFICIAL_MODEL_CATALOG_REVISION = intPreferencesKey("official_model_catalog_revision")
    private val MEMORY_ENABLED = booleanPreferencesKey("memory_enabled")
    private val AUTO_MEMORY_ENABLED = booleanPreferencesKey("auto_memory_enabled")
    private val MEMORY_AUTO_COMPACT_ENABLED = booleanPreferencesKey("memory_auto_compact_enabled")
    private val SHOW_REASONING = booleanPreferencesKey("show_reasoning")
    private val ARCHIVED_CONVERSATIONS = stringPreferencesKey("archived_conversation_ids")
    private val MESSAGE_RATINGS = stringPreferencesKey("message_ratings")
    private val USAGE_BUDGET_ENABLED = booleanPreferencesKey("usage_budget_enabled")
    private val USAGE_BUDGET_DAILY_TOKENS = intPreferencesKey("usage_budget_daily_tokens")
    private val LAST_TRANSLATION_LANGUAGE = stringPreferencesKey("last_translation_language")
    private val CHAT_KEEP_SCREEN_ON = booleanPreferencesKey("chat_keep_screen_on")
    private val AUTO_SKILLS_ENABLED = booleanPreferencesKey("auto_skills_enabled")
    private val VIRTUAL_SCREEN_ENABLED = booleanPreferencesKey("virtual_screen_enabled")
    private val VIRTUAL_SCREEN_OFF_ENABLED = booleanPreferencesKey("virtual_screen_off_enabled")
    private val VIRTUAL_SCREEN_FALLBACK_ENABLED = booleanPreferencesKey("virtual_screen_fallback_enabled")
    private val VIRTUAL_SCREEN_AUTO_RESTART_APPS = booleanPreferencesKey("virtual_screen_auto_restart_apps")
    private val VIRTUAL_SCREEN_IDLE_TIMEOUT = intPreferencesKey("virtual_screen_idle_timeout_minutes")
    /** 灵屏运行期不息屏；此前只在内存里改动、从未落盘，重启后静默失效（ETA-04）。 */
    private val VIRTUAL_SCREEN_KEEP_SCREEN_ON = booleanPreferencesKey("virtual_screen_keep_screen_on")
    private val VIRTUAL_SCREEN_FAVORITE_APPS = stringSetPreferencesKey("virtual_screen_favorite_apps")
    private val VIRTUAL_SCREEN_FLOAT_WINDOW = booleanPreferencesKey("virtual_screen_float_window")
    private val VIRTUAL_SCREEN_FLOAT_EDGE_COLLAPSE = booleanPreferencesKey("virtual_screen_float_edge_collapse")
    private val VIRTUAL_SCREEN_FLOAT_WIDTH = intPreferencesKey("virtual_screen_float_width_dp")
    private val VIRTUAL_SCREEN_FLOAT_HEIGHT = intPreferencesKey("virtual_screen_float_height_dp")
    private val VIRTUAL_SCREEN_FLOAT_ALPHA = floatPreferencesKey("virtual_screen_float_alpha")
    private val VIRTUAL_SCREEN_FLOAT_POS_X = intPreferencesKey("virtual_screen_float_pos_x")
    private val VIRTUAL_SCREEN_FLOAT_POS_Y = intPreferencesKey("virtual_screen_float_pos_y")
    /** eta14：悬浮窗 v2 锚点（"SIDE:permille"），空表示未迁移。 */
    private val VIRTUAL_SCREEN_FLOAT_ANCHOR = stringPreferencesKey("virtual_screen_float_anchor")
    private val AUTO_BACKUP_ENABLED = booleanPreferencesKey("auto_backup_enabled")
    private val OVERLAY_FLUID_PINNED = booleanPreferencesKey("overlay_fluid_pinned")
    /** 流体云降级：通知不再申请持续提升，退化为普通通知。 */
    private val OVERLAY_FLUID_DOWNGRADE = booleanPreferencesKey("overlay_fluid_downgrade")
    private val RECENT_OPENED_IDS = stringPreferencesKey("recent_opened_conversation_ids")
    private val AUTO_BACKUP_INTERVAL = intPreferencesKey("auto_backup_interval_hours")
    /** 周期（分钟）：与老的小时键并存，分钟 > 0 时优先。 */
    private val AUTO_BACKUP_INTERVAL_MINUTES = intPreferencesKey("auto_backup_interval_minutes")
    private val AUTO_BACKUP_KEEP = intPreferencesKey("auto_backup_keep_count")
    private val AUTO_BACKUP_LAST_AT = longPreferencesKey("auto_backup_last_at")
    private val AUTO_BACKUP_FINGERPRINT = stringPreferencesKey("auto_backup_fingerprint")
    private val AUTO_BACKUP_LAST_FILE = stringPreferencesKey("auto_backup_last_file")
    /** 上一次自动备份的失败原因与时间：成功时清空，供界面直接显示「为什么没备份」。 */
    private val AUTO_BACKUP_LAST_ERROR = stringPreferencesKey("auto_backup_last_error")
    private val AUTO_BACKUP_LAST_ERROR_AT = longPreferencesKey("auto_backup_last_error_at")
    private val AUTO_BACKUP_DIRECTORY = stringPreferencesKey("auto_backup_directory")
    /** 自动备份格式：json / full（全量压缩包）。 */
    private val AUTO_BACKUP_FORMAT = stringPreferencesKey("auto_backup_format")
    private val DIAG_PATROL_ENABLED = booleanPreferencesKey("diag_patrol_enabled")
    private val DIAG_PATROL_INTERVAL = intPreferencesKey("diag_patrol_interval_minutes")
    private val DIAG_PATROL_KEEP = intPreferencesKey("diag_patrol_keep_count")
    private val DIAG_PATROL_ONLY_ABNORMAL = booleanPreferencesKey("diag_patrol_only_abnormal")
    private val DIAG_PATROL_LAST_AT = longPreferencesKey("diag_patrol_last_at")
    private val DIAG_PATROL_LAST_FILE = stringPreferencesKey("diag_patrol_last_file")
    private val DIAG_PATROL_LAST_LEVEL = stringPreferencesKey("diag_patrol_last_level")
    private val DIAG_PATROL_LAST_SUMMARY = stringPreferencesKey("diag_patrol_last_summary")
    private val LINUX_DISTRIBUTION = stringPreferencesKey("linux_distribution")
    private val APPEARANCE_THEME_MODE = stringPreferencesKey("appearance_theme_mode")
    private val APPEARANCE_MONET_ENABLED = booleanPreferencesKey("appearance_monet_enabled")
    private val APPEARANCE_PALETTE_STYLE = stringPreferencesKey("appearance_palette_style")
    private val APPEARANCE_ACCENT_COLOR = stringPreferencesKey("appearance_accent_color")
    private val APPEARANCE_PURE_BLACK_ENABLED = booleanPreferencesKey("appearance_pure_black_enabled")
    private val APPEARANCE_BLUR_ENABLED = booleanPreferencesKey("appearance_blur_enabled")
    private val APPEARANCE_TOP_BAR_BLUR_STYLE = stringPreferencesKey("appearance_top_bar_blur_style")
    private val APPEARANCE_SWIPE_DISMISS_ENABLED =
        booleanPreferencesKey("appearance_swipe_dismiss_enabled")
    private val APPEARANCE_PREDICTIVE_BACK_ENABLED =
        booleanPreferencesKey("appearance_predictive_back_enabled")
    private val APPEARANCE_INTERFACE_SCALE = floatPreferencesKey("appearance_interface_scale")
    private val APPEARANCE_SHOW_MESSAGE_TIME =
        booleanPreferencesKey("appearance_show_message_time")
    private val APPEARANCE_ENTER_TO_SEND_ENABLED =
        booleanPreferencesKey("appearance_enter_to_send_enabled")
    private val APPEARANCE_CHAT_CHROME_STYLE =
        stringPreferencesKey("appearance_chat_chrome_style")
    private val APPEARANCE_CHAT_BACKGROUND_JSON =
        stringPreferencesKey("appearance_chat_background_json")
    private val APPEARANCE_APP_ICON_ID = stringPreferencesKey("appearance_app_icon_id")
    private const val SELECTED_MODEL_BY_PROVIDER_PREFIX = "selected_model_id_by_provider."

    private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = STORE_NAME)

    @Volatile
    private lateinit var dataStore: DataStore<Preferences>

    /** 仅用于设置变更后即时对账（目前是不息屏锁），不参与其他逻辑。 */
    @Volatile
    private var appContext: Context? = null

    /** 自动备份目录的进程内缓存：供非挂起调用（目录解析、界面展示）读取。 */
    @Volatile
    private var autoBackupDirectoryCache: String = ""

    fun cachedAutoBackupDirectory(): String = autoBackupDirectoryCache

    /**
     * 设置快照（ETA2-008）：同一次运行里反复读设置时，不再每次把 ~70 个键重新映射成 [Settings]。
     * [settings] 第一次读完整份 Preferences 后把结果放在这里，之后的读取直接拿这份快照。
     *
     * 所有写入都走 [writePreferences]，写完（成功、失败或被取消）都会作废快照，
     * 所以「改设置 → 下一次读取」拿到的立刻是新值，不会读到内存里的旧设置。
     * 快照绑定创建它的那个 DataStore 实例：换了底层 DataStore（测试、还原）时旧快照不会被误用。
     */
    @Volatile
    private var settingsSnapshot: SettingsSnapshot? = null

    /** 写入序号：读取过程中如果发生过写入，这次读到的值不允许进缓存，避免把旧值钉在内存里。 */
    private val writeVersion = AtomicLong()

    private class SettingsSnapshot(val owner: DataStore<Preferences>, val value: Settings)

    fun init(context: Context) {
        if (!::dataStore.isInitialized) {
            appContext = context.applicationContext
            dataStore = context.applicationContext.dataStore
        }
    }

    fun settingsFlow(): Flow<Settings> {
        ensureInitialized()
        return dataStore.data
            .catch { cause ->
                if (cause is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw cause
                }
            }
            .map { preferences ->
                preferences.toSettings().also { autoBackupDirectoryCache = it.autoBackupDirectory }
            }
    }

    suspend fun settings(): Settings {
        ensureInitialized()
        cachedSettings()?.let { return it }
        val versionBeforeRead = writeVersion.get()
        var readFailed = false
        val loaded = dataStore.data
            .catch { cause ->
                if (cause is IOException) {
                    // 读盘失败时给出的只是默认值，不代表用户的真实设置，这种结果不能缓存。
                    readFailed = true
                    emit(emptyPreferences())
                } else {
                    throw cause
                }
            }
            .map { preferences ->
                preferences.toSettings().also { autoBackupDirectoryCache = it.autoBackupDirectory }
            }
            .first()
        // 读取期间没有发生写入才缓存；否则可能把写入前的旧值留在内存里。
        if (!readFailed && writeVersion.get() == versionBeforeRead) {
            settingsSnapshot = SettingsSnapshot(dataStore, loaded)
        }
        return loaded
    }

    /**
     * 已经预热好的设置快照；还没读过就返回 null，绝不读盘（ETA2-007）。
     *
     * 给主线程上的同步调用点用：拿不到快照时调用方应回落到安全默认值，
     * 或者切到协程里调 [settings]，不要为了等这次读取去阻塞主线程。
     */
    fun cachedSettings(): Settings? {
        if (!::dataStore.isInitialized) return null
        return settingsSnapshot?.takeIf { it.owner === dataStore }?.value
    }

    /** 所有写入的唯一出口：无论写入成功、失败还是被取消，都作废设置快照。 */
    private suspend fun writePreferences(transform: (MutablePreferences) -> Unit) {
        ensureInitialized()
        try {
            dataStore.edit(transform)
        } finally {
            writeVersion.incrementAndGet()
            settingsSnapshot = null
        }
    }

    /** 只读 RECENT_OPENED_IDS 单个键，避免启动时解码全部 ~70 个 Settings 键。 */
    suspend fun recentOpenedConversationIds(): List<String> {
        ensureInitialized()
        return dataStore.data.first()[RECENT_OPENED_IDS].orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    /** 灵屏应用菜单的收藏（按包名保存，跨会话保留）。 */
    suspend fun favoriteApps(): Set<String> {
        ensureInitialized()
        return dataStore.data.first()[VIRTUAL_SCREEN_FAVORITE_APPS] ?: emptySet()
    }

    fun favoriteAppsFlow(): Flow<Set<String>> {
        ensureInitialized()
        return dataStore.data.map { it[VIRTUAL_SCREEN_FAVORITE_APPS] ?: emptySet() }
    }

    suspend fun setFavoriteApps(packages: Set<String>) {
        ensureInitialized()
        writePreferences { prefs ->
            if (packages.isEmpty()) prefs.remove(VIRTUAL_SCREEN_FAVORITE_APPS)
            else prefs[VIRTUAL_SCREEN_FAVORITE_APPS] = packages
        }
    }

    suspend fun officialModelCatalogRevision(): Int {
        ensureInitialized()
        return dataStore.data.first()[OFFICIAL_MODEL_CATALOG_REVISION] ?: 0
    }

    suspend fun setOfficialModelCatalogRevision(revision: Int) {
        ensureInitialized()
        writePreferences { preferences ->
            preferences[OFFICIAL_MODEL_CATALOG_REVISION] = revision
        }
    }

    suspend fun updateSettings(transform: (Settings) -> Settings) {
        ensureInitialized()
        // 只关心「不息屏」这一项的翻转：关掉时当前会话必须立刻放锁，打开时立刻补锁，
        // 否则用户改了开关却要等下一次开屏才生效（ETA-04）。
        var keepScreenOnAfter: Boolean? = null
        writePreferences { prefs ->
            val current = prefs.toSettings()
            val updated = transform(current)
            if (current.virtualScreenKeepScreenOn != updated.virtualScreenKeepScreenOn) {
                keepScreenOnAfter = updated.virtualScreenKeepScreenOn
            }
            prefs.putOrRemove(SELECTED_PROVIDER_ID, updated.selectedProviderId)
            prefs.putOrRemove(SELECTED_MODEL_ID, updated.selectedModelId)
            prefs[MEMORY_ENABLED] = updated.memoryEnabled
            prefs[AUTO_MEMORY_ENABLED] = updated.autoMemoryEnabled
            prefs[MEMORY_AUTO_COMPACT_ENABLED] = updated.memoryAutoCompactEnabled
            prefs[SHOW_REASONING] = updated.showReasoning
            prefs[USAGE_BUDGET_ENABLED] = updated.usageBudgetEnabled
            prefs[USAGE_BUDGET_DAILY_TOKENS] = updated.usageBudgetDailyTokens.coerceAtLeast(0)
            prefs.putOrRemove(LAST_TRANSLATION_LANGUAGE, updated.lastTranslationLanguage?.takeIf { it.isNotBlank() })
            prefs[CHAT_KEEP_SCREEN_ON] = updated.chatKeepScreenOn
            prefs[AUTO_SKILLS_ENABLED] = updated.autoSkillsEnabled
            prefs[VIRTUAL_SCREEN_ENABLED] = updated.virtualScreenEnabled
            prefs[VIRTUAL_SCREEN_OFF_ENABLED] = updated.virtualScreenOffEnabled
            prefs[VIRTUAL_SCREEN_FALLBACK_ENABLED] = updated.virtualScreenFallbackEnabled
            prefs[VIRTUAL_SCREEN_AUTO_RESTART_APPS] = updated.virtualScreenAutoRestartApps
            prefs[VIRTUAL_SCREEN_IDLE_TIMEOUT] = io.github.mangi.eta.data.model.VirtualScreenIdleTimeout.normalize(updated.virtualScreenIdleTimeoutMinutes)
            prefs[VIRTUAL_SCREEN_KEEP_SCREEN_ON] = updated.virtualScreenKeepScreenOn
            prefs[VIRTUAL_SCREEN_FLOAT_WINDOW] = updated.virtualScreenFloatWindowEnabled
            prefs[VIRTUAL_SCREEN_FLOAT_EDGE_COLLAPSE] = updated.virtualScreenFloatEdgeCollapseEnabled
            prefs[VIRTUAL_SCREEN_FLOAT_WIDTH] = updated.virtualScreenFloatWindowWidthDp
            prefs[VIRTUAL_SCREEN_FLOAT_HEIGHT] = updated.virtualScreenFloatWindowHeightDp
            prefs[VIRTUAL_SCREEN_FLOAT_ALPHA] = updated.virtualScreenFloatWindowAlpha
            prefs[VIRTUAL_SCREEN_FLOAT_POS_X] = updated.virtualScreenFloatWindowPosX
            prefs[VIRTUAL_SCREEN_FLOAT_POS_Y] = updated.virtualScreenFloatWindowPosY
            prefs.putOrRemove(VIRTUAL_SCREEN_FLOAT_ANCHOR, updated.virtualScreenFloatWindowAnchor.takeIf { it.isNotEmpty() })
            prefs[AUTO_BACKUP_ENABLED] = updated.autoBackupEnabled
            prefs[OVERLAY_FLUID_PINNED] = updated.overlayFluidPinned
            prefs[OVERLAY_FLUID_DOWNGRADE] = updated.overlayFluidDowngrade
            prefs[RECENT_OPENED_IDS] = updated.recentOpenedConversationIds
            prefs[AUTO_BACKUP_INTERVAL] = updated.autoBackupIntervalHours
                .coerceIn(1, io.github.mangi.eta.data.model.AutoBackupInterval.MAX_MINUTES / 60)
            prefs[AUTO_BACKUP_INTERVAL_MINUTES] =
                io.github.mangi.eta.data.model.AutoBackupInterval.normalize(updated.autoBackupIntervalMinutes)
            prefs[AUTO_BACKUP_KEEP] = io.github.mangi.eta.data.model.AutoBackupKeepCount.normalize(updated.autoBackupKeepCount)
            // 备份的运行态（上次时间 / 指纹 / 文件名 / 失败原因）只由 setAutoBackupState 单独写，
            // 这里不再回写：设置页的快照通常早于本次备份完成，回写会把刚跑完的状态又冲成旧值。
            prefs.putOrRemove(AUTO_BACKUP_DIRECTORY, updated.autoBackupDirectory)
            prefs[AUTO_BACKUP_FORMAT] = io.github.mangi.eta.data.model.AutoBackupFormat.normalize(updated.autoBackupFormat)
            prefs[DIAG_PATROL_ENABLED] = updated.diagPatrolEnabled
            prefs[DIAG_PATROL_INTERVAL] = io.github.mangi.eta.core.DiagnosticsPatrolInterval
                .normalize(updated.diagPatrolIntervalMinutes)
            prefs[DIAG_PATROL_KEEP] = updated.diagPatrolKeepCount.coerceIn(1, 60)
            prefs[DIAG_PATROL_ONLY_ABNORMAL] = updated.diagPatrolNotifyOnlyAbnormal
            prefs[DIAG_PATROL_LAST_AT] = updated.diagPatrolLastAt
            prefs.putOrRemove(DIAG_PATROL_LAST_FILE, updated.diagPatrolLastFile)
            prefs.putOrRemove(DIAG_PATROL_LAST_LEVEL, updated.diagPatrolLastLevel)
            prefs.putOrRemove(DIAG_PATROL_LAST_SUMMARY, updated.diagPatrolLastSummary)
            prefs.remove(stringPreferencesKey("vivo_atomic_scene"))
            prefs.putAppearance(updated.appearance.normalized())
        }
        keepScreenOnAfter?.let { enabled ->
            appContext?.let { context ->
                runCatching { io.github.mangi.eta.agent.display.VirtualScreenWakeLock.sync(context, enabled) }
            }
        }
    }

    suspend fun autoBackupLastAt(): Long = settings().autoBackupLastAt

    /** 备份状态单独写，走独立 edit，避免与设置页的表单改动互相覆盖。 */
    suspend fun setAutoBackupState(
        lastAt: Long,
        fingerprint: String,
        fileName: String,
        error: String = "",
        errorAt: Long = 0L,
    ) {
        ensureInitialized()
        writePreferences { prefs ->
            prefs[AUTO_BACKUP_LAST_AT] = lastAt
            if (fingerprint.isBlank()) prefs.remove(AUTO_BACKUP_FINGERPRINT)
            else prefs[AUTO_BACKUP_FINGERPRINT] = fingerprint
            if (fileName.isBlank()) prefs.remove(AUTO_BACKUP_LAST_FILE)
            else prefs[AUTO_BACKUP_LAST_FILE] = fileName
            if (error.isBlank()) {
                prefs.remove(AUTO_BACKUP_LAST_ERROR)
                prefs.remove(AUTO_BACKUP_LAST_ERROR_AT)
            } else {
                prefs[AUTO_BACKUP_LAST_ERROR] = error
                prefs[AUTO_BACKUP_LAST_ERROR_AT] = errorAt
            }
        }
    }

    fun selectedProviderIdFlow(): Flow<String?> =
        settingsFlow().map { it.selectedProviderId }

    fun selectedModelIdFlow(): Flow<String?> =
        settingsFlow().map { it.selectedModelId }

    suspend fun selectedModelIdForProvider(providerId: String): String? {
        ensureInitialized()
        return dataStore.data
            .catch { cause ->
                if (cause is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw cause
                }
            }
            .map { prefs -> prefs[selectedModelByProviderKey(providerId)] }
            .first()
    }

    fun memoryAutoCompactEnabledFlow(): Flow<Boolean> =
        settingsFlow().map { it.memoryAutoCompactEnabled }

    fun memoryEnabledFlow(): Flow<Boolean> =
        settingsFlow().map { it.memoryEnabled }

    fun showReasoningFlow(): Flow<Boolean> =
        settingsFlow().map { it.showReasoning }

    /** 已归档会话 id 列表（归档后不出现在活跃侧栏，可随时恢复）。 */
    fun archivedConversationIdsFlow(): Flow<List<String>> {
        ensureInitialized()
        return dataStore.data
            .catch { cause ->
                if (cause is IOException) emit(emptyPreferences()) else throw cause
            }
            .map { preferences -> parseStringList(preferences[ARCHIVED_CONVERSATIONS]) }
            .distinctUntilChanged()
    }

    fun usageBudgetEnabledFlow(): Flow<Boolean> =
        settingsFlow().map { it.usageBudgetEnabled }

    fun usageBudgetDailyTokensFlow(): Flow<Int> =
        settingsFlow().map { it.usageBudgetDailyTokens }

    fun lastTranslationLanguageFlow(): Flow<String?> =
        settingsFlow().map { it.lastTranslationLanguage }

    fun chatKeepScreenOnFlow(): Flow<Boolean> =
        settingsFlow().map { it.chatKeepScreenOn }

    fun linuxDistributionFlow(): Flow<String?> {
        ensureInitialized()
        return dataStore.data
            .catch { cause ->
                if (cause is IOException) emit(emptyPreferences()) else throw cause
            }
            .map { preferences -> preferences[LINUX_DISTRIBUTION] }
    }

    fun linuxBackendFlow(distribution: String): Flow<String?> {
        ensureInitialized()
        return dataStore.data.catch { cause ->
            if (cause is IOException) emit(emptyPreferences()) else throw cause
        }.map { it[stringPreferencesKey("linux_backend.$distribution")] }
    }

    suspend fun setLinuxBackend(distribution: String, backend: String?) {
        ensureInitialized()
        writePreferences { preferences ->
            val key = stringPreferencesKey("linux_backend.$distribution")
            if (backend == null) preferences.remove(key) else preferences[key] = backend
        }
    }

    fun appearanceSettingsFlow(): Flow<AppearanceSettings> =
        settingsFlow().map { it.appearance }

    suspend fun setSelectedProviderId(id: String?) {
        updateSettings { it.copy(selectedProviderId = id) }
    }

    suspend fun setSelectedModelId(id: String?) {
        updateSettings { it.copy(selectedModelId = id) }
    }

    suspend fun setSelection(providerId: String?, modelId: String?) {
        ensureInitialized()
        writePreferences { prefs ->
            val previousProviderId = prefs[SELECTED_PROVIDER_ID]
            val previousModelId = prefs[SELECTED_MODEL_ID]
            if (previousProviderId != null && previousModelId != null) {
                prefs[selectedModelByProviderKey(previousProviderId)] = previousModelId
            }

            prefs.putOrRemove(SELECTED_PROVIDER_ID, providerId)
            prefs.putOrRemove(SELECTED_MODEL_ID, modelId)
            if (providerId != null && modelId != null) {
                prefs[selectedModelByProviderKey(providerId)] = modelId
            }
        }
    }

    suspend fun clearSelectedModelIdForProvider(providerId: String) {
        ensureInitialized()
        writePreferences { prefs ->
            prefs.remove(selectedModelByProviderKey(providerId))
        }
    }

    suspend fun setMemoryAutoCompactEnabled(enabled: Boolean) {
        updateSettings { it.copy(memoryAutoCompactEnabled = enabled) }
    }

    suspend fun setMemoryEnabled(enabled: Boolean) {
        updateSettings { it.copy(memoryEnabled = enabled) }
    }

    suspend fun setShowReasoning(enabled: Boolean) {
        updateSettings { it.copy(showReasoning = enabled) }
    }

    /** 已归档会话 id 全量写回；归档是独立开关，不改动 Settings 其他字段。 */
    suspend fun setArchivedConversationIds(ids: List<String>) {
        ensureInitialized()
        writePreferences { prefs -> prefs.putOrRemove(ARCHIVED_CONVERSATIONS, stringListJson(ids)) }
    }

    suspend fun setUsageBudget(enabled: Boolean, dailyTokens: Int) {
        updateSettings { it.copy(usageBudgetEnabled = enabled, usageBudgetDailyTokens = dailyTokens.coerceAtLeast(0)) }
    }

    suspend fun setLastTranslationLanguage(tag: String?) {
        updateSettings { it.copy(lastTranslationLanguage = tag?.takeIf { it.isNotBlank() }) }
    }

    suspend fun setChatKeepScreenOn(enabled: Boolean) {
        updateSettings { it.copy(chatKeepScreenOn = enabled) }
    }

    /** 消息点赞/点踩集合：{messageId: true/false}，JSON 对象落盘。 */
    fun messageRatingsFlow(): Flow<Map<String, Boolean>> {
        ensureInitialized()
        return dataStore.data
            .catch { cause ->
                if (cause is IOException) emit(emptyPreferences()) else throw cause
            }
            .map { preferences -> parseStringMap(preferences[MESSAGE_RATINGS]) }
            .distinctUntilChanged()
    }

    suspend fun setMessageRatings(ratings: Map<String, Boolean>) {
        ensureInitialized()
        writePreferences { prefs -> prefs.putOrRemove(MESSAGE_RATINGS, stringMapJson(ratings)) }
    }

    /** 通用键值映射序列化（消息点赞集合）。 */
    private fun stringMapJson(items: Map<String, Boolean>): String = runCatching {
        val array = org.json.JSONObject()
        items.forEach { (key, value) -> array.put(key, value) }
        array.toString()
    }.getOrDefault("{}")

    private fun parseStringMap(raw: String?): Map<String, Boolean> = runCatching {
        if (raw.isNullOrBlank()) return emptyMap()
        val array = org.json.JSONObject(raw)
        val result = mutableMapOf<String, Boolean>()
        val keys = array.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = array.getBoolean(key)
        }
        result
    }.getOrDefault(emptyMap())

    /** 通用字符串列表序列化（已归档会话 id 使用）。 */
    private fun stringListJson(items: List<String>): String = runCatching {
        org.json.JSONArray(items.toTypedArray()).toString()
    }.getOrDefault("[]")

    private fun parseStringList(raw: String?): List<String> = runCatching {
        if (raw.isNullOrBlank()) return emptyList()
        val array = org.json.JSONArray(raw)
        (0 until array.length()).map { array.getString(it).trim() }.filter { it.isNotEmpty() }
    }.getOrDefault(emptyList())

    suspend fun setLinuxDistribution(value: String?) {
        ensureInitialized()
        writePreferences { preferences -> preferences.putOrRemove(LINUX_DISTRIBUTION, value) }
    }

    suspend fun setAppearanceSettings(settings: AppearanceSettings) {
        updateSettings { it.copy(appearance = settings.normalized()) }
    }

    suspend fun updateAppearanceSettings(transform: (AppearanceSettings) -> AppearanceSettings) {
        updateSettings { settings ->
            settings.copy(appearance = transform(settings.appearance).normalized())
        }
    }

    private fun ensureInitialized() {
        check(::dataStore.isInitialized) {
            "SettingsDataStore.init(context) must be called in Application.onCreate()"
        }
    }

    private fun selectedModelByProviderKey(providerId: String): Preferences.Key<String> =
        stringPreferencesKey("$SELECTED_MODEL_BY_PROVIDER_PREFIX$providerId")

    private fun MutablePreferences.putOrRemove(key: Preferences.Key<String>, value: String?) {
        if (value.isNullOrBlank()) {
            remove(key)
        } else {
            this[key] = value
        }
    }

    private fun Preferences.toSettings(): Settings = Settings(
        selectedProviderId = this[SELECTED_PROVIDER_ID],
        selectedModelId = this[SELECTED_MODEL_ID],
        memoryEnabled = this[MEMORY_ENABLED] ?: true,
        autoMemoryEnabled = this[AUTO_MEMORY_ENABLED] ?: true,
        memoryAutoCompactEnabled = this[MEMORY_AUTO_COMPACT_ENABLED] ?: true,
        showReasoning = this[SHOW_REASONING] ?: true,
        usageBudgetEnabled = this[USAGE_BUDGET_ENABLED] ?: false,
        usageBudgetDailyTokens = (this[USAGE_BUDGET_DAILY_TOKENS] ?: 0).coerceAtLeast(0),
        lastTranslationLanguage = this[LAST_TRANSLATION_LANGUAGE]?.takeIf { it.isNotBlank() },
        chatKeepScreenOn = this[CHAT_KEEP_SCREEN_ON] ?: true,
        autoSkillsEnabled = this[AUTO_SKILLS_ENABLED] ?: true,
        virtualScreenEnabled = this[VIRTUAL_SCREEN_ENABLED] ?: false,
        virtualScreenOffEnabled = this[VIRTUAL_SCREEN_OFF_ENABLED] ?: false,
        virtualScreenFallbackEnabled = this[VIRTUAL_SCREEN_FALLBACK_ENABLED] ?: false,
        virtualScreenAutoRestartApps = this[VIRTUAL_SCREEN_AUTO_RESTART_APPS] ?: false,
        virtualScreenIdleTimeoutMinutes = io.github.mangi.eta.data.model.VirtualScreenIdleTimeout.normalize(this[VIRTUAL_SCREEN_IDLE_TIMEOUT] ?: io.github.mangi.eta.data.model.VirtualScreenIdleTimeout.DEFAULT_MINUTES),
        virtualScreenKeepScreenOn = this[VIRTUAL_SCREEN_KEEP_SCREEN_ON] ?: true,
        virtualScreenFloatWindowEnabled = this[VIRTUAL_SCREEN_FLOAT_WINDOW] ?: false,
        virtualScreenFloatEdgeCollapseEnabled = this[VIRTUAL_SCREEN_FLOAT_EDGE_COLLAPSE] ?: true,
        virtualScreenFloatWindowWidthDp = this[VIRTUAL_SCREEN_FLOAT_WIDTH] ?: 0,
        virtualScreenFloatWindowHeightDp = this[VIRTUAL_SCREEN_FLOAT_HEIGHT] ?: 0,
        virtualScreenFloatWindowAlpha = this[VIRTUAL_SCREEN_FLOAT_ALPHA] ?: 0.85f,
        virtualScreenFloatWindowPosX = this[VIRTUAL_SCREEN_FLOAT_POS_X] ?: 16,
        virtualScreenFloatWindowPosY = this[VIRTUAL_SCREEN_FLOAT_POS_Y] ?: 120,
        virtualScreenFloatWindowAnchor = this[VIRTUAL_SCREEN_FLOAT_ANCHOR].orEmpty(),
        autoBackupEnabled = this[AUTO_BACKUP_ENABLED] ?: false,
        overlayFluidPinned = this[OVERLAY_FLUID_PINNED] ?: false,
        overlayFluidDowngrade = this[OVERLAY_FLUID_DOWNGRADE] ?: false,
        recentOpenedConversationIds = this[RECENT_OPENED_IDS] ?: "",
        autoBackupIntervalMinutes = io.github.mangi.eta.data.model.AutoBackupInterval.effectiveMinutes(
            this[AUTO_BACKUP_INTERVAL_MINUTES] ?: 0,
            this[AUTO_BACKUP_INTERVAL] ?: 24,
        ),
        autoBackupIntervalHours = io.github.mangi.eta.data.model.AutoBackupInterval.fromLegacyHours(
            this[AUTO_BACKUP_INTERVAL] ?: 24,
        ) / 60,
        autoBackupKeepCount = io.github.mangi.eta.data.model.AutoBackupKeepCount.normalize(this[AUTO_BACKUP_KEEP] ?: 5),
        autoBackupLastAt = this[AUTO_BACKUP_LAST_AT] ?: 0L,
        autoBackupFingerprint = this[AUTO_BACKUP_FINGERPRINT].orEmpty(),
        autoBackupLastFileName = this[AUTO_BACKUP_LAST_FILE].orEmpty(),
        autoBackupLastError = this[AUTO_BACKUP_LAST_ERROR].orEmpty(),
        autoBackupLastErrorAt = this[AUTO_BACKUP_LAST_ERROR_AT] ?: 0L,
        autoBackupDirectory = this[AUTO_BACKUP_DIRECTORY].orEmpty(),
        autoBackupFormat = io.github.mangi.eta.data.model.AutoBackupFormat.normalize(
            this[AUTO_BACKUP_FORMAT].orEmpty(),
        ),
        diagPatrolEnabled = this[DIAG_PATROL_ENABLED] ?: false,
        diagPatrolIntervalMinutes = io.github.mangi.eta.core.DiagnosticsPatrolInterval.normalize(
            this[DIAG_PATROL_INTERVAL] ?: io.github.mangi.eta.core.DiagnosticsPatrolInterval.DEFAULT_MINUTES,
        ),
        diagPatrolKeepCount = (this[DIAG_PATROL_KEEP] ?: 30).coerceIn(1, 60),
        diagPatrolNotifyOnlyAbnormal = this[DIAG_PATROL_ONLY_ABNORMAL] ?: true,
        diagPatrolLastAt = this[DIAG_PATROL_LAST_AT] ?: 0L,
        diagPatrolLastFile = this[DIAG_PATROL_LAST_FILE].orEmpty(),
        diagPatrolLastLevel = this[DIAG_PATROL_LAST_LEVEL].orEmpty(),
        diagPatrolLastSummary = this[DIAG_PATROL_LAST_SUMMARY].orEmpty(),
        appearance = AppearanceSettings(
            themeMode = AppearanceThemeMode.fromPersistedValue(this[APPEARANCE_THEME_MODE]),
            monetEnabled = this[APPEARANCE_MONET_ENABLED] ?: false,
            paletteStyle = AppearancePaletteStyle.fromPersistedValue(this[APPEARANCE_PALETTE_STYLE]),
            accentColor = AppearanceAccentColor.fromPersistedValue(this[APPEARANCE_ACCENT_COLOR]),
            pureBlackEnabled = this[APPEARANCE_PURE_BLACK_ENABLED] ?: false,
            blurEnabled = this[APPEARANCE_BLUR_ENABLED] ?: true,
            topBarBlurStyle = AppearanceTopBarBlurStyle.fromPersistedValue(
                this[APPEARANCE_TOP_BAR_BLUR_STYLE],
            ),
            swipeDismissEnabled = this[APPEARANCE_SWIPE_DISMISS_ENABLED] ?: true,
            predictiveBackEnabled = this[APPEARANCE_PREDICTIVE_BACK_ENABLED] ?: true,
            interfaceScale = this[APPEARANCE_INTERFACE_SCALE] ?: DEFAULT_INTERFACE_SCALE,
            showMessageTime = this[APPEARANCE_SHOW_MESSAGE_TIME] ?: false,
            enterToSendEnabled = this[APPEARANCE_ENTER_TO_SEND_ENABLED] ?: false,
            chatChromeStyle = ChatChromeStyle.fromPersistedValue(this[APPEARANCE_CHAT_CHROME_STYLE]),
            // 脏 JSON / 老版本缺字段一律静默回退默认配置，不阻塞整份外观设置读取。
            chatBackground = this[APPEARANCE_CHAT_BACKGROUND_JSON]?.let { raw ->
                runCatching { speechJson.decodeFromString<ChatBackgroundSettings>(raw) }.getOrNull()
            } ?: ChatBackgroundSettings(),
            appIconId = this[APPEARANCE_APP_ICON_ID]?.takeIf { it.isNotBlank() } ?: "default",
        ).normalized(),
    )

    private fun MutablePreferences.putAppearance(settings: AppearanceSettings) {
        val normalized = settings.normalized()
        this[APPEARANCE_THEME_MODE] = normalized.themeMode.persistedValue
        this[APPEARANCE_MONET_ENABLED] = normalized.monetEnabled
        this[APPEARANCE_PALETTE_STYLE] = normalized.paletteStyle.persistedValue
        this[APPEARANCE_ACCENT_COLOR] = normalized.accentColor.persistedValue
        this[APPEARANCE_PURE_BLACK_ENABLED] = normalized.pureBlackEnabled
        this[APPEARANCE_BLUR_ENABLED] = normalized.blurEnabled
        this[APPEARANCE_TOP_BAR_BLUR_STYLE] = normalized.topBarBlurStyle.persistedValue
        this[APPEARANCE_SWIPE_DISMISS_ENABLED] = normalized.swipeDismissEnabled
        this[APPEARANCE_PREDICTIVE_BACK_ENABLED] = normalized.predictiveBackEnabled
        this[APPEARANCE_INTERFACE_SCALE] = normalized.interfaceScale
        this[APPEARANCE_SHOW_MESSAGE_TIME] = normalized.showMessageTime
        this[APPEARANCE_ENTER_TO_SEND_ENABLED] = normalized.enterToSendEnabled
        this[APPEARANCE_CHAT_CHROME_STYLE] = normalized.chatChromeStyle.persistedValue
        this[APPEARANCE_CHAT_BACKGROUND_JSON] = speechJson.encodeToString(normalized.chatBackground)
        this[APPEARANCE_APP_ICON_ID] = normalized.appIconId
    }
}
