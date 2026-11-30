package io.github.mangi.eta.agent.session

/**
 * ETA-07：巨大会话「尾页优先 + 向上分批补齐」的窗口模型，纯逻辑、无 Android 依赖。
 *
 * 约定：
 * 1. 一个会话的消息按 `sort_index` 升序排列后，每条消息有一个 **绝对下标**（0 起）。
 * 2. 窗口 = 已装载的连续绝对下标区间 `[windowStart, windowEnd)`，[ids] 与区间一一对应，
 *    且顺序 = 时间顺序，天然满足「无重复、无缺口」。
 * 3. 尚未装载的区间用**占位行**表示（[ConversationRow.placeholder] = true）。占位行的 id 是
 *    固定常量，不会和真实消息 id 冲突，因此 Compose `items(key = ...)` 在向上补齐、尾部追加
 *    时都能保住 key：真实消息行 key 恒等于消息 id，占位行被真实行替换时只多出/少掉一行占位，
 *    不会整列表跳变。
 * 4. 尾页优先：[tail] 只装载最后 [pageSize] 条；用户滚到顶部时 [prepend] 向前扩一页，而
 *    已装载的尾部保持为新区间的后缀（tail 不被覆盖）；超过 6000 条也一样，逐页推进到
 *    头部为止。窗口只增不减，直到用户离开页面。
 */
data class ConversationRow(
    /** 列表稳定 key：真实行 = 消息 id；占位行 = HEAD/TAIL 占位常量。 */
    val id: String,
    /** 该行对应的绝对下标；占位行是它开始覆盖的下标。 */
    val index: Int,
    /** true 表示这只是占位标记，没有消息内容。 */
    val placeholder: Boolean = false,
    /** 占位行覆盖了多少条尚未装载的消息；真实行恒为 0。 */
    val placeholderCount: Int = 0,
)

/**
 * 巨大会话的分页窗口。
 *
 * `ids.size == windowEnd - windowStart` 是硬约束：任何窗口都必须与绝对下标对齐，
 * 否则「无重复无缺口」和「占位行数量」都会失真。
 */
