package io.github.mangi.eta.agent.device

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** [BoundedFileCopy] 的分区安全水位护栏测试：纯 JVM，注入 storageProbe 取代真实磁盘探测。 */
class BoundedFileCopyStorageReserveTest {

    // ---------- copyWithStorageReserve：可用空间充足 ----------

    @Test
    fun copyWithStorageReserveCopiesPayloadWhenSpaceIsSufficient() {
        val payload = ByteArray(4096) { (it % 251).toByte() }
        var probeCalls = 0
        val output = ByteArrayOutputStream()

        val copied = BoundedFileCopy.copyWithStorageReserve(
            input = ByteArrayInputStream(payload),
            output = output,
            declaredBytes = payload.size.toLong(),
            policy = BoundedFileCopy.StorageReservePolicy(),
            storageProbe = {
                probeCalls++
                storageSpace(totalBytes = 8_000_000_000L, usableBytes = 4_000_000_000L)
            },
        )

        assertEquals(payload.size.toLong(), copied)
        assertArrayEquals(payload, output.toByteArray())
        assertEquals("空间充足时只应在开始前探测一次", 1, probeCalls)
    }

    // ---------- copyWithStorageReserve：初始可用空间不足 ----------

    @Test
    fun copyWithStorageReserveThrowsWhenInitialUsableBelowReserve() {
        val output = ByteArrayOutputStream()
        var probeCalls = 0

        expectInsufficientStorage {
            BoundedFileCopy.copyWithStorageReserve(
                input = ByteArrayInputStream(ByteArray(16)),
                output = output,
                declaredBytes = 16L,
                policy = reserveTwentyOfThousandPolicy(),
                storageProbe = {
                    probeCalls++
                    // total=1000 -> 保留 20 字节；可用 19 字节。
                    storageSpace(totalBytes = 1_000L, usableBytes = 19L)
                },
            )
        }

        assertEquals(0, output.size())
        assertEquals(1, probeCalls)
    }

    @Test
    fun copyWithStorageReserveThrowsWhenInitialUsableEqualsReserve() {
        val output = ByteArrayOutputStream()

        expectInsufficientStorage {
            BoundedFileCopy.copyWithStorageReserve(
                input = ByteArrayInputStream(ByteArray(16)),
                output = output,
                declaredBytes = 16L,
                policy = reserveTwentyOfThousandPolicy(),
                storageProbe = { storageSpace(totalBytes = 1_000L, usableBytes = 20L) },
            )
        }

        assertEquals("usable == reserve 时不应写入任何字节", 0, output.size())
    }

    // ---------- copyWithStorageReserve：declaredBytes 超出可写额度 ----------

    @Test
    fun copyWithStorageReserveThrowsWhenDeclaredBytesExceedAllowance() {
        val output = ByteArrayOutputStream()

        // total=1000 保留 20 -> 额度 980；声明 981 应被拒绝。
        expectInsufficientStorage {
            BoundedFileCopy.copyWithStorageReserve(
                input = ByteArrayInputStream(ByteArray(981)),
                output = output,
                declaredBytes = 981L,
                policy = reserveTwentyOfThousandPolicy(),
                storageProbe = { storageSpace(totalBytes = 1_000L, usableBytes = 1_000L) },
            )
        }

        assertEquals(0, output.size())
    }

    @Test
    fun copyWithStorageReserveAcceptsDeclaredBytesExactlyAtAllowance() {
        val payload = ByteArray(200) { it.toByte() }
        val output = ByteArrayOutputStream()

        // 额度正好 980：声明 980 属于边界，不应触发异常。
        val copied = BoundedFileCopy.copyWithStorageReserve(
            input = ByteArrayInputStream(payload),
            output = output,
            declaredBytes = 980L,
            policy = reserveTwentyOfThousandPolicy(),
            storageProbe = { storageSpace(totalBytes = 1_000L, usableBytes = 1_000L) },
        )

        assertEquals(payload.size.toLong(), copied)
        assertArrayEquals(payload, output.toByteArray())
    }

