package io.github.mangi.eta.agent.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import io.github.mangi.eta.agent.accessibility.AccessibilityScrollHeuristics.hasScrollCapability

internal data class NodeTraversalState(
    val maxVisitedNodes: Int,
    val activePath: MutableSet<AccessibilityNodeInfo> = hashSetOf(),
    var visitedNodes: Int = 0,
    var truncated: Boolean = false,
)

internal sealed interface NodeValidation {
    data class Valid(val indexedNode: IndexedNode) : NodeValidation
    data class Invalid(val result: AgentAccessibilityService.NodeActionResult) : NodeValidation
}

internal data class IndexedNode(
    val index: Int,
    val node: AccessibilityNodeInfo,
    val uniqueId: String,
    val windowId: Int,
    val text: String,
    val desc: String,
    val className: String,
    val packageName: String,
    val viewId: String,
    val bounds: Rect,
    val clickable: Boolean,
    val longClickable: Boolean,
    val scrollable: Boolean,
    val focused: Boolean,
    val editable: Boolean,
    val password: Boolean,
    val enabled: Boolean,
    val checked: Boolean?,
    val selected: Boolean,
    val hint: String,
    val clickTarget: NodeActionTarget?,
    val longClickTarget: NodeActionTarget?,
    val scrollTarget: NodeActionTarget?,
) {
    fun hasStrongIdentity(): Boolean = identity().strong

    fun sameSemanticIdentity(other: IndexedNode): Boolean =
        windowId == other.windowId &&
            packageName == other.packageName &&
            className == other.className &&
            viewId == other.viewId &&
            text == other.text &&
            desc == other.desc

    fun identityMatches(refreshed: AccessibilityNodeInfo): Boolean =
        identity().matches(refreshed.toIdentity())

    private fun identity(): AccessibilityNodeIdentity = AccessibilityNodeIdentity(
        uniqueId = uniqueId,
        windowId = windowId,
        packageName = packageName,
        className = className,
        viewId = viewId,
        text = text,
        description = desc,
        password = password,
    )

    private fun AccessibilityNodeInfo.toIdentity(): AccessibilityNodeIdentity =
        AccessibilityNodeIdentity(
            uniqueId = uniqueId.orEmpty(),
            windowId = windowId,
            packageName = packageName?.toString().orEmpty(),
            className = className?.toString().orEmpty(),
            viewId = viewIdResourceName.orEmpty(),
            text = (if (isShowingHintText) "" else text?.toString().orEmpty()).take(120),
            description = contentDescription?.toString().orEmpty().take(120),
            password = isPassword,
        )

    fun toUiNode(): AgentAccessibilityService.UiNode =
        AgentAccessibilityService.UiNode(
            index = index,
            text = text,
            desc = desc,
            className = className,
            packageName = packageName,
            viewId = viewId,
            bounds = bounds,
            clickable = clickable,
            longClickable = longClickable,
            scrollable = scrollable,
            focused = focused,
            editable = editable,
            password = password,
            enabled = enabled,
            checked = checked,
            selected = selected,
            hint = hint,
        )
}

internal data class NodeActionTarget(
    val node: AccessibilityNodeInfo,
    val identity: AccessibilityNodeIdentity,
) {
    fun resolveFor(descendant: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (!runCatching { node.refresh() }.getOrDefault(false)) return null
        if (!node.isVisibleToUser || !node.isEnabled) return null
        val refreshedIdentity = AccessibilityNodeIdentity(
            uniqueId = node.uniqueId.orEmpty(),
            windowId = node.windowId,
            packageName = node.packageName?.toString().orEmpty(),
            className = node.className?.toString().orEmpty(),
            viewId = node.viewIdResourceName.orEmpty(),
            text = node.text?.toString().orEmpty().take(120),
            description = node.contentDescription?.toString().orEmpty().take(120),
            password = node.isPassword,
        )
        if (!identity.matches(refreshedIdentity)) return null
        var current: AccessibilityNodeInfo? = descendant
        var depth = 0
        while (current != null && depth <= AccessibilityNodeTreeCollector.MAX_UI_TREE_DEPTH) {
            if (current == node) return node
            current = current.parent
            depth++
        }
        return null
    }

    companion object {
        fun capture(node: AccessibilityNodeInfo): NodeActionTarget = NodeActionTarget(
            node = node,
            identity = AccessibilityNodeIdentity(
                uniqueId = node.uniqueId.orEmpty(),
                windowId = node.windowId,
                packageName = node.packageName?.toString().orEmpty(),
                className = node.className?.toString().orEmpty(),
                viewId = node.viewIdResourceName.orEmpty(),
                text = node.text?.toString().orEmpty().take(120),
                description = node.contentDescription?.toString().orEmpty().take(120),
                password = node.isPassword,
            ),
        )
    }
}

/**
 * 负责无障碍 UI 节点树的广度查找、深度裁剪收集及节点文本/边界辅助读取。
 */
internal object AccessibilityNodeTreeCollector {

    const val MAX_UI_TREE_DEPTH = 24
    const val MAX_FOCUS_SEARCH_NODES = 512

