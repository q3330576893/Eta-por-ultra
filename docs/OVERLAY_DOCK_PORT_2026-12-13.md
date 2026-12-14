# 悬浮胶囊「自由拖拽 + 贴边半隐停靠」策略层移植报告

日期 2026-12-13 · 上游 `io.github.mangi/eta` v4.4.0 提交 `00bf7c6` · 本地品牌 **Eta Ultra**（同包名 `io.github.mangi.eta`，本地 fork）

范围：上游 commit `00bf7c6`（"feat: release Eta Flat v4.4.0 ... overlay drag/dock polish ..."）里的「悬浮胶囊自由拖拽 + 贴边半隐停靠」策略层完整移植到本地。

## 0. 本地仓库实况（关键前提）

按任务指令 `Get-ChildItem -Recurse -Filter AgentOverlayCapsule.kt app\src\main\kotlin` 及全仓库检索核实：

- **本地不存在** `agent/overlay/ui/AgentOverlayCapsule.kt`（`agent/overlay/ui/` 目录整个缺失，`Test-Path` = False）。
- **本地不存在** `agent/runtime/AgentRuntimeOverlayHost.kt`（`agent/runtime/` 下无任何 Overlay 宿主文件）。
- 本地 overlay 宿主是 `app/src/main/kotlin/io/github/mangi/eta/agent/voice/EtaAssistantOverlayService.kt`（1631 行）+ `EtaVoicePanel.kt`（559 行）+ `EtaCapsuleVisual.kt`。
- 本地已存在 `agent/overlay/AgentOverlayText.kt`（124 行）。

因此本报告的 `AgentOverlayCapsule.kt` / `AgentRuntimeOverlayHost.kt` 两份 patch 均以「上游精确 patch + 本地落点映射」形式给出：
1. **上游精确 patch**（原片段 → 新片段，带 `agent/overlay/ui/AgentOverlayCapsule.kt`、`agent/runtime/AgentRuntimeOverlayHost.kt` 的行号锚点）——主控拿到上游文件后逐块 apply。
2. **本地落点映射**——把同一语义落到本地实际文件 `EtaVoicePanel.kt` / `EtaAssistantOverlayService.kt` 的对应锚点。

策略层本体 `OverlayCapsuleLayoutPolicy.kt`（纯函数，无 Android 依赖）已按上游 236 行字节级复刻落地本地并配 9 例测试。

## 1. 新建 / 修改文件清单

**新建（已落盘，任务允许清单内）**
| 文件 | 说明 |
|---|---|
| `app/src/main/kotlin/io/github/mangi/eta/agent/overlay/OverlayCapsuleLayoutPolicy.kt` | 上游策略层字节级复刻（236 行，9391B）。`internal enum OverlayDockEdge {NONE,LEFT,RIGHT}` + `data class OverlayCapsulePosition(xPx,yPx,dockEdge)` + `data class OverlayNormalizedPosition(xFraction,yFraction,dockEdge)` + `object OverlayCapsuleLayoutPolicy`（8 个纯函数）。仅依赖 `kotlin.math.roundToInt`，无任何 androidx/上游独有类。 |
| `app/src/test/kotlin/io/github/mangi/eta/agent/overlay/OverlayCapsuleLayoutPolicyTest.kt` | 278 行，9 例（JUnit4）。逐字保留上游 5 例 + 本地补 4 例边界测试。 |
| `app/src/main/res/values/strings_overlay_dock.xml` | 9 键 `overlay_dock_*`（简中）。 |
| `app/src/main/res/values-en/strings_overlay_dock.xml` | 同 9 键（英）。 |
| `app/src/main/res/values-zh-rTW/strings_overlay_dock.xml` | 同 9 键（繁中）。 |

三语键集经 `Compare-Object` 校验完全一致（各 9 键，键名 `overlay_dock_capsule_toggle / overlay_dock_tab_toggle / overlay_dock_edge_left / overlay_dock_edge_right / overlay_dock_docked_state / overlay_dock_action_undock / overlay_dock_action_reset / overlay_dock_action_supplement / overlay_dock_reset_done`），且 `res` 目录下无任何其它文件重复定义 `overlay_dock_*`，无资源键冲突。

**已修改（任务允许，`AgentOverlayText.kt` 不在禁改清单内）**
| 文件 | 改动 |
|---|---|
| `app/src/main/kotlin/io/github/mangi/eta/agent/overlay/AgentOverlayText.kt` | `toolDisplayNameResource` 尾部 `else -> null` 之前补 1 行 `"ask_user_question" -> R.string.tool_ask_user_question`（对齐上游 text.diff 的 +1 行；`tool_ask_user_question` 三语已存在于 values/values-en/values-zh-rTW）。 |

**未修改（禁改清单遵守）**：`ui/app/AgentAppRoot.kt`、`ui/app/AgentAppState.kt`、`ui/app/AgentAppShell.kt`、`ui/navigation/AppRoute.kt`、`ui/SettingsScreen.kt`、`data/db/EtaDatabase.kt`、`data/datastore/SettingsDataStore.kt`、任何 `res/values*/strings.xml`、`agent/runtime/AgentRuntimeOverlayHost.kt`、`agent/overlay/ui/AgentOverlayCapsule.kt`（本地本就不存在，未创建）。

**临时采集目录（非仓库正式文件，可删）**：`Eta-por-main/_port/`（含 `capsule.diff`、`host.diff`、`text.diff`、`diff/capsule_before.kt`、`diff/capsule_after.kt`、`diff/host_before.kt`、`diff/host_after.kt`）。

## 2. 拖拽语义 ↔ 策略函数映射（与上游一致）

