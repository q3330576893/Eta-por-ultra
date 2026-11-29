package io.github.mangi.eta.data.repository

import android.content.Context
import io.github.mangi.eta.data.db.ConversationEntity
import io.github.mangi.eta.data.db.ConversationMessageEntity
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.ui.model.SystemNoticeCode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * ETA07/P2 回归：搜索必须覆盖「只装了元数据、正文还在库里」的会话。
 * ConversationSearchRepository 直接扫全库游标 + 分块正文流，
 * 这里用真实 EtaDatabase（含 storeText 分块写入）验证命中口径。
 */
@RunWith(EtaRobolectricTestRunner::class)
// These tests reset eta.db directly, so skip EtaApp's concurrent startup work on that database.
@Config(sdk = [36], application = android.app.Application::class)
class ConversationSearchRepositoryTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        EtaDatabase.closeForTests()
        context.deleteDatabase("eta.db")
    }

    @After
    fun tearDown() {
        EtaDatabase.closeForTests()
        context.deleteDatabase("eta.db")
    }

    private suspend fun seed(
        conversationId: String,
        title: String,
        messages: List<ConversationMessageEntity>,
    ) {
        val dao = EtaDatabase.get(context).conversationDao()
        dao.insertConversations(listOf(
            ConversationEntity(
                id = conversationId,
                title = title,
                thinkingEnabled = false,
                createdAt = 1_000L,
                updatedAt = 1_000L,
            ),
        ))
        dao.insertMessages(messages)
    }

    private fun message(
        id: String,
        conversationId: String,
        sortIndex: Int,
        type: String,
        content: String,
        resultSummary: String? = null,
    ) = ConversationMessageEntity(
        id = id,
        conversationId = conversationId,
        sortIndex = sortIndex,
        type = type,
        content = content,
        resultSummary = resultSummary,
    )

    @Test
    fun findsLoadedAndPartiallyLoadedConversationsByBodyText() = runBlocking {
        seed("c-loaded", "载入的会话", listOf(
            message("m1", "c-loaded", 0, "user", "悬崖上的金鱼姬就在这里"),
        ))
        seed("c-partial", "未载入的会话", listOf(
            message("m2", "c-partial", 0, "assistant", "未载入会话的正文中也藏着金鱼姬"),
        ))
        seed("c-other", "无关会话", listOf(
            message("m3", "c-other", 0, "user", "今天吃什么"),
        ))

        val matched = ConversationSearchRepository.search(context, "金鱼姬", emptyList())

        assertEquals(setOf("c-loaded", "c-partial"), matched)
    }

    @Test
    fun matchesTextAcrossChunkBoundariesInsideChunkedBody() = runBlocking {
        val head = "开头很长的正文".repeat(600)
        val tail = "，正文末尾出现了金鱼姬这个词。"
        seed("c-chunked", "分块会话", listOf(
            message("m1", "c-chunked", 0, "user", head + tail),
        ))

        val matched = ConversationSearchRepository.search(context, "金鱼姬", emptyList())

        assertTrue("分块正文跨块命中应覆盖整个会话", "c-chunked" in matched)
    }

    @Test
    fun matchesNoticeDetailColumnCaseInsensitively() = runBlocking {
        seed("c-notice", "通知会话", listOf(
            message("m1", "c-notice", 0, "system_notice", SystemNoticeCode.Interrupted.wireValue,
                resultSummary = "用户中断了运行"),
        ))

        val withCode = ConversationSearchRepository.search(
            context,
            "interrupted",
            listOf(SystemNoticeCode.Interrupted.wireValue),
        )
        val withDetail = ConversationSearchRepository.search(context, "中断了运行", emptyList())
        val caseFolded = ConversationSearchRepository.search(context, "INTERRUPTED",
            listOf(SystemNoticeCode.Interrupted.wireValue))

        assertEquals(setOf("c-notice"), withCode)
        assertEquals(setOf("c-notice"), withDetail)
        assertEquals(setOf("c-notice"), caseFolded)
    }

    @Test
    fun blankQueryReturnsEmptyWithoutTouchingDatabase() = runBlocking {
        seed("c-any", "任意会话", listOf(
            message("m1", "c-any", 0, "user", "金鱼姬"),
        ))

        assertEquals(emptySet<String>(), ConversationSearchRepository.search(context, "  ", emptyList()))
    }

    @Test
    fun missesWhenBodyDoesNotContainQuery() = runBlocking {
        seed("c-miss", "未命中会话", listOf(
            message("m1", "c-miss", 0, "assistant", "这里没有那条鱼"),
        ))

        assertEquals(emptySet<String>(), ConversationSearchRepository.search(context, "金鱼姬", emptyList()))
    }
}
