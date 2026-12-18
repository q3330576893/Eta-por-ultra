package io.github.mangi.eta.agent.browser

import android.graphics.Bitmap
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/**
 * 聊天内浏览器实时画面的 JPEG 帧编码器：把 `WebView` 软绘出来的 [Bitmap] 变
 * [io.github.mangi.eta.ui.components.browser.decodeBrowserFrame] 直接认得的 data URL。
 *
 * 与既有契约的关系（不要在这里重复实现下游逻辑）：
 * - 只产出 `data:image/jpeg;base64,` 前缀，与 `AgentBrowserSession` 的 `screenshot` 预览帧同源；
 * - 下游解码上限是 4MB 原始字节（`BrowserLiveFrameSurface` 的 `MAX_FRAME_BYTES`），
 *   本层默认预算 [DEFAULT_MAX_BYTES] = 320KB，给聊天流和 base64 膨胀留足余量；
 * - 失败一律返回 null，画面层按「这一帧没抓到」处理，不需要异常通道。
 *
 * 体积策略（顺序固定，测试可预测）：
 * 1. 以请求的 quality 压一次 JPEG；
 * 2. 超预算就按 10 一级往下降，最低降到 [MIN_QUALITY]；
 * 3. 仍超预算就按 0.75 等比缩小，最多缩 [MAX_DOWNSCALE_STEPS] 次；
 * 4. 仍超预算返回 null，绝不返回「超预算但先凑合」的帧。
 *
 * [maxBytes] 计的是 JPEG 原始字节，不是 base64 之后的字符串长度：base64 固定膨胀约 4/3，
 * 320KB 的载荷编码后约 427KB，离下游 4MB 的硬上限还很远。
 *
 * 线程约定：`Bitmap.compress` 与 `Bitmap.createScaledBitmap` 都是 CPU/native 工作，
 * 调用方必须放在主线程之外（例如 `Dispatchers.Default`）。本对象不持有状态，也不加锁。
 */
internal object BrowserFrameEncoder {
    /** 单帧 JPEG 的默认字节预算：320KB。 */
    const val DEFAULT_MAX_BYTES: Int = 320 * 1024

    /** 默认起始质量，与 `AgentBrowserSession` 预览帧的 `PREVIEW_QUALITY` 保持一致。 */
    const val DEFAULT_QUALITY: Int = 60

    /** 降质量的下限：再低只会让画面糊成色块，省下的字节不如直接缩小。 */
    const val MIN_QUALITY: Int = 25

    /** 降质量到底之后，最多再等比缩小两次（0.75² ≈ 0.56 面积）。 */
    const val MAX_DOWNSCALE_STEPS: Int = 2

    /** 合法的最高质量；`Bitmap.compress` 对超过 100 的取值行为未定义。 */
    private const val MAX_QUALITY: Int = 100

    /** 每级降多少质量。60 → 50 → 40 → 30 → 25，共 5 次压缩。 */
    private const val QUALITY_STEP: Int = 10

    /** 每次缩小的比例。 */
    private const val DOWNSCALE_FACTOR: Float = 0.75f

    /** 输出缓冲的初始容量，避免小帧反复扩容。 */
    private const val INITIAL_BUFFER_BYTES: Int = 32 * 1024

    /** 与 `decodeBrowserFrame` 的白名单前缀逐字一致。 */
    private const val DATA_URL_PREFIX: String = "data:image/jpeg;base64,"

