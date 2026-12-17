package io.github.mangi.eta.agent.mcp

import io.github.mangi.eta.agent.mcp.auth.OAuthRefresher
import io.github.mangi.eta.data.model.McpAuthorizationType
import io.github.mangi.eta.data.model.McpServerSetting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * 工具调用路径上的一次性认证自愈，与连接 / 发现路径的 [McpAuthRetry] 保持同一套语义与约束：
 *
 * - 只有失败类别是 [McpFailureKind.AUTHENTICATION]，且服务器声明
 *   `authorizationType == oauth` 才动手；静态 Bearer 与查询密钥没有 refresh_token，
 *   重试只会再吃一次 401。
 * - 动作固定为「强制刷新令牌 → 重读运行期令牌 → 重试**一次**」，没有循环。
 * - 刷新失败、读不到新令牌、重读抛异常，都以**最初那次失败**为准原样抛出：失败分类与提示
 *   文案不变，用户看到的仍是「请检查 Bearer Token」，而不是被续期失败盖掉的第二种原因。
 * - 重试自身再失败时按重试那次的分类上报；不会再有第三次调用。
 *
 * `ToolExecutor.execute` 是阻塞接口，而续期必须是 suspend，所以 [runBlocking] 在这里是唯一的
 * 同步桥，并且只在真正需要续期时才付出这个代价。依赖只有 [OAuthRefresher] 与两个 lambda，
 * 因此本类可以脱离 Android 在纯 JVM 上测试。
 */
internal class McpToolAuthRetry(private val refresher: OAuthRefresher) {

    /** 401 之后是否值得续期：认证失败 + oauth，两个条件必须同时成立。 */
    fun shouldRefresh(server: McpServerSetting, failure: Throwable): Boolean =
        failure !is CancellationException &&
            classifyFailure(failure) == McpFailureKind.AUTHENTICATION &&
            server.authorizationType == McpAuthorizationType.OAUTH

    /**
     * 先按 [bearerToken] 调用一次；只有 [shouldRefresh] 成立时才刷新、重读令牌并重试一次。
     *
     * @param reload 从运行时重新读取令牌（仓库是唯一真源）；返回空白等于「没换好」，按失败处理。
     * @param attempt 真正的工具调用，参数是本次该用的令牌；实现方负责用新令牌重建客户端。
     */
    fun <T> run(
        server: McpServerSetting,
        bearerToken: String?,
        reload: () -> String?,
        attempt: (bearerToken: String?) -> T,
    ): T = try {
        attempt(bearerToken)
    } catch (failure: Throwable) {
        if (!shouldRefresh(server, failure)) throw failure
        if (!refresh(server)) throw failure
        val refreshed = try {
            reload()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // 拿不到新令牌就等于这次自愈没成功，原始 401 才是用户该看到的原因。
            throw failure
        }
        // 空白令牌重试只会再吃一次 401，因此同样保留最初那次失败。
        if (refreshed.isNullOrBlank()) throw failure
        attempt(refreshed)
    }

    private fun refresh(server: McpServerSetting): Boolean = try {
        runBlocking { refresher.refreshNow(server) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        // 续期本身出错等同于「没续上」：不覆盖原始失败原因。
        false
    }
}