data class ConversationWindow(
    val pageSize: Int,
    val totalCount: Int,
    val windowStart: Int,
    val windowEnd: Int,
    val ids: List<String>,
) {
    init {
        require(pageSize >= 1) { "pageSize 必须 >= 1，当前 $pageSize" }
        require(totalCount >= 0) { "totalCount 不能为负，当前 $totalCount" }
        require(windowStart in 0..windowEnd) { "windowStart=$windowStart 必须落在 [0, windowEnd=$windowEnd]" }
        require(windowEnd <= totalCount) { "windowEnd=$windowEnd 不能超过 totalCount=$totalCount" }
        require(ids.size == windowEnd - windowStart) {
            "ids.size=${ids.size} 必须等于 windowEnd-windowStart=${windowEnd - windowStart}"
        }
    }

    /** 已装载条数。 */
    val loadedCount: Int get() = ids.size

    /** 头部还有多少条未装载（= 顶部占位行覆盖的条数）。 */
    val unloadedBefore: Int get() = windowStart

    /** 尾部还有多少条未装载（= 尾部占位行覆盖的条数）。 */
    val unloadedAfter: Int get() = totalCount - windowEnd

    /** 还能不能继续向前补齐。 */
    val hasMoreBefore: Boolean get() = windowStart > 0

    /** 尾部是否还有未装载的消息（正常首屏尾页装载后为 false）。 */
    val hasMoreAfter: Boolean get() = windowEnd < totalCount

    /** 顶部锚点：窗口里最老一条消息的 id，尾部追加时用它判断可见位置是否被推动。 */
    val headId: String? get() = ids.firstOrNull()

    /** 窗口里最新一条消息的 id。 */
    val tailId: String? get() = ids.lastOrNull()

    /** 消息在会话里的绝对下标；不在窗口内返回 -1（不抛异常，UI 侧按「未装载」处理）。 */
    fun indexOf(id: String): Int {
        val local = ids.indexOf(id)
        return if (local < 0) -1 else windowStart + local
    }

    /** 列表行模型：头部占位（若有）+ 已装载真实行 + 尾部占位（若有）。 */
    fun rows(includePlaceholders: Boolean = true): List<ConversationRow> = buildList {
        if (includePlaceholders && hasMoreBefore) {
            add(ConversationRow(HEAD_PLACEHOLDER_ID, 0, placeholder = true, placeholderCount = windowStart))
        }
        ids.forEachIndexed { offset, id -> add(ConversationRow(id, windowStart + offset)) }
        if (includePlaceholders && hasMoreAfter) {
            add(ConversationRow(TAIL_PLACEHOLDER_ID, windowEnd, placeholder = true, placeholderCount = unloadedAfter))
        }
    }

    /** 占位标记行（不参与内容渲染，只保住列表结构）。 */
    fun placeholderRows(): List<ConversationRow> = rows().filter { it.placeholder }

    fun isEmpty(): Boolean = totalCount == 0 && ids.isEmpty()

    companion object {
        /** 一页条数：尾页与向上补齐都用同一大小。 */
        const val DEFAULT_PAGE_SIZE = 200

        /** 头部占位行 key：整段历史上未装载时用它占住列表首行。 */
        const val HEAD_PLACEHOLDER_ID = "eta_t07_placeholder_head"

        /** 尾部占位行 key。 */
        const val TAIL_PLACEHOLDER_ID = "eta_t07_placeholder_tail"

        fun empty(pageSize: Int = DEFAULT_PAGE_SIZE): ConversationWindow =
            ConversationWindow(pageSize = pageSize, totalCount = 0, windowStart = 0, windowEnd = 0, ids = emptyList())

        /** 尾页起始下标：总条数不足一页时从头开始。 */
        fun tailStart(totalCount: Int, pageSize: Int = DEFAULT_PAGE_SIZE): Int =
            maxOf(0, totalCount - pageSize.coerceAtLeast(1))

        /**
         * 用「绝对起点 + 升序 id 列表」构造窗口，越界自动收敛。
         *
         * 读取方（DAO / fake loader）偶尔会返回比请求少的一页，这里不假设 ids.size 正好等于
         * pageSize，只要求它和真实起点、总条数相容。
         */
        fun of(
            pageSize: Int,
            totalCount: Int,
            windowStart: Int,
            ids: List<String>,
        ): ConversationWindow {
            val total = totalCount.coerceAtLeast(0)
            val safeStart = windowStart.coerceIn(0, total)
            val room = total - safeStart
            val trimmed = if (ids.size <= room) ids else ids.take(room)
            return ConversationWindow(
                pageSize = pageSize,
                totalCount = total,
                windowStart = safeStart,
                windowEnd = safeStart + trimmed.size,
                ids = trimmed,
            )
        }

        /** 首屏：只装最后 [pageSize] 条。 */
        fun tail(totalIds: List<String>, pageSize: Int = DEFAULT_PAGE_SIZE): ConversationWindow {
            val start = tailStart(totalIds.size, pageSize)
            return of(pageSize, totalIds.size, start, totalIds.subList(start, totalIds.size))
        }

        /**
         * 向上补齐一页：以当前窗口顶部消息 id 作锚点在最新全序里定位，再向前扩 [pageSize] 条。
         *
         * - 已装载的尾部保留为新窗口的后缀（tail 不被覆盖）；
         * - 锚点 id 找不到（消息被删 / 索引重建）时退化为重新装尾页，绝不返回空窗口；
         * - 已经到头部时幂等返回同一窗口。
         */
        fun prepend(
            totalIds: List<String>,
            pageSize: Int = DEFAULT_PAGE_SIZE,
            current: ConversationWindow,
        ): ConversationWindow {
            val total = totalIds.size
            if (total == 0) return empty(pageSize)
            val anchorId = current.headId
            val anchorIndex = if (anchorId == null) -1 else totalIds.indexOf(anchorId)
            if (anchorIndex < 0) return tail(totalIds, pageSize)
            val start = maxOf(0, anchorIndex - pageSize)
            val end = minOf(total, maxOf(anchorIndex + 1, current.windowEnd))
            return of(pageSize, total, start, totalIds.subList(start, end))
        }

        /**
         * 尾部追加后的滑动规则：
         *
         * - 窗口原本贴着尾部（用户在看最新消息）→ 窗口下界不动、上界跟到新尾部，
         *   顶部锚点 id 不变，只有新消息出现在下面，可见位置不错乱；
         * - 窗口停在历史位置 → 窗口一帧不动，只更新 totalCount（尾部占位行变长）。
         */
        fun followAppend(
            totalIds: List<String>,
            pageSize: Int = DEFAULT_PAGE_SIZE,
            current: ConversationWindow,
        ): ConversationWindow {
            val total = totalIds.size
            if (total == 0) return empty(pageSize)
            if (current.isEmpty() || current.ids.isEmpty()) return tail(totalIds, pageSize)
            val wasAtTail = current.windowEnd >= current.totalCount
            val end = if (wasAtTail) total else minOf(current.windowEnd, total)
            val start = minOf(maxOf(0, current.windowStart), end)
            return of(pageSize, total, start, totalIds.subList(start, end))
        }
    }
}