| 语义 | 策略函数 | 说明 |
|---|---|---|
| 顶栏自由拖动 | `clampDragPosition(...)` | 拖动过程坐标钳位在 `[topInset .. screenHeight-bottomInset-windowH]` × `[0 .. screenWidth-windowW]`（收起态允许 `allowEdgeOvershootPx = CAPSULE_DOCK_TRIGGER_DP+24` 的越边余量以够到停靠阈值）。 |
| 越阈停靠半隐小耳 | `settlePosition(canDock=true)` | `rawX <= -dockTrigger` → `LEFT`；`rawX+windowW - screenW >= dockTrigger` → `RIGHT`；否则 `NONE`。`dockTrigger = CAPSULE_DOCK_TRIGGER_DP=48dp`。停靠态窗口 `CAPSULE_DOCKED_WIDTH_DP=36 × CAPSULE_DOCKED_HEIGHT_DP=76`。 |
| 轻点小耳还原 | `undockPosition(edgeMarginPx=dpToPx(12))` | 轻点 `onUndock` → 从 `LEFT`→x=margin、`RIGHT`→x=screenW-fullW-margin，`OvershootInterpolator` 滑回全宽。 |
| 长按胶囊/小耳复位 | `defaultPosition` | `onResetPosition` → 清 SharedPreferences、展开态收起、窗口回全宽、滑到顶部居中。 |
| 拖动不出安全区 | `clampDragPosition` 的 `minX/maxX/minY/maxY` | 越界坐标被 clamp；`settlePosition` 兜底再 clamp。 |
| 停靠不遮底层按钮 | `undockPosition.edgeMarginPx=12dp` + 停靠窗口仅 36×76 | 停靠态 `updateCapsuleWindowBounds` 直接把窗口收成 36×76 小耳，透明区不占触摸；轻点还原再留 12dp 边距避开底层控件。 |

## 3. `AgentOverlayCapsule.kt` 精确 patch（上游 `agent/overlay/ui/AgentOverlayCapsule.kt`）

锚点行号：`before`（450 行）为移植前，`after`（671 行）为目标。

### 3.1 imports（before 3–84 / after 3–101）
before 无以下 import，after 需新增（并入既有 import 块，保持字母序）：
```
+ import android.os.Handler
+ import android.os.Looper
+ import android.view.MotionEvent
+ import android.view.ViewConfiguration
+ import androidx.compose.foundation.ExperimentalFoundationApi
+ import androidx.compose.foundation.layout.fillMaxSize
+ import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
+ import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
+ import androidx.compose.runtime.DisposableEffect
+ import androidx.compose.runtime.rememberUpdatedState
+ import androidx.compose.ui.ExperimentalComposeUiApi
+ import androidx.compose.ui.composed
+ import androidx.compose.ui.hapticfeedback.HapticFeedbackType
+ import androidx.compose.ui.input.pointer.pointerInteropFilter
+ import androidx.compose.ui.platform.LocalContext
+ import androidx.compose.ui.platform.LocalHapticFeedback
+ import io.github.mangi.eta.agent.overlay.OverlayDockEdge
+ import kotlin.math.hypot
```
同时删除（因 `clickable(interactionSource=...)` 被 `capsuleRawTouchHandler` 取代）：
```
- import androidx.compose.foundation.interaction.MutableInteractionSource
```
> 本地映射：`Icons.AutoMirrored.Rounded.KeyboardArrowLeft/Right` 依赖 `material-icons-extended`（`gradle/libs.versions.toml:50` 已声明）；`pointerInteropFilter` 本地 `agent/display/TakeoverActivity.kt:55,243` 已使用；`OvershootInterpolator` 本地 `agent/overlay/GestureIndicator.kt:19` 已使用。均无缺失。

### 3.2 函数签名（before 92–110 / after 109–135）
before（`agent/overlay/ui/AgentOverlayCapsule.kt:92`）：
```
@Composable
internal fun AgentOverlayCapsule(
    ...
    onSwipeVirtualCanvas: (Float, Float, Float, Float, Int) -> Unit = { _, _, _, _, _ -> },
) {
```
after（`agent/overlay/ui/AgentOverlayCapsule.kt:109`）：
```
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AgentOverlayCapsule(
    ...
    onSwipeVirtualCanvas: (Float, Float, Float, Float, Int) -> Unit = { _, _, _, _, _ -> },
+   dockEdge: OverlayDockEdge = OverlayDockEdge.NONE,
+   expandUpward: Boolean = false,
+   onDragStart: () -> Unit = {},
+   onDragTotal: (Float, Float) -> Unit = { _, _ -> },
+   onDragEnd: () -> Unit = {},
+   onUndock: () -> Unit = {},
+   onResetPosition: () -> Unit = {},
) {
```

