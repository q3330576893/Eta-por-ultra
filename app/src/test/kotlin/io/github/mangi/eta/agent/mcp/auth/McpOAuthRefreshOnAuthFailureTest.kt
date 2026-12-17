package io.github.mangi.eta.agent.mcp.auth

import io.github.mangi.eta.agent.mcp.McpAuthRetry
import io.github.mangi.eta.agent.mcp.McpFailureKind
import io.github.mangi.eta.agent.mcp.McpHttpStatusException
import io.github.mangi.eta.agent.mcp.classifyFailure
import io.github.mangi.eta.data.model.McpAuthorizationType
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.data.repository.McpDiscoverySource
import io.github.mangi.eta.data.repository.McpServerRepository
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 认证失败自动续期：只覆盖「HTTP 401 → 强制刷新一次 → 用新令牌重试一次」这条决策链。
 *
 * 纯 JVM（不启动 Robolectric、不发真实网络、不碰磁盘）：替身注入点是 [OAuthRefresher]
 * 与 [McpOAuthTokenRefresh] 的构造参数，被测对象本身不含 Android 依赖。
 *
 * 覆盖：
 * 1. 非 OAUTH 服务器不触发刷新；
 * 2. OAUTH 但没有 refresh_token 时 [McpOAuthTokenRefresh.refresh] 返回 false；
 * 3. 刷新成功后调用方改用新令牌重试，且只重试一次；
 * 4. 刷新失败时保留原始 AUTHENTICATION 失败实例与提示文案；
 * 5. `force` 参数确实是唯一的「是否过期」开关（同一份实现，两条入口）。
 */
class McpOAuthRefreshOnAuthFailureTest {

    private val oauthServer = McpServerSetting(
        id = "server-oauth",
        name = "OAuth Fixture",
        url = "https://mcp.example.test/mcp",
        authorizationType = McpAuthorizationType.OAUTH,
    )

    private val bearerServer = oauthServer.copy(authorizationType = McpAuthorizationType.BEARER)

    private fun source(server: McpServerSetting, bearerToken: String?) = McpDiscoverySource(
        server = server,
        bearerToken = bearerToken,
        identity = McpServerRepository.discoveryIdentity(server, bearerToken),
    )

    private fun refresherOf(block: suspend (McpServerSetting) -> Boolean) = object : OAuthRefresher {
        override suspend fun refreshNow(server: McpServerSetting): Boolean = block(server)
    }

    private fun unauthorized() = McpHttpStatusException(code = 401, safeMessage = "Unauthorized")

    private fun tokenRefresh(
        loadCredential: (String) -> McpOAuthCredential?,
        saveCredential: (String, McpOAuthCredential) -> Unit = { _, _ -> },
        exchange: suspend (String, OAuthServerMetadata, OAuthClientRegistration) -> TokenSet = { _, _, _ ->
            error("本用例不应访问令牌端点")
        },
        publishRuntime: suspend (McpServerSetting, TokenSet) -> Unit = { _, _ -> },
        nowEpochSeconds: () -> Long = { NOW },
    ) = McpOAuthTokenRefresh(loadCredential, saveCredential, exchange, publishRuntime, nowEpochSeconds)

    private suspend fun failureOf(block: suspend () -> Unit): Throwable? = try {
        block()
        null
    } catch (failure: Throwable) {
        failure
    }

    @Test
    fun nonOAuthServerNeverTriggersRefresh() {
        runBlocking {
            val refreshCalls = AtomicInteger()
            val failure = unauthorized()
            val thrown = failureOf {
                McpAuthRetry(refresherOf {
                    refreshCalls.incrementAndGet()
                    true
                }).run<Unit>(
                    source = source(bearerServer, "static-token"),
                    reload = { error("非 OAUTH 服务器不应重新读取连接源") },
                ) { throw failure }
            }

            assertSame(failure, thrown)
            assertEquals(0, refreshCalls.get())
            assertEquals(McpFailureKind.AUTHENTICATION, classifyFailure(thrown!!))
        }
    }

    @Test
    fun oauthServerWithoutRefreshTokenRefusesToRefresh() {
        runBlocking {
            val exchanges = AtomicInteger()
            val refresh = tokenRefresh(
                loadCredential = { McpOAuthCredential(accessToken = "stale-token", refreshToken = "") },
                saveCredential = { _, _ -> error("没有 refresh_token 时不应写凭据") },
                exchange = { _, _, _ ->
                    exchanges.incrementAndGet()
                    TokenSet(accessToken = "unused")
                },
                publishRuntime = { _, _ -> error("没有 refresh_token 时不应镜像回运行时") },
            )

            assertFalse(refresh.refresh(oauthServer, force = true))
            assertEquals(0, exchanges.get())
        }
    }

    @Test
    fun staticBearerServerRefusesToRefreshEvenWithAStoredRefreshToken() {
        runBlocking {
            val exchanges = AtomicInteger()
            val refresh = tokenRefresh(
                loadCredential = { McpOAuthCredential(accessToken = "stale-token", refreshToken = "refresh-token") },
                exchange = { _, _, _ ->
                    exchanges.incrementAndGet()
                    TokenSet(accessToken = "unused")
                },
            )

            assertFalse(refresh.refresh(bearerServer, force = true))
            assertEquals(0, exchanges.get())
        }
    }

