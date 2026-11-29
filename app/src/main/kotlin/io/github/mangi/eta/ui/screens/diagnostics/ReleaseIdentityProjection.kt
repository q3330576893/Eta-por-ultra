package io.github.mangi.eta.ui.screens.diagnostics

import io.github.mangi.eta.agent.diagnostics.LocalReleaseIdentity
import io.github.mangi.eta.agent.diagnostics.ReleaseIdentityReader

/**
 * 「安装包身份 / 发布核验」分组的纯投影：输入是本机身份与用户粘贴的公开 SHA 文本，
 * 输出是可以直接渲染的三态与格式化字段。不含 Context、Compose 或网络依赖，便于 JVM 回归。
 */
internal enum class ReleaseIdentityVerdict { MATCH, MISMATCH, UNVERIFIED }

internal data class ReleaseIdentityProjection(
    val applicationId: String,
    val versionName: String,
    val versionCode: Long,
    val localSha256: String,
    val isDebug: Boolean,
    val publicShaInput: String,
    val verdict: ReleaseIdentityVerdict,
) {
    val comparisonLabel: String
        get() = when (verdict) {
            ReleaseIdentityVerdict.MATCH -> "MATCH"
            ReleaseIdentityVerdict.MISMATCH -> "MISMATCH"
            ReleaseIdentityVerdict.UNVERIFIED -> "UNVERIFIED"
        }

    companion object {
        const val UNKNOWN = "unknown"

        /** 页面尚未读到 PackageInfo 时的占位身份；所有字段均为 UNKNOWN，verdict 恒为 UNVERIFIED。 */
        val UNKNOWN_IDENTITY: ReleaseIdentityProjection = ReleaseIdentityProjection(
            applicationId = UNKNOWN,
            versionName = UNKNOWN,
            versionCode = 0L,
            localSha256 = UNKNOWN,
            isDebug = false,
            publicShaInput = "",
            verdict = ReleaseIdentityVerdict.UNVERIFIED,
        )

        /**
         * 三态规则（顺序即优先级）：
         * 1. 本机 SHA 读不到 → UNVERIFIED（无法比对，不是不一致）
         * 2. 用户输入为空 → UNVERIFIED（尚未核验）
         * 3. 输入不是 64 位 hex → UNVERIFIED（格式错误不算不一致，避免误报）
         * 4. 规范化后精确相等 → MATCH，否则 MISMATCH
         */
        fun of(localSha256: String?, publicInput: String, applicationId: String, versionName: String, versionCode: Long, isDebug: Boolean): ReleaseIdentityProjection {
            val local = localSha256?.trim()?.lowercase().orEmpty()
            val input = publicInput.trim()
            val localValid = local.matches(Regex("[0-9a-f]{64}"))
            val publicValid = ReleaseIdentityReader.normalizeSha256(input)
            val verdict = when {
                !localValid -> ReleaseIdentityVerdict.UNVERIFIED
                input.isEmpty() -> ReleaseIdentityVerdict.UNVERIFIED
                publicValid == null -> ReleaseIdentityVerdict.UNVERIFIED
                publicValid == local -> ReleaseIdentityVerdict.MATCH
                else -> ReleaseIdentityVerdict.MISMATCH
            }
            return ReleaseIdentityProjection(
                applicationId = applicationId,
                versionName = versionName,
                versionCode = versionCode,
                localSha256 = local.ifEmpty { UNKNOWN },
                isDebug = isDebug,
                publicShaInput = input,
                verdict = verdict,
            )
        }

        /** 版本号格式：3.5.6 (2026112100)；未知字段用 [UNKNOWN]。 */
        fun formatVersion(versionName: String, versionCode: Long): String =
            "${versionName.ifBlank { UNKNOWN }} ($versionCode)"

        /** SHA 显示：64 位 hex 每 16 位插一个空格便于折行，不改变复制值。 */
        fun displaySha(sha: String): String =
            if (sha.length == 64 && sha.matches(Regex("[0-9a-f]{64}"))) {
                sha.chunked(16).joinToString(" ")
            } else {
                sha
            }

        /** 「复制完整身份」导出的多行文本；只含公开字段，不含任何签名材料。 */
        fun exportText(
            applicationId: String,
            versionName: String,
            versionCode: Long,
            localSha256: String,
            isDebug: Boolean,
        ): String = buildString {
            appendLine("applicationId: $applicationId")
            appendLine("versionName: $versionName")
            appendLine("versionCode: $versionCode")
            appendLine("sha256: $localSha256")
            append("build: ${if (isDebug) "debug" else "release"}")
        }

        /** 由 [ReleaseIdentityReader.read] 的结果投影；sha256 为 null 时按「本机读不到」处理。 */
        fun fromLocal(identity: LocalReleaseIdentity, publicInput: String = ""): ReleaseIdentityProjection = of(
            localSha256 = identity.sha256,
            publicInput = publicInput,
            applicationId = identity.applicationId,
            versionName = identity.versionName,
            versionCode = identity.versionCode,
            isDebug = identity.isDebug,
        )
    }

    /** 固定本机身份，只替换用户输入并重新计算三态；页面「比对」按钮的唯一入口。 */
    fun withPublicInput(publicInput: String): ReleaseIdentityProjection = of(
        localSha256 = localSha256,
        publicInput = publicInput,
        applicationId = applicationId,
        versionName = versionName,
        versionCode = versionCode,
        isDebug = isDebug,
    )

    /** 复制完整身份用的多行文本，与 [exportText] 同格式。 */
    fun exportText(): String = exportText(applicationId, versionName, versionCode, localSha256, isDebug)
}