### 3.3 停靠半隐小耳分支（before 183 / after 208–262）
before（`AgentOverlayCapsule.kt:183`）：
```
        val surfaceStyle = rememberAgentOverlaySurfaceStyle()
        val capsuleShape = RoundedCornerShape(targetCapsuleCorner)
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
```
after（`AgentOverlayCapsule.kt:208–265`）：
```
        val surfaceStyle = rememberAgentOverlaySurfaceStyle()
+       if (dockEdge != OverlayDockEdge.NONE && !expanded) {
+           val dockShape = if (dockEdge == OverlayDockEdge.LEFT) {
+               RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp)
+           } else {
+               RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp)
+           }
+           val align = if (dockEdge == OverlayDockEdge.LEFT) Alignment.CenterStart else Alignment.CenterEnd
+           Box(modifier = Modifier.fillMaxSize(), contentAlignment = align) {
+               Column(
+                   modifier = Modifier
+                       .size(width = 28.dp, height = 66.dp)
+                       .graphicsLayer {
+                           val shrink = 1f - 0.08f * clearance
+                           scaleX = shrink; scaleY = shrink
+                           alpha = 1f - clearance
+                       }
+                       .shadow(elevation = surfaceStyle.capsuleShadowElevation, shape = dockShape,
+                               ambientColor = surfaceStyle.capsuleShadowColor, spotColor = surfaceStyle.capsuleShadowColor)
+                       .clip(dockShape)
+                       .background(surfaceStyle.capsuleFill, dockShape)
+                       .border(surfaceStyle.capsuleBorderWidth, surfaceStyle.capsuleBorderBrush, dockShape)
+                       .capsuleRawTouchHandler(
+                           enabled = true,
+                           onTap = onUndock,
+                           onLongPress = onResetPosition,
+                           onDragStart = onDragStart,
+                           onDragTotal = onDragTotal,
+                           onDragEnd = onDragEnd,
+                       )
+                       .semantics { contentDescription = expandDescription },
+                   horizontalAlignment = Alignment.CenterHorizontally,
+                   verticalArrangement = Arrangement.Center,
+               ) {
+                   PhaseIndicator(phase = state.phase, accent = accent)
+                   Spacer(Modifier.height(6.dp))
+                   Icon(
+                       imageVector = if (dockEdge == OverlayDockEdge.LEFT) {
+                           Icons.AutoMirrored.Rounded.KeyboardArrowRight
+                       } else {
+                           Icons.AutoMirrored.Rounded.KeyboardArrowLeft
+                       },
+                       contentDescription = null,
+                       modifier = Modifier.size(14.dp),
+                       tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
+                   )
+               }
+           }
+           return@AnimatedVisibility
+       }
+
        val capsuleShape = RoundedCornerShape(targetCapsuleCorner)
+       val anchorBottom = expandUpward && expanded
        Box(
            modifier = Modifier.fillMaxWidth(),
-           contentAlignment = Alignment.TopCenter,
+           contentAlignment = if (anchorBottom) Alignment.BottomCenter else Alignment.TopCenter,
        ) {
```

### 3.4 主胶囊 graphicsLayer 双向位移（before 190–197 / after 274–281）
```
-                     .graphicsLayer {
-                         val shrink = 1f - 0.08f * clearance
-                         scaleX = shrink; scaleY = shrink
-                         translationY = -12.dp.toPx() * clearance
-                         alpha = 1f - clearance
-                         transformOrigin = TransformOrigin(0.5f, 0f)
-                     }
+                     .graphicsLayer {
+                         val shrink = 1f - 0.08f * clearance
+                         scaleX = shrink; scaleY = shrink
+                         translationY = (if (anchorBottom) 12.dp.toPx() else -12.dp.toPx()) * clearance
+                         alpha = 1f - clearance
+                         transformOrigin = TransformOrigin(0.5f, if (anchorBottom) 1f else 0f)
+                     }
```

### 3.5 顶栏 Row 抽为 `headerRow`（before 213–229 / after 297–310）
```
-                 Row(
-                     modifier = Modifier
-                         .fillMaxWidth()
-                         .clickable(
-                             interactionSource = remember { MutableInteractionSource() },
-                             indication = null,
-                             onClick = onToggleExpanded,
-                         )
-                         .semantics { contentDescription = expandDescription }
-                         .padding(start = 13.dp, end = ..., top = 9.5.dp, bottom = 9.5.dp),
-                     verticalAlignment = Alignment.CenterVertically,
-                 ) {
+                 val headerRow: @Composable () -> Unit = {
+                     Row(
+                         modifier = Modifier
+                             .fillMaxWidth()
+                             .capsuleRawTouchHandler(
+                                 enabled = !supplementMode,
+                                 onTap = onToggleExpanded,
+                                 onLongPress = onResetPosition,
+                                 onDragStart = onDragStart,
+                                 onDragTotal = onDragTotal,
+                                 onDragEnd = onDragEnd,
+                             )
+                             .semantics { contentDescription = expandDescription }
+                             .padding(start = 13.dp, end = if (virtualDisplay.active && !expanded) 10.dp else 16.dp, top = 9.5.dp, bottom = 9.5.dp),
+                         verticalAlignment = Alignment.CenterVertically,
+                     ) {
...  (原 Row 内容不变，闭包结尾多一个 `}`)
```

### 3.6 展开段抽为 `expandedSection`（before 268–341 / after 357–445）
```
-                 AnimatedVisibility(
-                     visible = expanded,
-                     enter = expandVertically(tween(durationMillis = 260, easing = SmoothOutEasing), clip = true) +
-                         fadeIn(tween(180, delayMillis = 40)),
-                     exit = shrinkVertically(tween(durationMillis = 220, easing = SmoothOutEasing), clip = true) +
-                         fadeOut(tween(110)),
-                 ) {
-                     Column(
-                         modifier = Modifier
-                             .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
-                             .graphicsLayer { translationY = (1f - expansion) * -6.dp.toPx() },
-                     ) {
+                 val expandedSection: @Composable () -> Unit = {
+                     AnimatedVisibility(
+                         visible = expanded,
+                         enter = expandVertically(tween(durationMillis = 260, easing = SmoothOutEasing),
+                             expandFrom = if (anchorBottom) Alignment.Bottom else Alignment.Top, clip = true) +
+                             fadeIn(tween(180, delayMillis = 40)),
+                         exit = shrinkVertically(tween(durationMillis = 220, easing = SmoothOutEasing),
+                             shrinkTowards = if (anchorBottom) Alignment.Bottom else Alignment.Top, clip = true) +
+                             fadeOut(tween(110)),
+                     ) {
+                         Column(
+                             modifier = Modifier
+                                 .padding(start = 12.dp, end = 12.dp,
+                                         top = if (anchorBottom) 12.dp else 0.dp,
+                                         bottom = if (anchorBottom) 4.dp else 12.dp)
+                                 .graphicsLayer {
+                                     translationY = (1f - expansion) * (if (anchorBottom) 6.dp.toPx() else -6.dp.toPx())
+                                 },
+                         ) {
... (原内层内容不变，闭包结尾多一个 `}`)
```