    /**
     * 把一帧 [bitmap] 编码成 `data:image/jpeg;base64,...`。
     *
     * @param bitmap 待编码的帧；null、已回收、宽或高非正一律返回 null。
     * @param quality 起始 JPEG 质量，会被夹到 [MIN_QUALITY]..100；预算不够时逐级下调。
     * @param maxBytes JPEG 原始字节预算；非正数直接返回 null（无法满足的预算不尝试）。
     * @return 成功时是可解码的 data URL；失败（坏 bitmap、压缩失败、预算压不下来）返回 null。
     *
     * 不会回收调用方的 [bitmap]；内部为缩放新建的中间帧在返回前回收。
     */
    fun encode(
        bitmap: Bitmap?,
        quality: Int = DEFAULT_QUALITY,
        maxBytes: Int = DEFAULT_MAX_BYTES,
    ): String? {
        if (maxBytes <= 0) return null
        if (bitmap == null || bitmap.isRecycled) return null
        if (bitmap.width <= 0 || bitmap.height <= 0) return null

        var frame: Bitmap = bitmap
        var frameOwned = false
        var downscaleSteps = 0
        try {
            while (true) {
                val jpeg = compressWithinBudget(frame, quality, maxBytes)
                if (jpeg != null) {
                    return DATA_URL_PREFIX + Base64.encodeToString(jpeg, Base64.NO_WRAP)
                }
                if (downscaleSteps >= MAX_DOWNSCALE_STEPS) return null
                val scaled = scaleDown(frame) ?: return null
                if (scaled !== frame && frameOwned) frame.recycle()
                frame = scaled
                frameOwned = scaled !== bitmap
                downscaleSteps++
            }
        } finally {
            // 只回收自己创建的中间帧；调用方的 bitmap 生命周期由调用方管理。
            if (frameOwned) frame.recycle()
        }
    }

    /**
     * 在当前尺寸上按 quality 阶梯压缩，返回第一份落入预算的 JPEG；都不行返回 null。
     *
     * 质量先夹到 [MIN_QUALITY]..100：低于 25 的入参按 25 处理，避免调用方用一个明显不够的
     * 质量把画面压成噪点却仍然超预算。
     */
    private fun compressWithinBudget(bitmap: Bitmap, requestedQuality: Int, maxBytes: Int): ByteArray? {
        var quality = requestedQuality.coerceIn(MIN_QUALITY, MAX_QUALITY)
        while (true) {
            val jpeg = compressJpeg(bitmap, quality) ?: return null
            if (jpeg.size <= maxBytes) return jpeg
            if (quality <= MIN_QUALITY) return null
            quality = (quality - QUALITY_STEP).coerceAtLeast(MIN_QUALITY)
        }
    }

    /** 单次 JPEG 压缩；坏帧/内存不足都折算成 null，不向调用方抛。 */
    private fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray? = try {
        if (bitmap.isRecycled) {
            null
        } else {
            val stream = ByteArrayOutputStream(INITIAL_BUFFER_BYTES)
            if (bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)) {
                stream.toByteArray()
            } else {
                null
            }
        }
    } catch (_: IllegalStateException) {
        // 与 recycle 竞争时 compress 会抛；实时帧路径按丢帧处理即可。
        null
    } catch (_: OutOfMemoryError) {
        // 大 Bitmap 在低内存设备上压缩可能直接 OOM；宁可丢一帧，也不打断整个会话。
        null
    }

    /** 等比缩到 0.75；已经缩不动（1×1）或平台拒绝时返回 null。 */
    private fun scaleDown(source: Bitmap): Bitmap? {
        val targetWidth = (source.width * DOWNSCALE_FACTOR).roundToInt().coerceAtLeast(1)
        val targetHeight = (source.height * DOWNSCALE_FACTOR).roundToInt().coerceAtLeast(1)
        if (targetWidth == source.width && targetHeight == source.height) return null
        return try {
            Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }
}

/**
 * 画面变化的轻量签名工具：把两帧缩到同一组抽样点上比较，回答「值不值得压一帧」。
 *
 * 用法固定为两段：`downsample` 取当前帧的样本，和上一帧的样本一起交给 `changed`。
 * 采样步长（默认 16）由 [downsample] 负责，[changed] 不再二次抽样——否则小画面会被抽成
 * 个位数像素，阈值判断变成掷骰子。
 *
 * 保守原则：任一输入为 null、长度不一致、样本为空，都当作「可能变了」返回 true。
 * 多压一帧最多浪费一次编码，漏掉一帧则会让用户看到卡住的画面。
 */
internal object BrowserFrameSignatures {
    /** 默认按 16×16 的网格取样：720×1280 的帧约 3600 个样本。 */
    const val DEFAULT_SAMPLE_STEP: Int = 16

    /** 默认变化阈值：抽样点里差异占比 ≥ 2% 才算变了。 */
    const val DEFAULT_THRESHOLD_PERCENT: Int = 2

