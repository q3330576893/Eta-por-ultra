package io.github.mangi.eta.data.model

import kotlinx.serialization.Serializable

const val MIN_INTERFACE_SCALE = 0.75f
const val MAX_INTERFACE_SCALE = 1.2f
const val DEFAULT_INTERFACE_SCALE = 1f

/** 聊天背景类型：无背景 / 预设渐变 / 自定义图片壁纸。 */
@Serializable
enum class ChatBackgroundType(val persistedValue: String) {
    NONE("none"),
    PRESET_GRADIENT("preset_gradient"),
    CUSTOM_IMAGE("custom_image");

    companion object {
        fun fromPersistedValue(value: String?): ChatBackgroundType =
            entries.firstOrNull { it.persistedValue == value } ?: NONE
    }
}

/** 消息卡片底板样式：通透 / 实色卡片 / 半透明卡片。 */
@Serializable
enum class ChatMessageSurfaceStyle(val persistedValue: String) {
    TRANSPARENT("transparent"),
    SOLID_CARD("solid_card"),
    TRANSLUCENT_CARD("translucent_card");

    companion object {
        fun fromPersistedValue(value: String?): ChatMessageSurfaceStyle =
            entries.firstOrNull { it.persistedValue == value } ?: SOLID_CARD
    }
}

/**
 * 聊天区背景与消息底板配置。
 *
 * 全部字段都有安全默认值，因此老版本只存了其余外观字段时反序列化不会失败；
 * 任何脏数据（手改的 presetId、越界的模糊度）都由渲染层兜底，不需要调用侧判空。
 */
@Serializable
data class ChatBackgroundSettings(
    val type: ChatBackgroundType = ChatBackgroundType.NONE,
    val presetId: String = "mist_blue",
    val customImagePath: String? = null,
    /** 壁纸模糊半径（dp），0 表示不模糊；仅 Android 12+ 生效。 */
    val blurDp: Float = 0f,
    /** 背景压暗蒙版透明度，避免亮壁纸吃掉正文对比度。 */
    val dimAlpha: Float = 0.16f,
    val surfaceStyle: ChatMessageSurfaceStyle = ChatMessageSurfaceStyle.SOLID_CARD,
    /** 半透明卡片的底板透明度，与 [surfaceStyle] 联动。 */
    val cardAlpha: Float = 0.92f,
    /**
     * 用户是否主动选过消息材质。老数据默认 false：升级后保持改动前的通透观感，
     * 不会在默认纯色背景下突然全员铺卡；用户在设置里手动切换过材质之后才置 true。
     */
    val userPickedSurface: Boolean = false,
)

/** 聊天界面观感：扁平极简（默认）/ 主页液态玻璃。 */
@Serializable
enum class ChatChromeStyle(val persistedValue: String) {
    FLAT_MINIMAL("flat_minimal"),
    LIQUID_GLASS("liquid_glass");

    companion object {
        fun fromPersistedValue(value: String?): ChatChromeStyle =
            entries.firstOrNull { it.persistedValue == value } ?: FLAT_MINIMAL
    }
}

/** 空态建议卡来源：智能推荐 / 自定义快捷提示词 / 隐藏。 */
@Serializable
enum class EmptyStateSuggestionMode(val persistedValue: String) {
    SMART("smart"),
    CUSTOM("custom"),
    HIDDEN("hidden"),
    ;

    companion object {
        fun fromPersistedValue(value: String?): EmptyStateSuggestionMode =
            entries.firstOrNull { it.persistedValue == value } ?: SMART
    }
}

/** 用户自定义的空态快捷提示词，最多保留 6 条。 */
@Serializable
data class CustomQuickPrompt(
    val id: String,
    val title: String,
    val prompt: String,
    val sendImmediately: Boolean = false,
)