    @Test
    fun successfulRefreshRetriesOnceWithTheFreshToken() {
        runBlocking {
            var stored = McpOAuthCredential(
                accessToken = "stale-token",
                refreshToken = "refresh-token",
                expiresAtEpochSeconds = NOW + 3_600L,
            )
            val published = mutableListOf<String>()
            val refresh = tokenRefresh(
                loadCredential = { stored },
                saveCredential = { _, credential -> stored = credential },
                exchange = { _, _, _ ->
                    TokenSet(
                        accessToken = "fresh-token",
                        refreshToken = "refresh-token",
                        expiresAtEpochSeconds = NOW + 3_600L,
                    )
                },
                publishRuntime = { _, tokenSet -> published += tokenSet.accessToken },
            )
            val attempts = mutableListOf<String?>()
            val outcome = McpAuthRetry(refresherOf { refresh.refresh(it, force = true) }).run(
                source = source(oauthServer, "stale-token"),
                // 模拟调用方刷新后重新从仓库读连接源：新令牌、新 identity。
                reload = { source(oauthServer, published.last()) },
            ) { attemptSource ->
                attempts += attemptSource.bearerToken
                if (attemptSource.bearerToken != "fresh-token") throw unauthorized()
                attemptSource.identity
            }

            assertEquals(listOf("stale-token", "fresh-token"), attempts)
            assertEquals(listOf("fresh-token"), published)
            assertEquals("fresh-token", stored.accessToken)
            assertTrue(outcome.sameConnectionAs(McpServerRepository.discoveryIdentity(oauthServer, "fresh-token")))
        }
    }

    @Test
    fun failedRefreshKeepsTheOriginalAuthenticationFailure() {
        runBlocking {
            val refresh = tokenRefresh(
                loadCredential = { McpOAuthCredential(accessToken = "stale-token", refreshToken = "refresh-token") },
                saveCredential = { _, _ -> error("刷新失败时不应写凭据") },
                exchange = { _, _, _ ->
                    throw McpOAuthException(McpOAuthErrorCodes.REFRESH_FAILED, "synthetic refresh failure")
                },
                publishRuntime = { _, _ -> error("刷新失败时不应镜像回运行时") },
            )
            val failure = unauthorized()
            val attempts = AtomicInteger()
            val thrown = failureOf {
                McpAuthRetry(refresherOf { refresh.refresh(it, force = true) }).run<String>(
                    source = source(oauthServer, "stale-token"),
                    reload = { error("刷新失败时不应重新读取连接源") },
                ) {
                    attempts.incrementAndGet()
                    throw failure
                }
            }

            assertSame(failure, thrown)
            assertEquals(1, attempts.get())
            assertEquals(McpFailureKind.AUTHENTICATION, classifyFailure(thrown!!))
            // 提示文案仍是「请检查 Bearer Token」，没有被续期失败覆盖成第二种原因。
            assertTrue(thrown.message.orEmpty().contains("拒绝认证"))
        }
    }

    @Test
    fun serverErrorOnOAuthServerDoesNotTriggerRefresh() {
        runBlocking {
            val refreshCalls = AtomicInteger()
            val failure = McpHttpStatusException(code = 500, safeMessage = "Server Error")
            val thrown = failureOf {
                McpAuthRetry(refresherOf {
                    refreshCalls.incrementAndGet()
                    true
                }).run<Unit>(
                    source = source(oauthServer, "stale-token"),
                    reload = { error("非认证失败不应重新读取连接源") },
                ) { throw failure }
            }

            assertSame(failure, thrown)
            assertEquals(0, refreshCalls.get())
            assertEquals(McpFailureKind.SERVER_ERROR, classifyFailure(thrown!!))
        }
    }

    @Test
    fun expiryGateSkipsFreshCredentialsButForceRefreshStillRenews() {
        runBlocking {
            var stored = McpOAuthCredential(
                accessToken = "stale-token",
                refreshToken = "refresh-token",
                expiresAtEpochSeconds = NOW + 3_600L,
            )
            val exchanges = AtomicInteger()
            val refresh = tokenRefresh(
                loadCredential = { stored },
                saveCredential = { _, credential -> stored = credential },
                exchange = { _, _, _ ->
                    exchanges.incrementAndGet()
                    TokenSet(
                        accessToken = "fresh-token",
                        refreshToken = "refresh-token",
                        expiresAtEpochSeconds = NOW + 3_600L,
                    )
                },
            )

            // 按需刷新：没过期就一个请求都不发。
            assertFalse(refresh.refresh(oauthServer, force = false))
            assertEquals(0, exchanges.get())
            // 强制刷新：401 之后不看 expires_at，照样换新令牌。
            assertTrue(refresh.refresh(oauthServer, force = true))
            assertEquals(1, exchanges.get())
            assertEquals("fresh-token", stored.accessToken)
        }
    }

    private companion object {
        const val NOW = 1_700_000_000L
    }
}
