package io.github.mangi.eta.ui.components.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.browser.BrowserLivePhase
import io.github.mangi.eta.agent.browser.BrowserLiveSurfaceState
import io.github.mangi.eta.agent.browser.BrowserLiveTelemetry
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 聊天内「浏览器实时画面」的渲染层。
 *
 * 与上游 v4.0.2 的 `BrowserFrameBridge` / `BrowserLiveSurfaceHost` 对应：
 * 状态机与诊断文案在 `agent/browser/BrowserLiveSurfaceState.kt`（[BrowserLiveSurfaceState] /
 * [BrowserLiveTelemetry]），帧本身由 `agent/browser/AgentBrowserSession.kt` 的 `screenshot`
 * 动作产出（`BrowserImage.dataUrl`）。本文件只回答两个问题：
 *
 * 1. 一帧图在一给定画布上摆在哪、多大（[fitBrowserFrame]，纯函数，可 JVM 单测）；
 * 2. data URL 怎么变成可绘制的 [Bitmap]（[decodeBrowserFrame]，只认这三种编码格式）。
 *
 * 主题与文本统一走 miuix：本模块的依赖里没有 `androidx.compose.material3`
 * （`gradle/libs.versions.toml` 只有 miuix 与 material-icons），所以 `FAILED` 的 error 色取
 * [MiuixTheme.colorScheme.error]——与 `ui/components/StatusColors.kt` 的 `StatusError` 同源，
 * 不额外引入第二套色板，也不新增字符串资源：占位标题与状态条文案全部来自已有 state/telemetry。
 */

/**
 * 一帧画面在目标画布里的摆放结果，单位是目标画布的像素。
 *
 * @property left 帧左上角的 x 坐标；等比居中后左右留白相等。
 * @property top 帧左上角的 y 坐标；等比居中后上下留白相等。
 * @property width 帧的绘制宽度，`sourceWidth * scale`，不含取整。
 * @property height 帧的绘制高度，`sourceHeight * scale`，不含取整。
 */