@Serializable
data class AppearanceSettings(
    val themeMode: AppearanceThemeMode = AppearanceThemeMode.SYSTEM,
    val monetEnabled: Boolean = false,
    val paletteStyle: AppearancePaletteStyle = AppearancePaletteStyle.TONAL_SPOT,
    val accentColor: AppearanceAccentColor = AppearanceAccentColor.SYSTEM,
    val pureBlackEnabled: Boolean = false,
    val blurEnabled: Boolean = true,
    val topBarBlurStyle: AppearanceTopBarBlurStyle = AppearanceTopBarBlurStyle.GAUSSIAN,
    val swipeDismissEnabled: Boolean = true,
    val predictiveBackEnabled: Boolean = true,
    val interfaceScale: Float = DEFAULT_INTERFACE_SCALE,
    /** 是否在消息气泡上显示发送时间；默认关闭，老数据无损兼容。 */
    val showMessageTime: Boolean = false,
    /** 回车键发送消息：开启后输入法 Send/物理回车直接提交，Shift+回车仍换行；默认关闭。 */
    val enterToSendEnabled: Boolean = false,
    /** 主页观感：扁平极简（默认）或液态玻璃。 */
    val chatChromeStyle: ChatChromeStyle = ChatChromeStyle.FLAT_MINIMAL,
    /** 聊天区背景与消息底板。 */
    val chatBackground: ChatBackgroundSettings = ChatBackgroundSettings(),
    /**
     * 桌面图标样式 id（对应 ui/icon/AppIconCatalog 的 preset.id，"default" 即主图标）。
     * 这里只记录用户选择；实际生效靠启用对应的 launcher activity-alias。
     */
    val appIconId: String = "default",
    /** 空态建议卡来源与自定义条目。 */
    val emptyStateSuggestionMode: EmptyStateSuggestionMode = EmptyStateSuggestionMode.SMART,
    val hideEmptyStateGreeting: Boolean = false,
    val customQuickPrompts: List<CustomQuickPrompt> = emptyList(),
    /** 每日 token 预算，0 表示不限制；用于用量面板告警。 */
    val dailyTokenBudget: Long = 0L,
) {
    fun normalized(): AppearanceSettings = copy(
        appIconId = appIconId.ifBlank { "default" },
        interfaceScale = normalizeInterfaceScale(interfaceScale),
        customQuickPrompts = customQuickPrompts
            .filter { it.title.isNotBlank() && it.prompt.isNotBlank() }
            .take(6),
        dailyTokenBudget = dailyTokenBudget.coerceAtLeast(0L),
        chatBackground = chatBackground.copy(
            blurDp = normalizeChatBackgroundBlurDp(chatBackground.blurDp),
            dimAlpha = normalizeChatBackgroundDimAlpha(chatBackground.dimAlpha),
            cardAlpha = normalizeChatMessageCardAlpha(chatBackground.cardAlpha),
            presetId = chatBackground.presetId.ifBlank { "mist_blue" },
            customImagePath = chatBackground.customImagePath?.takeIf { it.isNotBlank() },
        ),
    )
}

@Serializable
enum class AppearanceThemeMode(val persistedValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceThemeMode =
            entries.firstOrNull { it.persistedValue == value } ?: SYSTEM
    }
}

@Serializable
enum class AppearancePaletteStyle(val persistedValue: String) {
    TONAL_SPOT("tonal_spot"),
    NEUTRAL("neutral"),
    VIBRANT("vibrant"),
    EXPRESSIVE("expressive"),
    RAINBOW("rainbow"),
    FRUIT_SALAD("fruit_salad"),
    MONOCHROME("monochrome"),
    FIDELITY("fidelity"),
    CONTENT("content");

    companion object {
        fun fromPersistedValue(value: String?): AppearancePaletteStyle =
            entries.firstOrNull { it.persistedValue == value } ?: TONAL_SPOT
    }
}

@Serializable
enum class AppearanceAccentColor(val persistedValue: String) {
    SYSTEM("system"),
    BLUE("blue"),
    PURPLE("purple"),
    PINK("pink"),
    RED("red"),
    ORANGE("orange"),
    YELLOW("yellow"),
    GREEN("green"),
    TEAL("teal");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceAccentColor =
            entries.firstOrNull { it.persistedValue == value } ?: SYSTEM
    }
}

@Serializable
enum class AppearanceTopBarBlurStyle(val persistedValue: String) {
    GAUSSIAN("gaussian"),
    PROGRESSIVE("progressive");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceTopBarBlurStyle =
            entries.firstOrNull { it.persistedValue == value } ?: GAUSSIAN
    }
}

fun normalizeInterfaceScale(value: Float): Float =
    if (value.isFinite()) {
        value.coerceIn(MIN_INTERFACE_SCALE, MAX_INTERFACE_SCALE)
    } else {
        DEFAULT_INTERFACE_SCALE
    }

/** 壁纸模糊度：0..24dp，非法值归零。 */
fun normalizeChatBackgroundBlurDp(value: Float): Float =
    if (value.isFinite()) value.coerceIn(0f, 24f) else 0f

/** 背景压暗蒙版：0..0.7，非法值退回默认 0.16。 */
fun normalizeChatBackgroundDimAlpha(value: Float): Float =
    if (value.isFinite()) value.coerceIn(0f, 0.7f) else 0.16f

/** 半透明卡片底板透明度：0.55..0.96，非法值退回默认 0.92。 */
fun normalizeChatMessageCardAlpha(value: Float): Float =
    if (value.isFinite()) value.coerceIn(0.55f, 0.96f) else 0.92f