### 3.7 顺序：上/下锚定决定 headerRow 与 expandedSection 的先后（before 343 / after 447–453）
before（原 `AnimatedVisibility` 直接内联，顺序固定 headerRow 先、expanded 后）；after 改为：
```
+                if (anchorBottom) {
+                    expandedSection()
+                    headerRow()
+                } else {
+                    headerRow()
+                    expandedSection()
+                }
```
> 本地映射：`rememberAgentOverlaySurfaceStyle()` / `surfaceStyle.capsuleShadowElevation` 等上游独有类型本地无对应——本地落点 `EtaVoicePanel.kt` 使用 `rememberEtaVoicePanelColors()`（`EtaVoicePanel.kt:194`），故 3.3–3.7 的 surface 样式引用需替换为本地 `colors`（`EtaDesign` / `EtaVoicePanel` 调色）。

### 3.8 新增原始触摸处理器（after 459–566，before 无）
```
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.capsuleRawTouchHandler(
    enabled: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onDragStart: () -> Unit,
    onDragTotal: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
): Modifier = composed {
    if (!enabled) return@composed this
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val touchSlop = remember(context) { ViewConfiguration.get(context).scaledTouchSlop.toFloat() }
    val longPressTimeoutMs = remember { ViewConfiguration.getLongPressTimeout().toLong() }
    val handler = remember { Handler(Looper.getMainLooper()) }

    val latestTap by rememberUpdatedState(onTap)
    val latestLongPress by rememberUpdatedState(onLongPress)
    val latestDragStart by rememberUpdatedState(onDragStart)
    val latestDragTotal by rememberUpdatedState(onDragTotal)
    val latestDragEnd by rememberUpdatedState(onDragEnd)

    val touchState = remember { CapsuleRawTouchState() }
    val longPressRunnable = remember {
        Runnable {
            if (touchState.active && !touchState.dragging && !touchState.longPressTriggered) {
                touchState.longPressTriggered = true
                touchState.active = false
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                latestLongPress()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { handler.removeCallbacks(longPressRunnable) }
    }

    this.pointerInteropFilter { event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                handler.removeCallbacks(longPressRunnable)
                touchState.active = true
                touchState.dragging = false
                touchState.longPressTriggered = false
                touchState.downRawX = event.rawX
                touchState.downRawY = event.rawY
                handler.postDelayed(longPressRunnable, longPressTimeoutMs)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!touchState.active || touchState.longPressTriggered) return@pointerInteropFilter true
                val totalDx = event.rawX - touchState.downRawX
                val totalDy = event.rawY - touchState.downRawY
                if (!touchState.dragging && hypot(totalDx.toDouble(), totalDy.toDouble()) > touchSlop) {
                    handler.removeCallbacks(longPressRunnable)
                    touchState.dragging = true
                    latestDragStart()
                }
                if (touchState.dragging) {
                    latestDragTotal(totalDx, totalDy)
                }
                true
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPressRunnable)
                val wasDragging = touchState.dragging
                val wasActive = touchState.active
                val didLongPress = touchState.longPressTriggered
                touchState.reset()
                if (!didLongPress && wasActive) {
                    if (wasDragging) latestDragEnd() else latestTap()
                }
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                val wasDragging = touchState.dragging
                touchState.reset()
                if (wasDragging) latestDragEnd()
                true
            }
            else -> false
        }
    }
}

private class CapsuleRawTouchState {
    var active = false
    var dragging = false
    var longPressTriggered = false
    var downRawX = 0f
    var downRawY = 0f
    fun reset() { active = false; dragging = false; longPressTriggered = false; downRawX = 0f; downRawY = 0f }
}
```
> 语义说明（对应任务第 5 点）：DOWN 记原始坐标并排长按；MOVE 位移超 `touchSlop` 判定为拖拽并回调 `onDragStart`，之后每帧回调 `onDragTotal(累计dx, 累计dy)`；UP 时若未拖拽则 `onTap`（轻点展开/还原）、拖拽则 `onDragEnd`（松手结算，宿主据此 clamp/settle/dock）；长按（`ViewConfiguration.getLongPressTimeout()` 超时未移动未拖拽）回调 `onResetPosition` 并给 haptic。`pointerInteropFilter` 用 `rawX/rawY` 而非 delta，保证跨 Compose 布局偏移时累计位移稳定。

## 4. `AgentRuntimeOverlayHost.kt` 精确 patch（上游 `agent/runtime/AgentRuntimeOverlayHost.kt`）

### 4.1 imports（before 1–5 / after 1–16）
新增：
```
+ import android.animation.Animator
+ import android.animation.AnimatorListenerAdapter
+ import android.animation.ValueAnimator
+ import android.content.res.Configuration
+ import android.view.animation.OvershootInterpolator
+ import io.github.mangi.eta.agent.overlay.OverlayCapsuleLayoutPolicy
+ import io.github.mangi.eta.agent.overlay.OverlayCapsulePosition
+ import io.github.mangi.eta.agent.overlay.OverlayDockEdge
+ import io.github.mangi.eta.agent.overlay.OverlayNormalizedPosition
+ import kotlin.math.roundToInt
```

### 4.2 字段（before 117–118 之后插入 / after 131–136）
在 `val isResultCardVisible`（`AgentRuntimeOverlayHost.kt:117`）之后新增：
```
+    private val capsuleDockEdge = mutableStateOf(OverlayDockEdge.NONE)
+    private val capsuleExpandUpward = mutableStateOf(false)
+    private var collapsedAnchorPos: OverlayCapsulePosition? = null
+    private var dragStartPos: OverlayCapsulePosition? = null
+    private var dragLatestWindowPos: OverlayCapsulePosition? = null
+    private var settleAnimator: ValueAnimator? = null
```