    /**
     * 单次 `getPixels` 最多读多少像素。
     *
     * 4K 帧整张读进来是 8M 个 int（32MB），实时画面每秒都要采样，不能这么干。4096 个像素
     * 对应 16KB 的临时缓冲，既不会 OOM，也不会因为一次只读一行导致 JNI 调用过多。
     */
    private const val MAX_PIXELS_PER_READ: Int = 4096

    /**
     * 比较两份抽样数组是否发生了足够明显的变化。
     *
     * @param previous 上一帧的样本；null 表示没有基准。
     * @param current 当前帧的样本；null 表示这一帧没采到。
     * @param thresholdPercent 差异占比阈值（百分比）；≤ 0 表示任何差异都算变化。
     * @return 任一为 null、长度不等、样本为空，或差异占比 ≥ 阈值时返回 true。
     */
    fun changed(
        previous: IntArray?,
        current: IntArray?,
        thresholdPercent: Int = DEFAULT_THRESHOLD_PERCENT,
    ): Boolean {
        if (previous == null || current == null) return true
        if (previous.size != current.size) return true
        if (previous.isEmpty()) return true

        var differentPixels = 0
        for (index in previous.indices) {
            if (previous[index] != current[index]) differentPixels++
        }
        if (differentPixels == 0) return false
        if (thresholdPercent <= 0) return true
        // 用整数乘法比较，避免浮点误差在边界（恰好 2%）上抖成两个结果。
        return differentPixels.toLong() * 100L >= thresholdPercent.toLong() * previous.size.toLong()
    }

    /**
     * 按 [step] 在横纵两个方向等距取样，返回 ARGB 数组。
     *
     * 取样点固定在绝对坐标 `(0, step, 2*step, ...)` 上，所以同一张画面、同一个 step 永远得到
     * 同一组样本；尺寸不变的两帧可以直接逐元素比较。
     *
     * 读取按「横向分块 + 纵向成带」进行，每次 `getPixels` 最多 [MAX_PIXELS_PER_READ] 个像素，
     * 宽于 4096 的位图会再按列切块，不会整张解到内存里。
     *
     * @return 长度为 `ceil(width/step) * ceil(height/step)` 的 ARGB 样本；bitmap 已回收、
     * 尺寸非正、或硬件位图（`getPixels` 不可用）时返回空数组。
     */
    fun downsample(bitmap: Bitmap, step: Int = DEFAULT_SAMPLE_STEP): IntArray {
        if (bitmap.isRecycled) return IntArray(0)
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return IntArray(0)
        if (bitmap.config == Bitmap.Config.HARDWARE) return IntArray(0)

        val sampleStep = step.coerceAtLeast(1)
        val sampleWidth = (width + sampleStep - 1) / sampleStep
        val sampleHeight = (height + sampleStep - 1) / sampleStep
        val samples = IntArray(sampleWidth * sampleHeight)

        // 每次读取的带宽：整行放得下就多读几行，放不下（超宽图）就一行分几块读。
        val columnsPerRead = minOf(width, MAX_PIXELS_PER_READ)
        val rowsPerRead = (MAX_PIXELS_PER_READ / width).coerceAtLeast(1)
        val buffer = IntArray(columnsPerRead * rowsPerRead)

        var y = 0
        while (y < height) {
            val rows = minOf(rowsPerRead, height - y)
            var x = 0
            while (x < width) {
                val columns = minOf(columnsPerRead, width - x)
                bitmap.getPixels(buffer, 0, columns, x, y, columns, rows)

                var row = 0
                while (row < rows) {
                    val absoluteY = y + row
                    if (absoluteY % sampleStep == 0) {
                        val sampleRow = absoluteY / sampleStep
                        // 本块里第一个落在全局抽样网格上的列。
                        var absoluteX = (x + sampleStep - 1) / sampleStep * sampleStep
                        while (absoluteX < x + columns) {
                            samples[sampleRow * sampleWidth + absoluteX / sampleStep] =
                                buffer[row * columns + (absoluteX - x)]
                            absoluteX += sampleStep
                        }
                    }
                    row++
                }
                x += columns
            }
            y += rows
        }
        return samples
    }
}