    // ---------- copyWithStorageReserve：复制途中跌破水位 ----------

    @Test
    fun copyWithStorageReserveThrowsWhenUsableDropsBelowReserveDuringCopy() {
        val payload = ByteArray(16) { it.toByte() }
        val output = ByteArrayOutputStream()
        // 第 1 次（初始）充足，第 2 次（写满 4 字节后复查）跌破 20 字节保留线。
        val spaces = ArrayDeque(listOf(storageSpace(1_000L, 1_000L), storageSpace(1_000L, 19L)))
        var probeCalls = 0

        expectInsufficientStorage {
            BoundedFileCopy.copyWithStorageReserve(
                input = ByteArrayInputStream(payload),
                output = output,
                declaredBytes = -1L,
                policy = reserveTwentyOfThousandPolicy(checkIntervalBytes = 4L),
                storageProbe = {
                    probeCalls++
                    spaces.removeFirst()
                },
            )
        }

        assertEquals("初始探测 + 一次周期复检", 2, probeCalls)
        assertTrue("异常前写入的字节应保留", spaces.isEmpty())
        assertEquals("抛异常时已写入的分块应保留", payload.size, output.size())
        assertArrayEquals(payload, output.toByteArray())
    }

    @Test
    fun copyWithStorageReserveToleratesUsableEqualToReserveDuringCopy() {
        val payload = ByteArray(16) { it.toByte() }
        val output = ByteArrayOutputStream()
        // 周期复检使用 `< reserve`：恰好等于水位不中断复制。
        val spaces = ArrayDeque(listOf(storageSpace(1_000L, 1_000L), storageSpace(1_000L, 20L)))
        var probeCalls = 0

        val copied = BoundedFileCopy.copyWithStorageReserve(
            input = ByteArrayInputStream(payload),
            output = output,
            declaredBytes = -1L,
            policy = reserveTwentyOfThousandPolicy(checkIntervalBytes = 4L),
            storageProbe = {
                probeCalls++
                spaces.removeFirst()
            },
        )

        assertEquals(payload.size.toLong(), copied)
        assertEquals(2, probeCalls)
        assertArrayEquals(payload, output.toByteArray())
    }

    // ---------- copyWithStorageReserve：探测不可测量 ----------

    @Test
    fun copyWithStorageReserveSkipsGuardWhenProbeIsUnmeasurable() {
        val payload = ByteArray(32) { it.toByte() }
        val output = ByteArrayOutputStream()
        var probeCalls = 0

        val copied = BoundedFileCopy.copyWithStorageReserve(
            input = ByteArrayInputStream(payload),
            output = output,
            declaredBytes = -1L,
            policy = BoundedFileCopy.StorageReservePolicy(),
            storageProbe = {
                probeCalls++
                storageSpace(totalBytes = 0L, usableBytes = 0L)
            },
        )

        assertEquals(payload.size.toLong(), copied)
        assertArrayEquals(payload, output.toByteArray())
        assertEquals("不可测量时只做初始探测并跳过护栏", 1, probeCalls)
    }

    // ---------- copyWithStorageReserve：真实目录的公开重载 ----------

    @Test
    fun publicCopyWithStorageReserveWorksAgainstRealDirectory() = withTempDirectory { directory ->
        val payload = ByteArray(256) { (it * 3 % 127).toByte() }
        val output = ByteArrayOutputStream()

        val copied = BoundedFileCopy.copyWithStorageReserve(
            input = ByteArrayInputStream(payload),
            output = output,
            targetDirectory = directory,
            declaredBytes = payload.size.toLong(),
            policy = zeroReservePolicy(),
        )

        assertEquals(payload.size.toLong(), copied)
        assertArrayEquals(payload, output.toByteArray())
    }

    // ---------- availableWriteAllowance：目录版只能走真实文件系统 ----------