### 4.3 `showAmbient` 建窗（before 172–210 / after 190–243）
before：
```
        // ── 状态胶囊窗口：状态栏下方居中，收起时一句状态（含微缩镜），点击展开控制与画廊视窗 ─
        val capsule = createOverlayComposeView {
            ...
                onSwipeVirtualCanvas = { sx, sy, ex, ey, durationMs ->
                    VirtualDisplayController.dispatchUserSwipeOnCanvas(sx, sy, ex, ey, durationMs)
                },
            )
        }
        val capsuleLp = capsuleLayoutParams()
```
after：
```
        val initialPos = loadOrDefaultCapsulePosition(
            wm = wm,
            windowWidthPx = dpToPx(if (virtualDisplayState.value.active) CAPSULE_STAGE_WINDOW_WIDTH_DP else CAPSULE_WINDOW_WIDTH_DP),
        )
        collapsedAnchorPos = initialPos
        capsuleDockEdge.value = initialPos.dockEdge
        capsuleExpandUpward.value = false

        // ── 状态胶囊窗口：支持自由拖动、贴左右边缘半隐停靠与自适应上下展开 ──────
        val capsule = createOverlayComposeView {
            ...
                onSwipeVirtualCanvas = { sx, sy, ex, ey, durationMs ->
                    VirtualDisplayController.dispatchUserSwipeOnCanvas(sx, sy, ex, ey, durationMs)
                },
+               dockEdge = capsuleDockEdge.value,
+               expandUpward = capsuleExpandUpward.value,
+               onDragStart = ::onCapsuleDragStart,
+               onDragTotal = ::onCapsuleDragTotal,
+               onDragEnd = ::onCapsuleDragEnd,
+               onUndock = ::undockCapsule,
+               onResetPosition = ::resetCapsulePosition,
            )
        }
-       val capsuleLp = capsuleLayoutParams()
+       val capsuleLp = capsuleLayoutParams(initialPos)
```

### 4.4 `removeAmbientWindows` / `removeAllWindows`（before 278 / 290 / after 311 / 326）
两个函数体首行（在 `mainHandler.removeCallbacks(restoreCapsule)` 之前）各加：
```
+        settleAnimator?.cancel()
+        settleAnimator = null
```
并在 `capsuleYielded.value = false` 之后各加 `capsuleExpandUpward.value = false`。

### 4.5 `toggleCapsule`（before 331–337 / after 370–411）
before：
```
    private fun toggleCapsule() {
        val expand = !capsuleExpanded.value
        VirtualDisplayController.setStageExpanded(expand && virtualDisplayState.value.active)
        if (expand) updateCapsuleWindowBounds(expanding = true)
        capsuleExpanded.value = expand
    }
```
after：
```
    private fun toggleCapsule() {
        settleAnimator?.cancel()
        settleAnimator = null
        if (capsuleDockEdge.value != OverlayDockEdge.NONE) {
            undockCapsule(animate = false)
        }
        val expand = !capsuleExpanded.value
        VirtualDisplayController.setStageExpanded(expand && virtualDisplayState.value.active)
        if (expand) {
            val wm = windowManager
            val lp = capsuleParams
            if (wm != null && lp != null) {
                val anchor = collapsedAnchorPos ?: OverlayCapsulePosition(lp.x, lp.y, OverlayDockEdge.NONE)
                collapsedAnchorPos = anchor
                val bounds = screenBoundsAndInsets(wm)
                val collapsedH = dpToPx(CAPSULE_COLLAPSED_HEIGHT_DP)
                val expandedH = dpToPx(targetExpandedHeightDp())
                val expandedW = dpToPx(targetFullWidthDp())
                val upward = OverlayCapsuleLayoutPolicy.shouldExpandUpward(
                    anchorYPx = anchor.yPx, collapsedHeightPx = collapsedH, expandedHeightPx = expandedH,
                    screenHeightPx = bounds.widthHeightSecond, bottomInsetPx = bounds.bottomInset,
                )
                capsuleExpandUpward.value = upward
                lp.x = anchor.xPx.coerceIn(0, (bounds.widthHeightFirst - expandedW).coerceAtLeast(0))
                lp.y = OverlayCapsuleLayoutPolicy.expandedWindowTopY(
                    anchorYPx = anchor.yPx, collapsedHeightPx = collapsedH, expandedHeightPx = expandedH,
                    screenHeightPx = bounds.widthHeightSecond, topInsetPx = bounds.topInset,
                    bottomInsetPx = bounds.bottomInset, expandUpward = upward,
                )
            }
            updateCapsuleWindowBounds(expanding = true)
        }
        capsuleExpanded.value = expand
    }
```

### 4.6 `onCapsuleCollapsedSettled`（before 339 / after 413）
```
     private fun onCapsuleCollapsedSettled() {
         if (!capsuleExpanded.value) {
             VirtualDisplayController.setStageExpanded(false)
+            capsuleExpandUpward.value = false
+            val lp = capsuleParams
+            val anchor = collapsedAnchorPos
+            if (lp != null && anchor != null && capsuleDockEdge.value == OverlayDockEdge.NONE) {
+                lp.x = anchor.xPx
+                lp.y = anchor.yPx
+            }
             updateCapsuleWindowBounds(expanding = false)
         }
     }
```

