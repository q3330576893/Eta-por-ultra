package io.github.mangi.eta.agent.model

/**
 * 上下文压缩前的结构化交接摘要。
 *
 * 压缩会把一整段历史折叠成一段文字，如果只留自由文本，下一轮最容易丢的是「还没做完什么」。
 * 这里把交接内容定成固定骨架（已完成 / 待办 / 关键事实 / 下一步），渲染成标记文本，
 * 并支持从标记文本反解析，方便回放与去重合并。
 */
data class HandoffSection(
    val title: String,
    val bullets: List<String>,
)

data class HandoffDocument(
    val sections: List<HandoffSection>,
) {
    val isEmpty: Boolean
        get() = sections.all { it.bullets.isEmpty() }
}

object CompactionHandoff {

    /** 默认字符预算，约等于 1000 token。 */
    const val DEFAULT_MAX_CHARS: Int = 4000

    private const val SECTION_PREFIX = "## "
    private const val BULLET_PREFIX = "- "
    private const val ELLIPSIS = "…"

    /** 剩余留白小于这个长度时不截断条目，直接整条丢弃（半句话没有信息量）。 */
    private const val MIN_TRUNCATED_BULLET_CHARS = 12

    /**
     * 渲染成交接文本。
     *
     * 超预算时按「整条」丢弃尾部条目而不是切句子——半句话的交接比没有更糟；最后补一行未显示计数。
     * 单条本身就超预算时才对它做截断。
     */
    fun render(document: HandoffDocument, maxChars: Int = DEFAULT_MAX_CHARS): String {
        if (maxChars <= 0) return ""
        val sections = document.sections.mapNotNull { section ->
            val title = section.title.trim()
            if (title.isEmpty()) return@mapNotNull null
            val bullets = section.bullets.mapNotNull { bullet ->
                bullet.replace("\r", " ").replace("\n", " ").trim().takeIf { it.isNotEmpty() }
            }
            if (bullets.isEmpty()) null else HandoffSection(title, bullets)
        }
        if (sections.isEmpty()) return ""

        val builder = StringBuilder()
        var omitted = 0
        var stopped = false
        for (section in sections) {
            if (stopped) {
                omitted += section.bullets.size
                continue
            }
            val header = "$SECTION_PREFIX${section.title}\n"
            if (builder.length + header.length > maxChars) {
                stopped = true
                omitted += section.bullets.size
                continue
            }
            builder.append(header)
            for (bullet in section.bullets) {
                val line = "$BULLET_PREFIX$bullet\n"
                if (builder.length + line.length > maxChars) {
                    // 预算还够一小段时把这一条截断并标省略号：交接宁可留半句，也不要整块消失。
                    val room = maxChars - builder.length
                    if (room >= MIN_TRUNCATED_BULLET_CHARS) {
                        val keep = room - BULLET_PREFIX.length - 2
                        if (keep > 0) {
                            builder.append(BULLET_PREFIX)
                                .append(bullet.take(keep))
                                .append(ELLIPSIS)
                                .append('\n')
                        }
                    }
                    stopped = true
                    omitted += 1
                    continue
                }
                builder.append(line)
            }
        }

        if (omitted > 0) {
            val note = "${ELLIPSIS}（另有 $omitted 条未显示）\n"
            if (builder.length + note.length <= maxChars) {
                builder.append(note)
            } else {
                // 预算连注释都放不下时，退化为把末尾压到预算内并标省略号。
                val budget = (maxChars - note.length).coerceAtLeast(0)
                if (builder.length > budget) builder.setLength(budget)
                builder.append(note)
            }
        }

        var text = builder.toString()
        if (text.length > maxChars) {
            text = text.take((maxChars - 1).coerceAtLeast(0)) + ELLIPSIS
        }
        return text
    }

    /** 只认 `## ` 标题行与 `- ` 条目行，其它行忽略；没有 section 时返回空文档。 */
    fun parse(text: String): HandoffDocument {
        if (text.isBlank()) return HandoffDocument(emptyList())
        val sections = mutableListOf<Pair<String, MutableList<String>>>()
        for (rawLine in text.split('\n')) {
            val line = rawLine.trimEnd('\r')
            when {
                line.startsWith(SECTION_PREFIX) -> {
                    val title = line.removePrefix(SECTION_PREFIX).trim()
                    if (title.isNotEmpty()) sections += title to mutableListOf()
                }

                line.startsWith(BULLET_PREFIX) -> {
                    val bullet = line.removePrefix(BULLET_PREFIX).trim()
                    if (bullet.isNotEmpty()) sections.lastOrNull()?.second?.add(bullet)
                }
            }
        }
        return HandoffDocument(sections.map { (title, bullets) -> HandoffSection(title, bullets) })
    }

    /** 按标题合并：保持首次出现顺序，同标题条目按出现顺序追加去重。 */
    fun merge(documents: List<HandoffDocument>): HandoffDocument {
        val order = mutableListOf<String>()
        val bulletsByTitle = mutableMapOf<String, MutableList<String>>()
        for (document in documents) {
            for (section in document.sections) {
                val title = section.title.trim()
                if (title.isEmpty()) continue
                val target = bulletsByTitle.getOrPut(title) {
                    order += title
                    mutableListOf()
                }
                for (bullet in section.bullets) {
                    val cleaned = bullet.trim()
                    if (cleaned.isNotEmpty() && cleaned !in target) target += cleaned
                }
            }
        }
        return HandoffDocument(order.map { HandoffSection(it, bulletsByTitle.getValue(it)) })
    }
}