    fun findNode(
        node: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        val visited = hashSetOf<AccessibilityNodeInfo>()
        queue.addLast(node to 0)
        while (queue.isNotEmpty() && visited.size < MAX_FOCUS_SEARCH_NODES) {
            val (current, depth) = queue.removeFirst()
            if (!visited.add(current)) continue
            if (predicate(current)) return current
            if (depth >= MAX_UI_TREE_DEPTH) continue
            for (childIndex in 0 until current.childCount) {
                val child = runCatching { current.getChild(childIndex) }.getOrNull() ?: continue
                queue.addLast(child to depth + 1)
            }
        }
        return null
    }

    fun collectNodes(
        node: AccessibilityNodeInfo,
        out: MutableList<IndexedNode>,
        maxNodes: Int,
        depth: Int,
        traversal: NodeTraversalState,
        clickableAncestor: NodeActionTarget? = null,
        longClickableAncestor: NodeActionTarget? = null,
        scrollableAncestor: NodeActionTarget? = null,
    ) {
        if (out.size >= maxNodes) {
            traversal.truncated = true
            return
        }
        if (depth > MAX_UI_TREE_DEPTH || traversal.visitedNodes >= traversal.maxVisitedNodes) {
            traversal.truncated = true
            return
        }
        if (!traversal.activePath.add(node)) {
            traversal.truncated = true
            return
        }
        traversal.visitedNodes++
        try {
            // 不可见父节点的后代不会成为可操作目标，尽早裁掉这类大分支。
            val visible = node.isVisibleToUser
            if (depth > 0 && !visible) return

            val bounds = node.bounds()
            val text = node.realText().take(120)
            val hint = node.hintText?.toString().orEmpty().take(60)
            val desc = node.contentDescription?.toString().orEmpty().take(120)
            val clickable = node.isClickable
            val longClickable = node.isLongClickable
            val scrollable = node.isScrollable
            val focused = node.isFocused
            val editable = node.isEditable
            val password = node.isPassword
            val enabled = node.isEnabled
            val clickTarget = if (clickable && enabled) {
                NodeActionTarget.capture(node)
            } else {
                clickableAncestor
            }
            val longClickTarget = if (longClickable && enabled) {
                NodeActionTarget.capture(node)
            } else {
                longClickableAncestor
            }
            val hasScrollCapability = enabled && node.hasScrollCapability()
            val scrollTarget = if (hasScrollCapability) {
                NodeActionTarget.capture(node)
            } else {
                scrollableAncestor
            }
            val useful = text.isNotBlank() ||
                desc.isNotBlank() ||
                clickable ||
                longClickable ||
                hasScrollCapability ||
                focused ||
                editable
            if (visible && bounds.width() > 2 && bounds.height() > 2 && useful) {
                out += IndexedNode(
                    index = out.size,
                    node = node,
                    uniqueId = node.uniqueId.orEmpty(),
                    windowId = node.windowId,
                    text = text,
                    desc = desc,
                    className = node.className?.toString().orEmpty(),
                    packageName = node.packageName?.toString().orEmpty(),
                    viewId = node.viewIdResourceName.orEmpty(),
                    bounds = Rect(bounds),
                    clickable = clickable,
                    longClickable = longClickable,
                    scrollable = scrollTarget != null,
                    focused = focused,
                    editable = editable,
                    password = password,
                    enabled = enabled,
                    checked = node.isCheckable.takeIf { it }?.let { node.isChecked },
                    selected = node.isSelected,
                    hint = hint,
                    clickTarget = clickTarget,
                    longClickTarget = longClickTarget,
                    scrollTarget = scrollTarget,
                )
            }
            for (index in 0 until node.childCount) {
                if (
                    out.size >= maxNodes ||
                    traversal.visitedNodes >= traversal.maxVisitedNodes
                ) {
                    traversal.truncated = true
                    return
                }
                val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
                collectNodes(
                    node = child,
                    out = out,
                    maxNodes = maxNodes,
                    depth = depth + 1,
                    traversal = traversal,
                    clickableAncestor = clickTarget,
                    longClickableAncestor = longClickTarget,
                    scrollableAncestor = scrollTarget,
                )
            }
        } finally {
            traversal.activePath.remove(node)
        }
    }
}

internal fun AccessibilityNodeInfo.bounds(): Rect =
    Rect().also { getBoundsInScreen(it) }

/**
 * 输入框的真实内容。空框显示提示文字时 text 返回的是提示语，若当作已有内容，
 * 追加输入会把提示拼进结果，清空后读回校验也会误报失败。
 */
internal fun AccessibilityNodeInfo.realText(): String =
    if (isShowingHintText) "" else text?.toString().orEmpty()

internal fun AccessibilityNodeInfo.isUsableInputTarget(): Boolean =
    isEditable && isEnabled && isVisibleToUser

internal fun AccessibilityNodeInfo.incrementalTextValidationError(): AgentAccessibilityService.NodeActionResult? {
    val currentText = text
    if (isPassword || currentText == null) {
        return AgentAccessibilityService.NodeActionResult.failure(
            "TEXT_CONTENT_UNAVAILABLE",
            "当前输入框不允许可靠读取已有文本；请用 replace_text 提供完整值",
        )
    }
    if (
        !TextEditPlanner.canSafelyReconstruct(
            password = false,
            textAvailable = true,
            textLength = currentText.length,
            selectionStart = textSelectionStart,
            selectionEnd = textSelectionEnd,
        )
    ) {
        return AgentAccessibilityService.NodeActionResult.failure(
            "TEXT_SELECTION_UNAVAILABLE",
            "当前输入框未提供可靠光标或选区；请用 replace_text 提供完整值",
        )
    }
    return null
}
