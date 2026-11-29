package io.github.mangi.eta.agent.diagnostics

import android.content.Context
import android.content.pm.ApplicationInfo
import io.github.mangi.eta.BuildConfig
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/**
 * 本机安装包身份：只读自身 PackageInfo 与 base.apk 字节，不触碰签名私钥、不发起网络请求。
 *
 * 用途是 ETA11「本地 / 公开 APK 身份一致性」：公开 Release 页给出 Eta-Ultra.apk 的 SHA-256，
 * 用户把它粘贴进诊断页，与本机 base.apk 的流式 SHA-256 做三方比对。整文件不入内存，
 * 以 32 KiB 块滚动更新摘要；读取失败时 sha256 为 null，UI 显示「未核验」而不是伪造值。
 */
data class LocalReleaseIdentity(
    val applicationId: String,
    val versionName: String,
    val versionCode: Long,
    val sha256: String?,
    val isDebug: Boolean,
) {
    val displaySha256: String get() = sha256 ?: ""
}

object ReleaseIdentityReader {

    private const val BLOCK_SIZE = 32 * 1024
    private const val MAX_APK_BYTES = 512L * 1024 * 1024

    /** 流式 SHA-256，hex 小写；空文件得到 e3b0c442…b855。整文件不入内存，超过 [MAX_APK_BYTES] 拒绝读取。 */
    @Throws(IOException::class)
    fun computeApkSha256(file: File): String = file.inputStream().use(::sha256Of)

    /** 读取自身安装身份。任何读取异常都收敛成 sha256 = null，其余字段来自 PackageInfo / BuildConfig。 */
    fun read(context: Context): LocalReleaseIdentity {
        val pm = context.packageManager
        val own = pm.getPackageInfo(context.packageName, 0)
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val sha = runCatching {
            own.applicationInfo?.sourceDir?.let { computeApkSha256(File(it)) }
        }.getOrNull()
        return LocalReleaseIdentity(
            applicationId = own.packageName,
            versionName = own.versionName ?: BuildConfig.VERSION_NAME,
            versionCode = own.longVersionCode,
            sha256 = sha,
            isDebug = debuggable || BuildConfig.BUILD_TYPE != "release",
        )
    }

    /** 对任意输入流做流式 SHA-256，供测试与 ZIP 条目等非文件来源复用。 */
    @Throws(IOException::class)
    fun sha256Of(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val block = ByteArray(BLOCK_SIZE)
        var total = 0L
        while (true) {
            val count = input.read(block)
            if (count < 0) break
            total += count
            require(total <= MAX_APK_BYTES) { "APK_SIZE_LIMIT" }
            digest.update(block, 0, count)
        }
        return toHex(digest.digest())
    }

    private fun toHex(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        for (byte in bytes) {
            val value = byte.toInt() and 0xff
            out.append(HEX[value ushr 4]).append(HEX[value and 0x0f])
        }
        return out.toString()
    }

    private const val HEX = "0123456789abcdef"

    /** 供 UI 做三态比对：公开 SHA 规范化后与本机 SHA 做大小写无关的精确比对。 */
    fun normalizeSha256(raw: String): String? {
        val cleaned = raw.trim().lowercase()
        return cleaned.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
    }
}
