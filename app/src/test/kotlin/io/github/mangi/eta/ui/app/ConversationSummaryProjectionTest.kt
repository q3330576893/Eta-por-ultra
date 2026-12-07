package io.github.mangi.eta.ui.app

import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationSummaryProjectionTest {

    @Test
    fun previewIsComputedOnceForTheSameMessageInstance() {
        val projection = ConversationSummaryProjection()
        val message = UserMessageUi(id = "m1", content = "hello", createdAt = 1L)
        var calls = 0

        val first = projection.preview("c1", message) { calls++; "first" }
        val second = projection.preview("c1", message) { calls++; "second" }

        assertEquals("first", first)
        assertEquals("first", second)
        assertEquals(1, calls)
    }

    @Test
    fun previewIsRecomputedWhenTheMessageInstanceChanges() {
        val projection = ConversationSummaryProjection()
        val before = AgentMessageUi(id = "a1", content = "partial", createdAt = 1L)
        val after = before.copy(content = "partial answer")

        var calls = 0
        projection.preview("c1", before) { calls++; "before" }
        val value = projection.preview("c1", after) { calls++; "after" }

        assertEquals("after", value)
        assertEquals(2, calls)
    }

    @Test
    fun previewIsRecomputedForANullToMessageTransition() {
        val projection = ConversationSummaryProjection()
        val message = AgentMessageUi(id = "a1", content = "answer", createdAt = 1L)
        var calls = 0

        assertEquals("empty", projection.preview("c1", null) { calls++; "empty" })
        assertEquals("answer", projection.preview("c1", message) { calls++; "answer" })
        // 消息从有到无同样要重算，否则会一直显示上一条已删消息的预览。
        assertEquals("empty again", projection.preview("c1", null) { calls++; "empty again" })
        assertEquals(3, calls)
    }

    @Test
    fun placeholderPreviewIsNeverCachedSoSnapshotReloadStaysVisible() {
        val projection = ConversationSummaryProjection()
        var snapshot = "占位一"

        assertEquals("占位一", projection.preview("c1", null) { snapshot })
        snapshot = "占位二"
        // 占位快照变化必须立刻反映到列表，不能因为缓存而停留在旧文案。
        assertEquals("占位二", projection.preview("c1", null) { snapshot })
        assertEquals(0, projection.cachedPreviewCount())
    }

    @Test
    fun timeLabelIsComputedOnceForIdenticalInputs() {
        val projection = ConversationSummaryProjection()
        var calls = 0

        val first = projection.timeLabel("c1", updatedAt = 100L, isStreaming = false, stateKey = "2026-12-08") {
            calls++
            "09:05"
        }
        val second = projection.timeLabel("c1", updatedAt = 100L, isStreaming = false, stateKey = "2026-12-08") {
            calls++
            "later"
        }

        assertEquals("09:05", first)
        assertEquals("09:05", second)
        assertEquals(1, calls)
    }

    @Test
    fun timeLabelIsRecomputedWhenTheDayChanges() {
        val projection = ConversationSummaryProjection()
        var calls = 0

        projection.timeLabel("c1", updatedAt = 100L, isStreaming = false, stateKey = "2026-12-08") {
            calls++
            "今天 09:05"
        }
        val value = projection.timeLabel("c1", updatedAt = 100L, isStreaming = false, stateKey = "2026-12-09") {
            calls++
            "昨天 09:05"
        }

        assertEquals("昨天 09:05", value)
        assertEquals(2, calls)
    }

    @Test
    fun timeLabelIsRecomputedWhenTheClockFormatOrLocaleChanges() {
        val projection = ConversationSummaryProjection()

        assertEquals(
            "09:05",
            projection.timeLabel("c1", updatedAt = 100L, isStreaming = false, stateKey = "d|true|zh") { "09:05" },
        )
        // 用户改成 12 小时制：标签必须跟着变，不能停在旧格式。
        assertEquals(
            "上午 9:05",
            projection.timeLabel("c1", updatedAt = 100L, isStreaming = false, stateKey = "d|false|zh") { "上午 9:05" },
        )
        // 切换系统语言同样要重算。
        assertEquals(
            "9:05 AM",
            projection.timeLabel("c1", updatedAt = 100L, isStreaming = false, stateKey = "d|false|en") { "9:05 AM" },
        )
    }

    @Test
    fun timeLabelIsRecomputedWhenStreamingStateChanges() {
        val projection = ConversationSummaryProjection()

        assertEquals(
            "刚刚",
            projection.timeLabel("c1", updatedAt = 100L, isStreaming = true, stateKey = "d") { "刚刚" },
        )
        assertEquals(
            "09:05",
            projection.timeLabel("c1", updatedAt = 100L, isStreaming = false, stateKey = "d") { "09:05" },
        )
    }

    @Test
    fun retainOnlyDropsEntriesForDeletedConversations() {
        val projection = ConversationSummaryProjection()
        val message = AgentMessageUi(id = "a1", content = "answer", createdAt = 1L)
        projection.preview("c1", message) { "one" }
        projection.preview("c2", message) { "two" }
        projection.timeLabel("c1", 1L, false, "d") { "a" }
        projection.timeLabel("c2", 1L, false, "d") { "b" }

        projection.retainOnly(listOf("c1"))

        assertEquals(1, projection.cachedPreviewCount())
        assertEquals(1, projection.cachedTimeLabelCount())
        // 保留下来的条目仍然命中缓存，不会因为整理而重算。
        var recomputed = false
        assertEquals("one", projection.preview("c1", message) { recomputed = true; "again" })
        assertTrue(!recomputed)
    }
}