    @Test
    fun availableWriteAllowanceOnRealDirectoryReturnsNullOrNonNegative() = withTempDirectory { directory ->
        val allowance = BoundedFileCopy.availableWriteAllowance(directory)

        assertTrue(
            "目录版额度应为 null（不可测量）或非负值，实际=$allowance",
            allowance == null || allowance >= 0L,
        )
    }

    @Test
    fun availableWriteAllowanceFloorsAtZeroWhenReserveExceedsUsable() = withTempDirectory { directory ->
        val hugeReserve = BoundedFileCopy.StorageReservePolicy(
            minFreeBytes = Long.MAX_VALUE / 4,
            maxReserveBytes = Long.MAX_VALUE / 4,
        )

        val allowance = BoundedFileCopy.availableWriteAllowance(directory, hugeReserve)

        assertNotNull("临时目录应可测量", allowance)
        assertEquals("保留水位远大于可用空间时应夹到 0", 0L, allowance)
    }

    // ---------- 旧 copy：字节预算回归 ----------

    @Test
    fun legacyCopyThrowsTooLargeExceptionWhenBudgetExceeded() {
        val output = ByteArrayOutputStream()

        try {
            BoundedFileCopy.copy(ByteArrayInputStream(ByteArray(10)), output, maxBytes = 4L)
            fail("超限时应抛出 TooLargeException")
        } catch (expected: BoundedFileCopy.TooLargeException) {
            // 预期：整块 10 字节超过 4 字节预算，写入前即被拒绝。
        }

        assertEquals(0, output.size())
    }

    @Test
    fun legacyCopyReturnsCopiedByteCountWithinBudget() {
        val payload = ByteArray(10) { it.toByte() }
        val output = ByteArrayOutputStream()

        val copied = BoundedFileCopy.copy(ByteArrayInputStream(payload), output, maxBytes = 10L)

        assertEquals(10L, copied)
        assertArrayEquals(payload, output.toByteArray())
    }

    @Test
    fun legacyCopyAllowsEmptyStreamWithZeroBudget() {
        val output = ByteArrayOutputStream()

        val copied = BoundedFileCopy.copy(ByteArrayInputStream(ByteArray(0)), output, maxBytes = 0L)

        assertEquals(0L, copied)
        assertEquals(0, output.size())
    }

    @Test(expected = IllegalArgumentException::class)
    fun legacyCopyRejectsNegativeBudget() {
        BoundedFileCopy.copy(ByteArrayInputStream(ByteArray(0)), ByteArrayOutputStream(), maxBytes = -1L)
    }

    // ---------- 辅助 ----------

    private fun storageSpace(totalBytes: Long, usableBytes: Long) =
        BoundedFileCopy.StorageSpace(totalBytes = totalBytes, usableBytes = usableBytes)

    /** total=1000 时保留 (1000/100)*2 = 20 字节。 */
    private fun reserveTwentyOfThousandPolicy(
        checkIntervalBytes: Long = BoundedFileCopy.StorageReservePolicy.DEFAULT_CHECK_INTERVAL_BYTES,
    ) = BoundedFileCopy.StorageReservePolicy(
        minFreeBytes = 0L,
        maxReserveBytes = 1_000L,
        minFreeRatioNumerator = 2L,
        minFreeRatioDenominator = 100L,
        checkIntervalBytes = checkIntervalBytes,
    )

    private fun zeroReservePolicy() = BoundedFileCopy.StorageReservePolicy(
        minFreeBytes = 0L,
        maxReserveBytes = 0L,
        minFreeRatioNumerator = 0L,
    )

    private fun expectInsufficientStorage(block: () -> Unit) {
        try {
            block()
        } catch (expected: BoundedFileCopy.InsufficientStorageException) {
            return
        }
        fail("应当抛出 InsufficientStorageException")
    }

    private fun <T> withTempDirectory(block: (File) -> T): T {
        val directory = Files.createTempDirectory("eta-bounded-copy").toFile()
        try {
            return block(directory)
        } finally {
            directory.deleteRecursively()
        }
    }
}
