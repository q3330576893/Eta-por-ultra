package io.github.mangi.eta.agent.diagnostics

import java.io.ByteArrayInputStream
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * ETA11：本机安装包身份读取的纯逻辑回归。只验证流式 SHA-256、格式化与规范化；
 * [ReleaseIdentityReader.read] 依赖 PackageManager，由 Compose 渲染用例与设备验证覆盖。
 */
class ReleaseIdentityReaderTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun emptyFileHashesToSha256OfEmptyString() {
        val file = temp.newFile("empty.apk")
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            ReleaseIdentityReader.computeApkSha256(file),
        )
    }

    @Test
    fun knownSingleBlockMatchesReferenceDigest() {
        // echo -n "abc" | sha256sum → ba7816bf…
        val file = temp.newFile("abc.bin")
        file.writeBytes("abc".toByteArray(Charsets.US_ASCII))
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ReleaseIdentityReader.computeApkSha256(file),
        )
    }

    @Test
    fun multiBlockFileMatchesOneShotDigestOfSameBytes() {
        // 2.5 × 32 KiB：跨三个读取块，确认分块拼接与整文件一次读结果一致。
        val bytes = Random(20261128).nextBytes(32 * 1024 * 5 / 2)
        val file = temp.newFile("multi.bin")
        file.writeBytes(bytes)
        val oneShot = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
        assertEquals(oneShot, ReleaseIdentityReader.computeApkSha256(file))
        assertEquals(
            ReleaseIdentityReader.computeApkSha256(file),
            ReleaseIdentityReader.sha256Of(ByteArrayInputStream(bytes)),
        )
    }

    @Test
    fun exactlyOneBlockBoundaryIsHandled() {
        val bytes = ByteArray(32 * 1024) { index -> (index % 251).toByte() }
        val file = temp.newFile("block.bin")
        file.writeBytes(bytes)
        assertEquals(
            ReleaseIdentityReader.sha256Of(ByteArrayInputStream(bytes)),
            ReleaseIdentityReader.computeApkSha256(file),
        )
    }

    @Test
    fun hashOutputIsLowercaseHexOfLength64() {
        val file = temp.newFile("hex.bin")
        file.writeBytes(byteArrayOf(0x00, 0x0f, 0xf0.toByte(), 0xff.toByte()))
        val hex = ReleaseIdentityReader.computeApkSha256(file)
        assertEquals(64, hex.length)
        assertTrue(hex.matches(Regex("[0-9a-f]{64}")))
        assertFalse(hex.any { it.isUpperCase() })
    }

    @Test
    fun normalizeAcceptsUpperMixedAndSurroundingWhitespace() {
        val upper = "BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD"
        assertEquals(upper.lowercase(), ReleaseIdentityReader.normalizeSha256("  $upper \n"))
    }

    @Test
    fun normalizeRejectsWrongLengthAndNonHex() {
        assertNull(ReleaseIdentityReader.normalizeSha256("ba7816bf"))
        assertNull(ReleaseIdentityReader.normalizeSha256("z" + "a".repeat(63)))
        assertNull(ReleaseIdentityReader.normalizeSha256(""))
        assertNull(ReleaseIdentityReader.normalizeSha256("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015a ")) // 63 + space trimmed → 63
    }

    @Test
    fun normalizeRejectsEmbeddedWhitespaceInsideDigest() {
        assertNull(ReleaseIdentityReader.normalizeSha256("ba78 16bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"))
    }

    @Test
    fun identityDataClassKeepsNullableSha() {
        val identity = LocalReleaseIdentity(
            applicationId = "io.github.mangi.eta",
            versionName = "3.5.6",
            versionCode = 2026112100L,
            sha256 = null,
            isDebug = true,
        )
        assertNull(identity.sha256)
        assertEquals("", identity.displaySha256)
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