internal data class BrowserLiveFrameGeometry(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

/** 源尺寸或目标尺寸不可用时统一回这一份全零几何：调用方画 0×0 等于不画。 */
private val EmptyFrameGeometry = BrowserLiveFrameGeometry(left = 0f, top = 0f, width = 0f, height = 0f)

/**
 * 把 `sourceWidth × sourceHeight` 的一帧等比缩放居中放进 `targetWidth × targetHeight` 的画布。
 *
 * 规则：
 * - 源尺寸非正（0 或负数）→ 全零几何：没有帧就没有可画的矩形，调用方按「无帧」处理；
 * - 目标尺寸非正或非有限值（NaN / 无穷）→ 全零几何：布局约束还没算出来时也不抛异常；
 * - 其余情况取 `min(targetWidth / sourceWidth, targetHeight / sourceHeight)` 作缩放比，
 *   长边贴住画布、短边两侧留白相等。返回值不做取整，画像素时由调用方 `roundToInt()`，
 *   避免「先取整再算留白」让左右留白差 1px。
 *
 * 纯函数：不读 density、不读状态、不抛异常，测试可以完全确定性断言。
 */
internal fun fitBrowserFrame(
    sourceWidth: Int,
    sourceHeight: Int,
    targetWidth: Float,
    targetHeight: Float,
): BrowserLiveFrameGeometry {
    if (sourceWidth <= 0 || sourceHeight <= 0) return EmptyFrameGeometry
    if (!(targetWidth > 0f) || !(targetHeight > 0f)) return EmptyFrameGeometry
    if (!targetWidth.isFinite() || !targetHeight.isFinite()) return EmptyFrameGeometry

    val scale = minOf(targetWidth / sourceWidth, targetHeight / sourceHeight)
    val width = sourceWidth * scale
    val height = sourceHeight * scale
    return BrowserLiveFrameGeometry(
        left = (targetWidth - width) / 2f,
        top = (targetHeight - height) / 2f,
        width = width,
        height = height,
    )
}

/** 只接受这三条 data URL 前缀；其余（`text/plain`、`image/gif`、带参数头的 `image/png;charset=…`）一律不认。 */
private val FrameDataUrlPrefixes = listOf(
    "data:image/png;base64,",
    "data:image/jpeg;base64,",
    "data:image/webp;base64,",
)

/**
 * 一帧解码后的原始字节上限：4MB。
 *
 * 超过它的 data URL 直接当坏帧丢弃——实时画面是低分辨率连续帧，超大图只可能是误传的整页
 * 截图或伪装成图片的其它载荷，解进内存没有收益。
 */
private const val MAX_FRAME_BYTES: Int = 4 * 1024 * 1024

/**
 * 把 `screenshot` 动作给出的 data URL 解码成可绘制的 [Bitmap]。
 *
 * 只认 [FrameDataUrlPrefixes] 里的三种前缀（大小写不敏感，与 `AgentBrowserSession` 侧
 * `data:image/jpeg;base64,` 的写法一致），其它前缀、空载荷、坏 base64、超大帧统一返回 null：
 * 画面层永远有一帧可画或无帧可画，不需要异常通道。
 *
 * 超大的判断分两步，先便宜后准确：
 * 1. 编码串长度 > [MAX_FRAME_BYTES] × 2 时直接返回 null，连解码都不做
 *    （base64 理论膨胀约 4/3，翻倍阈值只放过换行/空白，是廉价上界）；
 * 2. 真正解码出来的原始字节 > [MAX_FRAME_BYTES] 时返回 null，这是需求里的硬线。
 *
 * 解码与 `BitmapFactory` 都用 `runCatching` 兜住：坏 padding、未知格式、内存不足都只是 null。
 */
internal fun decodeBrowserFrame(dataUrl: String?): Bitmap? {
    val trimmed = dataUrl?.trim().orEmpty()
    if (trimmed.isEmpty()) return null

    val prefix = FrameDataUrlPrefixes.firstOrNull { trimmed.startsWith(it, ignoreCase = true) } ?: return null
    val encoded = trimmed.substring(prefix.length)
    if (encoded.isBlank()) return null
    if (encoded.length > MAX_FRAME_BYTES * 2) return null

    val raw = runCatching { Base64.decode(encoded, Base64.DEFAULT) }.getOrNull() ?: return null
    if (raw.isEmpty() || raw.size > MAX_FRAME_BYTES) return null

    return runCatching { BitmapFactory.decodeByteArray(raw, 0, raw.size) }.getOrNull()
}

/** 状态条左右内边距：与聊天内其它浮层行保持一致。 */
private val StatusBarHorizontalPadding = 10.dp

/** 状态条上下内边距：只放一行小字，压到最小可用高度。 */
private val StatusBarVerticalPadding = 4.dp

/** 状态条底色透明度：盖在画面底部仍能看出下面还在动。 */
private val StatusBarScrimAlpha = 0.86f

/** 低于这个高度就不叠状态条：一行小字会盖住整块画面，此时只留画面更诚实。 */
private val MinHeightForStatusBar = 24.dp

/**
 * 一帧浏览器画面的展示组件：画布等比居中画帧，底部压一行状态条。
 *
 * - [state] 决定占位标题（[BrowserLiveSurfaceState.displayTitle]）与状态条文案
 *   （[BrowserLiveTelemetry.summarize]），以及 `FAILED` 时状态条用 error 色；
 * - [frame] 是解码好的位图，null 表示这一帧还没有画面/解码失败，此时画居中占位标题；
 * - 几何由 [fitBrowserFrame] 按画布实测尺寸算出，长边贴边、短边两侧留白相等；
 * - 面板高度不足 [MinHeightForStatusBar] 时不叠状态条：一行小字会把画面盖没，此时只留画面。
 *
 * 组件不抓帧、不解码、不读会话状态：帧从哪来由调用方（宿主）决定，这里只负责摆和画。
 */
@Composable
internal fun BrowserLiveFrameSurface(
    state: BrowserLiveSurfaceState,
    frame: Bitmap?,
    modifier: Modifier = Modifier,
) {
    val image = remember(frame) { frame?.asImageBitmap() }
    val statusText = remember(state) { BrowserLiveTelemetry.summarize(state) }
    val statusColor = if (state.phase == BrowserLivePhase.FAILED) {
        MiuixTheme.colorScheme.error
    } else {
        MiuixTheme.colorScheme.onSurfaceVariantSummary
    }

    BoxWithConstraints(modifier = modifier) {
        // 面板太矮时状态条会把画面吃掉，这时只画画面；高度来自 BoxWithConstraints 的约束。
        val showStatusBar = maxHeight >= MinHeightForStatusBar
        Canvas(modifier = Modifier.fillMaxSize()) {
            // size 是这块画布的实测像素，fitBrowserFrame 拿它当目标尺寸；无帧时什么都不画。
            val current = image ?: return@Canvas
            val geometry = fitBrowserFrame(
                sourceWidth = current.width,
                sourceHeight = current.height,
                targetWidth = size.width,
                targetHeight = size.height,
            )
            if (geometry.width <= 0f || geometry.height <= 0f) return@Canvas
            drawImage(
                image = current,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(current.width, current.height),
                dstOffset = IntOffset(geometry.left.roundToInt(), geometry.top.roundToInt()),
                dstSize = IntSize(geometry.width.roundToInt(), geometry.height.roundToInt()),
            )
        }
        if (image == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = state.displayTitle,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showStatusBar) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(MiuixTheme.colorScheme.surfaceContainer.copy(alpha = StatusBarScrimAlpha))
                    .padding(
                        horizontal = StatusBarHorizontalPadding,
                        vertical = StatusBarVerticalPadding,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = statusText,
                    style = MiuixTheme.textStyles.footnote2,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
