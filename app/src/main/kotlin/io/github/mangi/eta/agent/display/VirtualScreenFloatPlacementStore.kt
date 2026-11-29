package io.github.mangi.eta.agent.display

import io.github.mangi.eta.data.datastore.SettingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * eta14：锚点 ↔ 设置仓的映射工具（parse/format 供测试直连，无 Android 依赖）。
 *
 * 锚点格式 "SIDE:permille" 存在 Settings.virtualScreenFloatWindowAnchor；
 * 空串表示尚未迁移，Controller 以旧像素（PosX/PosY）为 legacy 位置。
 */
internal object VirtualScreenFloatPlacementStore {

    /** 解析 "SIDE:permille"；非法/空返回 null。 */
    fun parse(raw: String?): VirtualScreenFloatPlacement.Anchor? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val parts = text.split(':')
        if (parts.size != 2) return null
        val side = when (parts[0].uppercase()) {
            "LEFT" -> VirtualScreenFloatPlacement.Side.LEFT
            "RIGHT" -> VirtualScreenFloatPlacement.Side.RIGHT
            else -> return null
        }
        val permille = parts[1].toIntOrNull() ?: return null
        if (permille < 0 || permille > 1000) return null
        return VirtualScreenFloatPlacement.Anchor(
            side = side,
            fraction = permille / 1000f,
        )
    }

    /** 格式化为 "SIDE:permille"（permille 四舍五入并 clamp 0..1000）。 */
    fun format(anchor: VirtualScreenFloatPlacement.Anchor): String {
        val side = when (anchor.side) {
            VirtualScreenFloatPlacement.Side.LEFT -> "LEFT"
            VirtualScreenFloatPlacement.Side.RIGHT -> "RIGHT"
        }
        val scaled = (anchor.fraction * 1000f)
            .let { if (it.isFinite()) it else 500f }
            .roundToInt()
            .coerceIn(0, 1000)
        return "$side:$scaled"
    }
}

/**
 * [VirtualScreenFloatPlacement.Store] 的设置仓实现。
 *
 * 读路径走进程内缓存（主线程同步可达；由 FloatWindow 在设置流首次到达时 seed），
 * 写路径经 [SettingsDataStore.updateSettings] 落盘（DataStore 串行化保证并发安全）。
 * 缓存先写后发，保证同一进程内 write→read 立即一致。
 */
internal class VirtualScreenSettingsAnchorStore(
    private val scope: CoroutineScope,
) : VirtualScreenFloatPlacement.Store {

    /** null=尚未 seed（设置流还没到达）；""=已确认无锚点；其余=锚点原文。 */
    private var cacheRaw: String? = null

    val seeded: Boolean get() = cacheRaw != null

    /** 设置流首次到达时回填缓存；之后 DataStore 变化也走这里保持同步。 */
    fun seed(raw: String) {
        cacheRaw = raw
    }

    override fun read(): VirtualScreenFloatPlacement.Anchor? {
        return VirtualScreenFloatPlacementStore.parse(cacheRaw)
    }

    override fun write(anchor: VirtualScreenFloatPlacement.Anchor) {
        val raw = VirtualScreenFloatPlacementStore.format(anchor)
        cacheRaw = raw
        scope.launch {
            runCatching {
                SettingsDataStore.updateSettings { it.copy(virtualScreenFloatWindowAnchor = raw) }
            }
        }
    }

    override fun reset() {
        cacheRaw = ""
        scope.launch {
            runCatching {
                SettingsDataStore.updateSettings {
                    it.copy(
                        virtualScreenFloatWindowAnchor = "",
                        virtualScreenFloatWindowPosX = VirtualScreenFloatPlacement.RESET_X,
                        virtualScreenFloatWindowPosY = VirtualScreenFloatPlacement.RESET_Y,
                    )
                }
            }
        }
    }
}