### 4.7 `updateCapsuleWindowBounds`（before 346 / after 427）
```
     private fun updateCapsuleWindowBounds(expanding: Boolean = capsuleExpanded.value) {
+        if (capsuleDockEdge.value != OverlayDockEdge.NONE && !expanding) {
+            setCapsuleWindowSize(CAPSULE_DOCKED_WIDTH_DP, CAPSULE_DOCKED_HEIGHT_DP)
+            return
+        }
         val vdActive = ...
         val heightDp = when { ... }
+        val wm = windowManager
+        val lp = capsuleParams
+        if (wm != null && lp != null) {
+            val bounds = screenBoundsAndInsets(wm)
+            val targetW = dpToPx(widthDp)
+            val targetH = dpToPx(heightDp)
+            lp.x = lp.x.coerceIn(0, (bounds.widthHeightFirst - targetW).coerceAtLeast(0))
+            lp.y = lp.y.coerceIn(
+                bounds.topInset,
+                (bounds.widthHeightSecond - bounds.bottomInset - targetH).coerceAtLeast(bounds.topInset),
+            )
+            if (!expanding && capsuleDockEdge.value == OverlayDockEdge.NONE) {
+                collapsedAnchorPos = OverlayCapsulePosition(lp.x, lp.y, OverlayDockEdge.NONE)
+            }
+        }
         setCapsuleWindowSize(widthDp, heightDp)
     }
```

### 4.8 `setCapsuleWindowSize`（before 364 / after 463）
```
-        if (lp.width == width && lp.height == height) return
-        lp.width = width
-        lp.height = height
-        runCatching { wm.updateViewLayout(capsule, lp) }...
+        val sizeSame = lp.width == width && lp.height == height
+        lp.width = width
+        lp.height = height
+        runCatching {
+            if (!sizeSame || capsuleView != null) {
+                wm.updateViewLayout(capsule, lp)
+            }
+        }.onFailure { ... }
```
> 说明：原 `return` 会在尺寸不变时跳过 `updateViewLayout`，但拖拽/停靠只改 x/y 不改尺寸，导致拖动不生效；改为「尺寸不变但视图存在时仍更新」以应用新 x/y。

### 4.9 新增 5 个拖拽函数（after 483–621）
`onCapsuleDragStart` / `onCapsuleDragTotal` / `onCapsuleDragEnd` / `undockCapsule(animate)` / `resetCapsulePosition` 完整实现见 `Eta-por-main/_port/diff/host_after.kt:483–691`，要点：
- `onCapsuleDragStart()`：停靠态先展开回全宽并清零 `capsuleDockEdge`；记录 `dragStartPos`/`dragLatestWindowPos`。
- `onCapsuleDragTotal(totalDx, totalDy)`：`winH` 取展开/收起档；`overshoot = 展开?0 : dpToPx(CAPSULE_DOCK_TRIGGER_DP+24)`；`OverlayCapsuleLayoutPolicy.clampDragPosition(...)` 后仅坐标变化才 `updateViewLayout`。
- `onCapsuleDragEnd()`：展开态 `clampDragPosition` 归位 + 回算 `anchorY`（`expandUpward` 时 `y+expandedH-collapsedH`）后 `animateCapsuleWindow`；收起态 `settlePosition(canDock=true)`，`dockEdge != NONE` 则先 `animateCapsuleWindow` 滑到边再缩成 36×76，否则 `animateCapsuleWindow` 回全宽。
- `undockCapsule(animate=true)`：`undockPosition(edgeMarginPx=dpToPx(12))`，animate 时从 `edgeStartX` 起步 `OvershootInterpolator` 滑回。
- `resetCapsulePosition()`：`capsulePositionPrefs().edit().remove(orientationPrefKey()).apply()`；收起展开态；`defaultPosition(...)` 后 `animateCapsuleWindow(def.xPx, def.yPx, 240L)`。

### 4.10 动画 / 屏幕信息辅助（after 693–763）
`animateCapsuleWindow(targetX, targetY, durationMs, onFinished={})`（`ValueAnimator.ofFloat(0f,1f)` + `OvershootInterpolator(0.5f)` + `AnimatorListenerAdapter` 处理 cancel/end，结束回调里设 `capsuleDockEdge.value = settled.dockEdge` 与 36×76 尺寸）；`data class ScreenBoundsInfo(widthHeightFirst, widthHeightSecond, topInset, bottomInset)`；`screenBoundsAndInsets(wm)`（`wm.currentWindowMetrics.bounds` + `WindowInsets.Type.statusBars()/displayCutout()/navigationBars()`，fallback `dpToPx(28)`/`dpToPx(20)`）；`targetFullWidthDp()`；`targetExpandedHeightDp()`。

### 4.11 位置持久化（after 765–830）
`capsulePositionPrefs()`（`CAPSULE_PREFS_NAME="eta_overlay_capsule_pos"`）；`orientationPrefKey()`（横/竖屏分键 `pos_landscape`/`pos_portrait`）；`loadOrDefaultCapsulePosition(wm, windowWidthPx)`（`raw.split('|')` 三段 → `OverlayNormalizedPosition` → `fromNormalized`）；`persistCapsulePosition(position, bounds)`（`"${xFraction}|${yFraction}|${dockEdge.name}"`）。

### 4.12 `capsuleLayoutParams`（before 437–453 / after 889–909）
```
-    private fun capsuleLayoutParams(): WindowManager.LayoutParams =
-        WindowManager.LayoutParams(
-            dpToPx(if (virtualDisplayState.value.active) CAPSULE_STAGE_WINDOW_WIDTH_DP else CAPSULE_WINDOW_WIDTH_DP),
-            dpToPx(CAPSULE_COLLAPSED_HEIGHT_DP),
-            overlayType(), ... ).apply {
-            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
-            y = statusBarHeightPx()
-            windowAnimations = 0
-            softInputMode = ...
-        }
+    private fun capsuleLayoutParams(initialPos: OverlayCapsulePosition): WindowManager.LayoutParams {
+        val isDocked = initialPos.dockEdge != OverlayDockEdge.NONE
+        val widthDp = if (isDocked) CAPSULE_DOCKED_WIDTH_DP else targetFullWidthDp()
+        val heightDp = if (isDocked) CAPSULE_DOCKED_HEIGHT_DP else CAPSULE_COLLAPSED_HEIGHT_DP
+        return WindowManager.LayoutParams(
+            dpToPx(widthDp), dpToPx(heightDp), overlayType(), ... ).apply {
+            gravity = Gravity.TOP or Gravity.START
+            x = initialPos.xPx
+            y = initialPos.yPx
+            windowAnimations = 0
+            softInputMode = ...
+        }
+    }
```
> 关键：`gravity` 由 `TOP|CENTER_HORIZONTAL` 改为 `TOP|START`，并把 `x/y` 显式设到 `initialPos`——只有 START 重力 + 绝对 x/y 才能表达「拖到任意位置 + 贴边停靠」。`statusBarHeightPx()`（before 455）不再作为默认 y，而是由 `defaultPosition()` 的 `topInset` 承担。

