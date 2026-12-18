package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentRunController
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Gemini Developer API 原生 `generateContent` 方言客户端。
 *
 * 与 [GeminiInteractionsProvider] 的差别只在三处：端点路径
 * （`{base}/v1beta/models/{model}:streamGenerateContent?alt=sse`）、请求体
 * （[GeminiGenerateContentRequest]）和流式读取器（[GeminiGenerateContentStream]）。
 * 认证头、用户画像头合并、超时、取消绑定和错误映射与 Interactions 完全一致，
 * 因此两个客户端可以按模型或网关逐一切换，不改变上层轮次语义。
 */
internal object GeminiGenerateContentProvider : AgentProviderClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override val id: String = "gemini_generate_content"

    // 传输层能力与 Interactions 相同；endpoint 复用 GEMINI_INTERACTIONS，
    // 避免新增枚举值破坏既有 when 分支（两者都是「Gemini 原生、非 OpenAI 形状」的协议）。
    override val capabilities = ProviderCapabilities(
        endpoint = EndpointKind.GEMINI_INTERACTIONS,
        streamingText = true,
        streamingToolCalls = true,
        imageInput = true,
        toolResultImages = false,
        strictTools = false,
        parallelToolCalls = true,
    )

    override fun complete(
        request: ProviderRequest,
        runController: AgentRunController,
        onEvent: (ProviderEvent) -> Unit,
    ): ProviderResponse {
        val config = request.effectiveConfig
        val headers = Headers.Builder()
            .apply {
                if (config.apiKey.isNotBlank()) add("x-goog-api-key", config.apiKey)
                ProviderRequestHeaders.mergeInto(this, config.baseUrl, config.customHeaders, request.sessionId)
                set("Content-Type", "application/json; charset=utf-8")
                set("Accept", "text/event-stream")
            }.build()
        val httpRequest = Request.Builder()
            .url(ProviderUrls.geminiGenerateContentUrl(config.baseUrl, config.model, stream = true))
            .headers(headers)
            .post(GeminiGenerateContentRequest.build(
                config, request.effectiveMessages, request.effectiveTools, request.purpose,
            ).toString().toRequestBody(jsonMediaType))
            .build()
        val call = AgentHttpClient.modelClient(request.purpose, request.callTimeoutMs).newCall(httpRequest)
        val binding = runController.register { call.cancel() }
        try {
            runController.throwIfCancelled()
            onEvent(ProviderEvent.RequestStarted)
            call.execute().use { response ->
                onEvent(ProviderEvent.ResponseHeaders(response.code))
                runController.throwIfCancelled()
                if (!response.isSuccessful) throw AgentModelFailure.http(
                    response.code, response.peekBody(16_384).string(), includeParameterDetails = true,
                )
                val assistant = GeminiGenerateContentStream(onEvent).read(response.body.byteStream(), runController)
                onEvent(ProviderEvent.Completed(assistant.optString("finish_reason")))
                return ProviderResponse(assistant)
            }
        } catch (failure: Throwable) {
            runController.throwIfCancelled()
            throw failure
        } finally {
            binding.close()
        }
    }
}
