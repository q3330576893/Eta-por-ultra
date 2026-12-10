package io.github.mangi.eta.data.update

import java.net.URI

/**
 * Eta Ultra 公开仓库与更新链接集中配置：GitHub Release 兜底 + 仓内 update.json 实时镜像。
 *
 * 所有外部链接在交给 `Intent` / `Uri.parse` 之前都必须经过 [normalizeHttpsUrl]：
 * 只放行 http(s) 绝对地址并统一升级为 https，file/content/javascript/intent 等协议一律拒绝。
 */
internal object EtaUltraLinks {
    const val REPO_URL = "https://github.com/q3330576893/Eta-por-ultra"
    const val ISSUES_URL = "https://github.com/q3330576893/Eta-por-ultra/issues"
    const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/q3330576893/Eta-por-ultra/releases/latest"
    const val LATEST_RELEASE_WEB_URL = "https://github.com/q3330576893/Eta-por-ultra/releases/latest"

    /** 发布资产固定文件名；APK 下载与安装校验都以它为准。 */
    const val APK_ASSET_NAME = "Eta-Ultra.apk"

    /** 无版本信息时的兜底下载入口，始终指向 latest 资产。 */
    const val LATEST_APK_DOWNLOAD_URL = "$REPO_URL/releases/latest/download/$APK_ASSET_NAME"

    /** 长期网盘分享；留空表示没有固定分享，弹窗里对应按钮隐藏。 */
    const val DEFAULT_QUARK_URL = ""
    const val DEFAULT_QUARK_PASSCODE = ""
    const val DEFAULT_BAIDU_URL = ""
    const val DEFAULT_BAIDU_PASSCODE = ""

    const val UPDATE_MANIFEST_BRANCH = "main"
    const val UPDATE_MANIFEST_RAW_URL =
        "https://raw.githubusercontent.com/q3330576893/Eta-por-ultra/$UPDATE_MANIFEST_BRANCH/update.json"
    const val CHANGELOG_WEB_URL =
        "https://github.com/q3330576893/Eta-por-ultra/blob/$UPDATE_MANIFEST_BRANCH/CHANGELOG.md"

    /** 无缓存实时反代优先，避开 raw 的缓存与 301 回源问题，末位直连 raw 兜底。 */
    val UPDATE_MANIFEST_URLS: List<String> = listOf(
        "https://gh-proxy.com/$UPDATE_MANIFEST_RAW_URL",
        "https://ghfast.top/$UPDATE_MANIFEST_RAW_URL",
        "https://ghproxy.net/$UPDATE_MANIFEST_RAW_URL",
        UPDATE_MANIFEST_RAW_URL,
    ).mapNotNull { normalizeHttpsUrl(it) }.distinct()

    /** 单个外部链接的长度上限，超长链接直接判为无效。 */
    private const val MAX_URL_LENGTH = 2048

    /**
     * 归一化外部链接：只接受 http/https 绝对地址并升级为 https；
     * 其余协议、缺少主机名、带 userinfo（`user:pass@host`）或超长的链接返回 null。
     */
    fun normalizeHttpsUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_URL_LENGTH) return null
        val parsed = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (parsed.host.isNullOrBlank()) return null
        if (!parsed.userInfo.isNullOrEmpty()) return null
        // 统一用小写 https 重建，顺带消除 "HTTP://" 之类的大小写差异。
        val separator = trimmed.indexOf("://")
        if (separator <= 0) return null
        return "https" + trimmed.substring(separator)
    }
}
