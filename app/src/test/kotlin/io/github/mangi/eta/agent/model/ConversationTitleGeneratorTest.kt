package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentRunController
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationTitleGeneratorTest {
    private val config = AgentModelClient.ModelConfig(
        baseUrl = "https://example.invalid/v1",
        apiKey = "test-key",
        model = "test-model",
        systemPrompt = "",
    )

    @Test
    fun sanitizeTitleStripsPrefixesQuotesAndTrailingPunctuation() {
        assertEquals("排查麦克风无声", ConversationTitleGenerator.sanitizeTitle("标题：排查麦克风无声。"))
        assertEquals("Fix MCP OAuth", ConversationTitleGenerator.sanitizeTitle("**Title: \"Fix MCP OAuth\"**"))
        assertEquals("上下文压缩", ConversationTitleGenerator.sanitizeTitle("「上下文压缩」"))
        assertEquals("深度透视", ConversationTitleGenerator.sanitizeTitle("# 深度透视"))
    }

    @Test
    fun sanitizeTitleRejectsEmptyPlaceholders() {
        assertNull(ConversationTitleGenerator.sanitizeTitle(""))
        assertNull(ConversationTitleGenerator.sanitizeTitle("   \n\t"))
        assertNull(ConversationTitleGenerator.sanitizeTitle("null"))
        assertNull(ConversationTitleGenerator.sanitizeTitle("**"))
    }

    @Test
    fun sanitizeTitleTakesOnlyTheFirstNonEmptyLine() {
        assertEquals("终端配色", ConversationTitleGenerator.sanitizeTitle("终端配色\n这是多余的第二行"))
    }

    @Test
    fun sanitizeTitleTruncatesWithoutSplittingSurrogatePairs() {
        val text = "a".repeat(39) + "\uD83D\uDE00" + "tail"
        val title = ConversationTitleGenerator.sanitizeTitle(text)
        // 第 40 个字符正好是高代理项：宁可少一个字符，也不能把 emoji 劈成半个。
        assertEquals(39, title?.length)
        val last = title!!.last()
        assertTrue("单个高代理项会把 emoji 劈成乱码", !Character.isHighSurrogate(last))
    }

    @Test
    fun buildUserInputSnippetKeepsBothSidesAndDropsFileReferenceHeader() {
        val prompt = AgentFileReferencePromptCodec.format(
            request = "帮我看看这个崩溃日志",
            references = listOf(
                AgentFileReference(
                    displayName = "crash.log",
                    absolutePath = "/sdcard/crash.log",
                    kind = AgentFileReferenceKind.File,
                ),
            ),
        )
        val snippet = ConversationTitleGenerator.buildUserInputSnippet(prompt, "这是空指针异常")
        requireNotNull(snippet)
        assertTrue(snippet.contains("帮我看看这个崩溃日志"))
        assertTrue(snippet.contains("这是空指针异常"))
        assertTrue(snippet.contains("<conversation_turn>"))
        assertTrue("文件清单不该进入标题请求", !snippet.contains("crash.log"))
    }

    @Test
    fun buildUserInputSnippetReturnsNullForEmptyTurn() {
        assertNull(ConversationTitleGenerator.buildUserInputSnippet("   ", "\n"))
    }

    @Test
    fun generateReturnsSanitizedTitleFromProvider() = runBlocking {
        val generator = ConversationTitleGenerator(
            loadConfig = { config },
            providerFor = { FakeProvider(content = "标题：修复 MCP 授权失败。") },
        )
        assertEquals("修复 MCP 授权失败", generator.generate("授权失败了", "先看回调地址"))
    }

    @Test
    fun generateSkipsWhenProviderStopsForToolUse() = runBlocking {
        val generator = ConversationTitleGenerator(
            loadConfig = { config },
            providerFor = { FakeProvider(content = "我调用工具看看", finishReason = "tool_calls") },
        )
        assertNull(generator.generate("授权失败了", "先看回调地址"))
    }

    @Test
    fun generateReturnsNullWhenConfigUnavailable() = runBlocking {
        val generator = ConversationTitleGenerator(
            loadConfig = { null },
            providerFor = { FakeProvider(content = "不该被调用") },
        )
        assertNull(generator.generate("授权失败了", "先看回调地址"))
    }

    @Test
    fun generateSwallowsProviderFailure() = runBlocking {
        val generator = ConversationTitleGenerator(
            loadConfig = { config },
            providerFor = { FakeProvider(content = null, throwIt = true) },
        )
        assertNull(generator.generate("授权失败了", "先看回调地址"))
    }

    @Test
    fun generateGivesUpOnTimeoutWithoutThrowing() = runBlocking {
        val generator = ConversationTitleGenerator(
            loadConfig = { config },
            providerFor = {
                object : AgentProviderClient {
                    override val id: String = "slow"
                    override val capabilities = ProviderCapabilities(
                        endpoint = EndpointKind.CHAT_COMPLETIONS,
                        streamingText = true,
                        streamingToolCalls = false,
                        imageInput = false,
                        toolResultImages = false,
                        strictTools = false,
                        parallelToolCalls = false,
                    )

                    override fun complete(
                        request: ProviderRequest,
                        runController: AgentRunController,
                        onEvent: (ProviderEvent) -> Unit,
                    ): ProviderResponse {
                        Thread.sleep(400)
                        return ProviderResponse(JSONObject().put("content", "迟到的标题"))
                    }
                }
            },
            timeoutMs = 80,
        )
        assertNull(generator.generate("授权失败了", "先看回调地址"))
    }

    private class FakeProvider(
        private val content: String?,
        private val finishReason: String = "stop",
        private val throwIt: Boolean = false,
    ) : AgentProviderClient {
        override val id: String = "fake"
        override val capabilities = ProviderCapabilities(
            endpoint = EndpointKind.CHAT_COMPLETIONS,
            streamingText = true,
            streamingToolCalls = false,
            imageInput = false,
            toolResultImages = false,
            strictTools = false,
            parallelToolCalls = false,
        )

        override fun complete(
            request: ProviderRequest,
            runController: AgentRunController,
            onEvent: (ProviderEvent) -> Unit,
        ): ProviderResponse {
            if (throwIt) throw IllegalStateException("provider exploded")
            return ProviderResponse(
                JSONObject()
                    .put("role", "assistant")
                    .put("content", content ?: "")
                    .put("finish_reason", finishReason),
            )
        }
    }
}