### 4.13 常量（before 551–559 / after 1013–1016）
```
+        const val CAPSULE_DOCKED_WIDTH_DP = 36
+        const val CAPSULE_DOCKED_HEIGHT_DP = 76
+        const val CAPSULE_DOCK_TRIGGER_DP = 48
+        const val CAPSULE_PREFS_NAME = "eta_overlay_capsule_pos"
```

## 5. `AgentOverlayText.kt` 精确 patch（本地 `agent/overlay/AgentOverlayText.kt`，已应用）

上游 text.diff：
```
@@ -87,6 +87,7 @@ internal fun toolDisplayNameResource(name: String): Int? = when (name) {
     "fetch_url" -> R.string.tool_fetch_url
     "generate_image" -> R.string.tool_generate_image
     "update_task_list" -> R.string.tool_update_task_list
+    "ask_user_question" -> R.string.tool_ask_user_question
     "terminal" -> R.string.tool_terminal
```
本地等价落点：`app/src/main/kotlin/io/github/mangi/eta/agent/overlay/AgentOverlayText.kt:121`（`"get_logcat" -> R.string.tool_get_logcat` 之后、`:123 else -> null` 之前）插入同一行：
```
+    "ask_user_question" -> R.string.tool_ask_user_question
```
本地 `tool_ask_user_question` 三语已存在（`values/strings.xml:1232`、`values-en:1249`、`values-zh-rTW:1232`），无新增资源。此改动已落到工作树（`git status` 显示 `M AgentOverlayText.kt`，LF/CRLF 提示可忽略）。

## 6. 本地缺失 API 与替代方案

| 上游引用 | 本地状态 | 替代 / 说明 |
|---|---|---|
| `agent/overlay/ui` 包 | 缺 | 策略层落 `agent/overlay/OverlayCapsuleLayoutPolicy.kt`（任务允许路径）；UI 层未落地（见 §7）。 |
| `OverlayDockEdge` / `OverlayCapsulePosition` / `OverlayNormalizedPosition` | 上游独有 | 随 policy 文件一起落地本地（§1），纯 Kotlin。 |
| `rememberAgentOverlaySurfaceStyle()` / `AgentOverlaySurfaceStyle` | 上游独有 | 本地无；落 `EtaVoicePanel` 时用 `rememberEtaVoicePanelColors()`（`EtaVoicePanel.kt:194`）替代。 |
| `VirtualDisplaySnapshot` / `VirtualDisplayController` / `OverlaySupplementInput` / `VirtualDisplayStageSection` / `VirtualDisplayMicroLens` | 上游独有 | 本地无虚拟屏微缩镜；`EtaVoicePanel` 侧无此分支，可整段裁掉（不影响拖拽/停靠语义）。 |
| `AgentOverlayState.thought` / `state.phase` | 上游模型 | 本地用 `EtaVoiceUiState` / `EtaVoicePhase`；PhaseIndicator 的 `RUNNING/PAUSED` 映射本地 `PROCESSING`。 |
| `MiuixTheme.colorScheme.onSurfaceVariantSummary` | 上游 | `miuix = 0.9.4`（`libs.versions.toml:9`）本地已引入；`onSurfaceVariantSummary` 若本地 MiuiX 主题无该扩展，回退 `onSurfaceVariant`。 |
| `Icons.AutoMirrored.Rounded.KeyboardArrowLeft/Right` | 可用 | `material-icons-extended`（`libs.versions.toml:50`）本地已声明。 |
| `pointerInteropFilter` / `ViewConfiguration` / `HapticFeedbackType` / `OvershootInterpolator` / `WindowMetrics.currentWindowMetrics` | 可用 | 本地 `TakeoverActivity.kt:55`、`GestureIndicator.kt:19` 已用；`currentWindowMetrics` 需 minSdk 30+（AGENTS 要求 Android 13+，满足）。 |
| `dpToPx` | 本地 host 服务无 | `EtaAssistantOverlayService.kt` 无 `dpToPx` 帮助函数（现用 `resources.displayMetrics.density`）；落宿主时补 `private fun dpToPx(dp: Int) = (dp * resources.displayMetrics.density).toInt()`。 |
| `capsuleParams` / `capsuleView` / `windowManager` | 本地命名不同 | `EtaAssistantOverlayService` 用 `windowParams`/`windowView`/`windowManager`（`EtaAssistantOverlayService.kt:198–200`）。 |
| `serviceContext` | 本地 `Service` 本身即 Context | 落宿主时 `serviceContext` → `this`。 |
| `overlayType()` / `statusBarHeightPx()` | 本地不同 | 本地 `EtaAssistantOverlayService` 用 `TYPE_APPLICATION_OVERLAY` + `FLAG_LAYOUT_IN_SCREEN` + `setFitInsetsTypes(0)`（`:711–726`）；停靠语义需要改 `gravity = TOP or START` 并显式设 `x/y`，不再依赖 `FLAG_LAYOUT_IN_SCREEN` 的 inset 自动贴顶。 |

## 7. 本地落点映射（EtaVoicePanel / EtaAssistantOverlayService）

若主控决定把拖拽/停靠落到本地语音面板而非新建 `AgentOverlayCapsule.kt`，锚点如下：
- **UI 层（`EtaVoicePanel.kt`）**：`internal fun EtaVoicePanel(` @137；顶栏 Row `if (hasMessages && !detailsExpanded)` @273；拖拽手柄 `testTag("eta_assistant_drag_handle")` + `detectVerticalDragGestures` @313–348（现仅纵向高度拖）。落法：给顶栏 Row 加 `capsuleRawTouchHandler(enabled, onTap = onToggle, onLongPress = onReset, onDragStart/Total/End = 新增参数)`，新增 7 个 `dockEdge/expandUpward/onDrag*/onUndock/onResetPosition` 形参并透传给 `EtaAssistantOverlayService`。
- **宿主层（`EtaAssistantOverlayService.kt`）**：`showWindow()` @581；`params = WindowManager.LayoutParams(minOf(wm.currentWindowMetrics.bounds.width(), 600*density), WRAP_CONTENT, TYPE_APPLICATION_OVERLAY, ...)` @711；`gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL` @722；`wm.addView(view, params)` @731；`windowManager/windowView/windowParams` @737–739；`onContentBounds = { bounds -> touchBounds = bounds; touchRegion?.update(bounds) }` @696；`removeWindow` @1344。落法：把 `gravity` 改 `TOP or START` + 显式 `x/y`；加 `capsuleDockEdge/collapsedAnchorPos/dragStartPos/dragLatestWindowPos/settleAnimator` 字段与 §4.5–4.12 的 5 个函数 + `screenBoundsAndInsets`；`CAPSULE_*` 常量放入 `companion object`（`EtaAssistantOverlayService.kt:1504`）。
- **注意**：本地窗口是 `WRAP_CONTENT` 高 + `BOTTOM` 重力，与上游「固定分档宽 × 高度 + TOP|START 绝对定位」模型不同。要完整复刻上游停靠，必须把窗口定位模型改为上游式（START 重力 + 绝对 x/y + 固定分档尺寸），否则 `clampDragPosition` 的 `x` 钳位会因 `WRAP_CONTENT` 右缘不确定而失准。

## 8. 测试说明（`OverlayCapsuleLayoutPolicyTest.kt`，9 例）
- 逐字保留上游 5 例：`defaultPositionCentersHorizontallyBelowTopInset`、`settleSnapsToLeftOrRightEdgeWhenDraggedPastThreshold`、`undockRestoresFullWindowInsideScreen`、`expansionDirectionSwitchesUpwardNearBottomAndKeepsBoundsSafe`、`normalizedRoundTripPreservesRelativePositionAcrossSizes`。
- 本地补 4 例边界：
  - `clampDragPositionNeverLeavesScreenSafeArea`：越出 `[0 .. screenW-winW]` / `[topInset .. screenH-bottomInset-winH]` 的原始坐标一律被 clamp。
  - `dragOvershootIsCappedSoDockTriggerStaysReachable`：`allowEdgeOvershootPx = dockTrigger+24` 时越边余量有上界，仍能摸到停靠阈值。
  - `settleBelowDockThresholdKeepsCapsuleFloating`：`rawX` 未达 `±dockTrigger` 时 `settlePosition` 返回 `NONE` 且保持浮空。
  - `dockedTabLeavesClickableMarginForUnderlyingButtons`：停靠小耳 `36×76` + `undockPosition(edgeMarginPx=12dp)` 还原后左右各留可点击边距，不遮底层按钮。
- 依赖：JUnit4（`gradle/libs.versions.toml:257 testImplementation(libs.junit)`，本地 gradle cache 有 junit 4.13.2 + hamcrest 1.3）。仅调用 policy 8 个纯函数，无 Android/Robolectric，JVM 单测可跑。

## 9. 编译自查（未跑 gradle，静态核对）
- `OverlayCapsuleLayoutPolicy.kt`：仅 `import kotlin.math.roundToInt`，全为 `Int/Float` 运算 + `coerceIn/coerceAtLeast/coerceIn`，无 androidx、无上游独有类 → 可独立编译。
- `OverlayCapsuleLayoutPolicyTest.kt`：仅 `org.junit.*` + policy 类型 → 可独立编译。
- 三语 `strings_overlay_dock.xml`：9 键三语一致，`%1$s` 占位符仅 `capsule_toggle/tab_toggle/docked_state` 含；无 XML 转义问题；与既有 `strings.xml` 无键冲突。
- `AgentOverlayText.kt` 改 1 行：`tool_ask_user_question` 三语存在 → 可编译。
- 上游 capsule/host patch 未落地本地文件（§3/§4 为报告）；若主控直接 apply 上游文件，则依赖上游的 `rememberAgentOverlaySurfaceStyle` 等类型（本地无），需按 §6 替换，否则该两文件在本仓库无法独立编译——这是上游文件与本地分叉的根本差异。

## 10. 后续主控动作建议
1. 直接保留已落地的 5 个新文件 + 1 处 `AgentOverlayText.kt` 改动。
2. 决策 UI 落点：A) 新建 `agent/overlay/ui/AgentOverlayCapsule.kt` + `agent/runtime/AgentRuntimeOverlayHost.kt`（需引入上游整套 overlay 模型，改动面大）；B) 把拖拽/停靠落到本地 `EtaVoicePanel.kt` + `EtaAssistantOverlayService.kt`（§7），改动面小、贴合本地品牌。
3. 编译由主控统一执行：`./gradlew :app:assembleDebug` + `./gradlew :app:testDebugUnitTest --tests '*OverlayCapsuleLayoutPolicyTest'`。
