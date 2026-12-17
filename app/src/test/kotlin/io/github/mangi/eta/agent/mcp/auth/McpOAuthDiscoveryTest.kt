package io.github.mangi.eta.agent.mcp.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * McpOAuthDiscovery 的纯 JVM 测试：不依赖 Android，也不使用 Robolectric。
 *
 * 覆盖三块行为：`WWW-Authenticate` 的 Bearer 挑战解析、RFC 9728 / RFC 8414
 * 元数据的字段校验（含 URL 安全策略），以及 [McpOAuthDiscovery.resolve] 的合并规则。
 */
class McpOAuthDiscoveryTest {

    // ------------------------------------------------------------------
    // WWW-Authenticate 挑战
    // ------------------------------------------------------------------

    @Test
    fun parsesQuotedBearerChallenge() {
        val challenge = McpOAuthDiscovery.parseWwwAuthenticate(
            "Bearer resource_metadata=\"https://mcp.example.com/.well-known/oauth-protected-resource\", " +
                "scope=\"mcp read\"",
        ) ?: error("带引号的 Bearer 挑战应被解析")

        assertEquals(
            "https://mcp.example.com/.well-known/oauth-protected-resource",
            challenge.resourceMetadataUrl,
        )
        assertEquals("mcp read", challenge.scope)
        assertNull(challenge.error)
        assertNull(challenge.errorDescription)
    }

    @Test
    fun parsesUnquotedValuesAndCaseInsensitiveScheme() {
        val lowerCase = McpOAuthDiscovery.parseWwwAuthenticate(
            "bearer resource_metadata=https://mcp.example.com/.well-known/oauth-protected-resource, scope=mcp",
        ) ?: error("小写 scheme 也应被接受")
        assertEquals(
            "https://mcp.example.com/.well-known/oauth-protected-resource",
            lowerCase.resourceMetadataUrl,
        )
        assertEquals("mcp", lowerCase.scope)

        val upperCase = McpOAuthDiscovery.parseWwwAuthenticate(
            "BEARER error=invalid_token,error_description=expired",
        ) ?: error("大写 scheme 也应被接受")
        assertEquals("invalid_token", upperCase.error)
        assertEquals("expired", upperCase.errorDescription)
        assertNull(upperCase.resourceMetadataUrl)

        // 逗号后不带空格、等号两侧带空格，都要能解析
        val sloppy = McpOAuthDiscovery.parseWwwAuthenticate(
            "Bearer realm = mcp , resource_metadata = https://x.example.com/prm",
        ) ?: error("宽松格式也应被解析")
        assertEquals("https://x.example.com/prm", sloppy.resourceMetadataUrl)
    }

    @Test
    fun keepsCommasAndEscapedQuotesInsideQuotedValues() {
        val challenge = McpOAuthDiscovery.parseWwwAuthenticate(
            "Bearer error=\"invalid_token\", " +
                "error_description=\"bad \\\"token\\\" here, please re-auth\", " +
                "scope=\"mcp read, notes:write\"",
        ) ?: error("带逗号与转义引号的挑战应被解析")

        assertEquals("invalid_token", challenge.error)
        assertEquals("bad \"token\" here, please re-auth", challenge.errorDescription)
        assertEquals("mcp read, notes:write", challenge.scope)
    }

    @Test
    fun returnsNullForMissingOrNonBearerChallenges() {
        assertNull(McpOAuthDiscovery.parseWwwAuthenticate(null))
        assertNull(McpOAuthDiscovery.parseWwwAuthenticate(""))
        assertNull(McpOAuthDiscovery.parseWwwAuthenticate("   "))
        assertNull(McpOAuthDiscovery.parseWwwAuthenticate("Basic realm=\"mcp\""))
        assertNull(McpOAuthDiscovery.parseWwwAuthenticate("Digest realm=\"mcp\", nonce=\"abc\""))
        assertNull(McpOAuthDiscovery.parseWwwAuthenticate("BearerToken abc"))
    }

    @Test
    fun returnsChallengeForBareBearerScheme() {
        // 裸 Bearer（没有任何参数）仍然是"需要令牌"的合法挑战，只是没有发现提示
        val challenge = McpOAuthDiscovery.parseWwwAuthenticate("Bearer")
            ?: error("裸 Bearer 应返回挑战对象")
        assertNull(challenge.resourceMetadataUrl)
        assertNull(challenge.scope)
        assertNull(challenge.error)

        val trailingSpace = McpOAuthDiscovery.parseWwwAuthenticate("Bearer   ")
            ?: error("带尾随空白的 Bearer 应返回挑战对象")
        assertNull(trailingSpace.resourceMetadataUrl)
    }

    // ------------------------------------------------------------------
    // RFC 9728 protected resource metadata
    // ------------------------------------------------------------------

    @Test
    fun parsesCompleteProtectedResourceMetadata() {
        val metadata = McpOAuthDiscovery.parseProtectedResourceMetadata(
            """
            {
              "resource": "https://mcp.example.com/team/mcp",
              "authorization_servers": [
                "https://auth.example.com",
                "http://insecure.example.com",
                "https://auth.example.com"
              ],
              "scopes_supported": ["mcp:read", " mcp:write ", ""]
            }
            """.trimIndent(),
        )

        assertEquals("https://mcp.example.com/team/mcp", metadata.resource)
        // 非 https 且非 loopback 的 issuer 被丢弃，重复项去重
        assertEquals(listOf("https://auth.example.com"), metadata.authorizationServers)
        assertEquals(listOf("mcp:read", "mcp:write"), metadata.scopesSupported)
    }

    @Test
    fun rejectsProtectedResourceMetadataWithoutUsableAuthorizationServer() {
        // 缺 authorization_servers
        assertMcpOAuthError(McpOAuthErrorCodes.INVALID_METADATA) {
            McpOAuthDiscovery.parseProtectedResourceMetadata(
                """{"resource":"https://mcp.example.com/mcp"}""",
            )
        }
        // 空数组
        assertMcpOAuthError(McpOAuthErrorCodes.INVALID_METADATA) {
            McpOAuthDiscovery.parseProtectedResourceMetadata(
                """{"resource":"https://mcp.example.com/mcp","authorization_servers":[]}""",
            )
        }
        // 只有不可用的 issuer
        assertMcpOAuthError(McpOAuthErrorCodes.INVALID_METADATA) {
            McpOAuthDiscovery.parseProtectedResourceMetadata(
                """{"resource":"https://mcp.example.com/mcp","authorization_servers":["http://auth.example.com"]}""",
            )
        }
    }

    @Test
    fun rejectsProtectedResourceMetadataWithoutValidResource() {
        // 缺 resource
        assertMcpOAuthError(McpOAuthErrorCodes.INVALID_METADATA) {
            McpOAuthDiscovery.parseProtectedResourceMetadata(
                """{"authorization_servers":["https://auth.example.com"]}""",
            )
        }
        // 空白 resource
        assertMcpOAuthError(McpOAuthErrorCodes.INVALID_METADATA) {
            McpOAuthDiscovery.parseProtectedResourceMetadata(
                """{"resource":"   ","authorization_servers":["https://auth.example.com"]}""",
            )
        }
        // 非 https 且非 loopback 的 resource 同样按无效处理
        assertMcpOAuthError(McpOAuthErrorCodes.INVALID_METADATA) {
            McpOAuthDiscovery.parseProtectedResourceMetadata(
                """{"resource":"http://mcp.example.com/mcp","authorization_servers":["https://auth.example.com"]}""",
            )
        }
    }

    @Test
    fun rejectsMalformedAndOversizedMetadataDocuments() {
        assertMcpOAuthError(McpOAuthErrorCodes.DISCOVERY_FAILED) {
            McpOAuthDiscovery.parseProtectedResourceMetadata("not json")
        }
        assertMcpOAuthError(McpOAuthErrorCodes.DISCOVERY_FAILED) {
            McpOAuthDiscovery.parseProtectedResourceMetadata("   ")
        }
        val oversized = """{"resource":"https://mcp.example.com/mcp",""" +
            """"authorization_servers":["https://auth.example.com"],""" +
            """"padding":"${"a".repeat(McpOAuthConstants.MAX_TOKEN_LENGTH)}"}"""
        assertMcpOAuthError(McpOAuthErrorCodes.INVALID_METADATA) {
            McpOAuthDiscovery.parseProtectedResourceMetadata(oversized)
        }
    }

    // ------------------------------------------------------------------
    // RFC 8414 authorization server metadata
    // ------------------------------------------------------------------

    @Test
    fun parsesCompleteAuthorizationServerMetadata() {
        val metadata = McpOAuthDiscovery.parseAuthorizationServerMetadata(
            json = """
                {
                  "issuer": "https://auth.example.com",
                  "authorization_endpoint": "https://auth.example.com/oauth/authorize",
                  "token_endpoint": "https://auth.example.com/oauth/token",
                  "registration_endpoint": "https://auth.example.com/oauth/register",
                  "revocation_endpoint": "https://auth.example.com/oauth/revoke",
                  "token_endpoint_auth_methods_supported": ["client_secret_basic", "none"],
                  "authorization_response_iss_parameter_supported": true,
                  "scopes_supported": ["mcp:read", "mcp:write"]
                }
            """.trimIndent(),
            fallbackIssuer = "https://ignored.example.com",
        )

        // resource 由 resolve 填充，直接解析时为空
        assertEquals("", metadata.resource)
        assertEquals("https://auth.example.com", metadata.issuer)
        assertEquals("https://auth.example.com/oauth/authorize", metadata.authorizationEndpoint)
        assertEquals("https://auth.example.com/oauth/token", metadata.tokenEndpoint)
        assertEquals("https://auth.example.com/oauth/register", metadata.registrationEndpoint)
        assertEquals("https://auth.example.com/oauth/revoke", metadata.revocationEndpoint)
        assertEquals(listOf("client_secret_basic", "none"), metadata.tokenEndpointAuthMethods)
        assertTrue(metadata.issParameterSupported)
        assertEquals("mcp:read", metadata.defaultScope)
    }

    @Test
    fun defaultsMissingAuthorizationServerOptionalFields() {
        val metadata = McpOAuthDiscovery.parseAuthorizationServerMetadata(
            json = """
                {
                  "issuer": "https://auth.example.com",
                  "authorization_endpoint": "https://auth.example.com/authorize",
                  "token_endpoint": "https://auth.example.com/token"
                }
            """.trimIndent(),
            fallbackIssuer = "",
        )

        assertEquals(listOf("none"), metadata.tokenEndpointAuthMethods)
        assertFalse(metadata.issParameterSupported)
        assertEquals("", metadata.defaultScope)
        assertNull(metadata.registrationEndpoint)
        assertNull(metadata.revocationEndpoint)

        // 显式空数组与空白 scope 项同样退化为默认值
        val empty = McpOAuthDiscovery.parseAuthorizationServerMetadata(
            json = """
                {
                  "issuer": "https://auth.example.com",
                  "authorization_endpoint": "https://auth.example.com/authorize",
                  "token_endpoint": "https://auth.example.com/token",
                  "token_endpoint_auth_methods_supported": [],
                  "scopes_supported": ["  "]
                }
            """.trimIndent(),
            fallbackIssuer = "",
        )
        assertEquals(listOf("none"), empty.tokenEndpointAuthMethods)
        assertEquals("", empty.defaultScope)
    }

    @Test
    fun rejectsAuthorizationServerMetadataWithoutRequiredEndpoints() {
        // 缺 token_endpoint
        assertMcpOAuthError(McpOAuthErrorCodes.INVALID_METADATA) {
            McpOAuthDiscovery.parseAuthorizationServerMetadata(
                json = """{"issuer":"https://auth.example.com","authorization_endpoint":"https://auth.example.com/authorize"}""",
                fallbackIssuer = "",
            )
        }
        // 缺 authorization_endpoint
        assertMcpOAuthError(McpOAuthErrorCodes.INVALID_METADATA) {
            McpOAuthDiscovery.parseAuthorizationServerMetadata(
                json = """{"issuer":"https://auth.example.com","token_endpoint":"https://auth.example.com/token"}""",
                fallbackIssuer = "",
            )
        }
        // 缺 issuer 且没有可用的 fallback
        assertMcpOAuthError(McpOAuthErrorCodes.INVALID_METADATA) {
            McpOAuthDiscovery.parseAuthorizationServerMetadata(
                json = """{"authorization_endpoint":"https://auth.example.com/authorize","token_endpoint":"https://auth.example.com/token"}""",
                fallbackIssuer = "",
            )
        }
        // 非 JSON 文档
        assertMcpOAuthError(McpOAuthErrorCodes.DISCOVERY_FAILED) {
            McpOAuthDiscovery.parseAuthorizationServerMetadata("<html>404</html>", "")
        }
    }

    @Test
    fun fallsBackToSuppliedIssuerWhenMetadataOmitsIt() {
        // 缺 issuer，但调用方知道自己查的是哪个 issuer
        val metadata = McpOAuthDiscovery.parseAuthorizationServerMetadata(
            json = """{"authorization_endpoint":"https://auth.example.com/authorize","token_endpoint":"https://auth.example.com/token"}""",
            fallbackIssuer = " https://auth.example.com ",
        )
        assertEquals("https://auth.example.com", metadata.issuer)

        // issuer 存在但不是合法 URL 时同样回退
        val invalidDeclared = McpOAuthDiscovery.parseAuthorizationServerMetadata(
            json = """{"issuer":"not-a-url","authorization_endpoint":"https://auth.example.com/authorize","token_endpoint":"https://auth.example.com/token"}""",
            fallbackIssuer = "https://auth.example.com",
        )
        assertEquals("https://auth.example.com", invalidDeclared.issuer)
    }

    @Test
    fun acceptsLoopbackHttpEndpointsAndRejectsPlainHttpEndpoints() {
        // loopback 三种形式都允许 http
        val loopback = McpOAuthDiscovery.parseAuthorizationServerMetadata(
            json = """
                {
                  "issuer": "https://auth.example.com",
                  "authorization_endpoint": "http://127.0.0.1:1234/authorize",
                  "token_endpoint": "http://127.0.0.1:1234/token",
                  "registration_endpoint": "http://localhost:1234/register",
                  "revocation_endpoint": "http://[::1]:1234/revoke"
                }
            """.trimIndent(),
            fallbackIssuer = "",
        )
        assertEquals("http://127.0.0.1:1234/token", loopback.tokenEndpoint)
        assertEquals("http://localhost:1234/register", loopback.registrationEndpoint)
        assertEquals("http://[::1]:1234/revoke", loopback.revocationEndpoint)

        // 非 loopback 的 http 必填端点直接判无效
        assertMcpOAuthError(McpOAuthErrorCodes.INVALID_METADATA) {
            McpOAuthDiscovery.parseAuthorizationServerMetadata(
                json = """
                    {
                      "issuer": "https://auth.example.com",
                      "authorization_endpoint": "https://auth.example.com/authorize",
                      "token_endpoint": "http://auth.example.com/token"
                    }
                """.trimIndent(),
                fallbackIssuer = "",
            )
        }

        // 可选的注册端点不合法时被丢弃（动态注册退化为不支持），不影响主流程
        val droppedOptional = McpOAuthDiscovery.parseAuthorizationServerMetadata(
            json = """
                {
                  "issuer": "https://auth.example.com",
                  "authorization_endpoint": "https://auth.example.com/authorize",
                  "token_endpoint": "https://auth.example.com/token",
                  "registration_endpoint": "http://auth.example.com/register"
                }
            """.trimIndent(),
            fallbackIssuer = "",
        )
        assertNull(droppedOptional.registrationEndpoint)
        assertEquals("https://auth.example.com/token", droppedOptional.tokenEndpoint)
    }

    // ------------------------------------------------------------------
    // resolve：合并成最终 metadata
    // ------------------------------------------------------------------

    @Test
    fun resolveMergesProtectedResourceResourceAndIssuer() {
        val metadata = McpOAuthDiscovery.resolve(
            resourceUrl = "https://mcp.example.com/mcp",
            challengeHeader = "Bearer resource_metadata=\"https://mcp.example.com/.well-known/oauth-protected-resource/team/mcp\"",
            protectedResourceJson = """
                {
                  "resource": "https://mcp.example.com/team/mcp",
                  "authorization_servers": ["https://auth.example.com"]
                }
            """.trimIndent(),
            authorizationServerJson = authorizationServerJson(
                extraFields = "\"token_endpoint_auth_methods_supported\":[\"client_secret_post\"]," +
                    "\"authorization_response_iss_parameter_supported\":true," +
                    "\"scopes_supported\":[\"mcp:read\",\"mcp:write\"]",
            ),
        )

        // resource 优先用 protected resource metadata 里的值
        assertEquals("https://mcp.example.com/team/mcp", metadata.resource)
        assertEquals("https://auth.example.com", metadata.issuer)
        assertEquals("https://auth.example.com/authorize", metadata.authorizationEndpoint)
        assertEquals("https://auth.example.com/token", metadata.tokenEndpoint)
        assertEquals(listOf("client_secret_post"), metadata.tokenEndpointAuthMethods)
        assertTrue(metadata.issParameterSupported)
        assertEquals("mcp:read", metadata.defaultScope)
    }

    @Test
    fun resolveFallsBackToCanonicalResourceUrl() {
        val metadata = McpOAuthDiscovery.resolve(
            resourceUrl = " https://mcp.example.com/mcp#fragment ",
            challengeHeader = null,
            protectedResourceJson = null,
            authorizationServerJson = authorizationServerJson(),
        )
        // 去空白、去 fragment
        assertEquals("https://mcp.example.com/mcp", metadata.resource)
        assertEquals("https://auth.example.com", metadata.issuer)
    }

    @Test
    fun resolvePrefersChallengeScopeThenMetadataThenFallbackScope() {
        val withScopes = authorizationServerJson(
            extraFields = "\"scopes_supported\":[\"meta:read\"]",
        )

        // 挑战里的 scope 最贴近本次请求
        val fromChallenge = McpOAuthDiscovery.resolve(
            resourceUrl = "https://mcp.example.com/mcp",
            challengeHeader = "Bearer error=\"insufficient_scope\", scope=\"challenge:read\"",
            protectedResourceJson = null,
            authorizationServerJson = withScopes,
            fallbackScope = "fallback:read",
        )
        assertEquals("challenge:read", fromChallenge.defaultScope)

        // 没有挑战时用 authorization server 的首个 scopes_supported
        val fromMetadata = McpOAuthDiscovery.resolve(
            resourceUrl = "https://mcp.example.com/mcp",
            challengeHeader = null,
            protectedResourceJson = null,
            authorizationServerJson = withScopes,
            fallbackScope = "fallback:read",
        )
        assertEquals("meta:read", fromMetadata.defaultScope)

        // 两者都没有才用调用方给的 fallbackScope（并去空白）
        val fromFallback = McpOAuthDiscovery.resolve(
            resourceUrl = "https://mcp.example.com/mcp",
            challengeHeader = null,
            protectedResourceJson = null,
            authorizationServerJson = authorizationServerJson(),
            fallbackScope = " fallback:read ",
        )
        assertEquals("fallback:read", fromFallback.defaultScope)
    }

    @Test
    fun resolveRequiresAuthorizationServerDocument() {
        assertMcpOAuthError(McpOAuthErrorCodes.DISCOVERY_FAILED) {
            McpOAuthDiscovery.resolve(
                resourceUrl = "https://mcp.example.com/mcp",
                challengeHeader = null,
                protectedResourceJson = null,
                authorizationServerJson = null,
            )
        }
        assertMcpOAuthError(McpOAuthErrorCodes.DISCOVERY_FAILED) {
            McpOAuthDiscovery.resolve(
                resourceUrl = "https://mcp.example.com/mcp",
                challengeHeader = null,
                protectedResourceJson = null,
                authorizationServerJson = "   ",
            )
        }
    }

    @Test
    fun resolveRejectsBlankResourceIdentifierAndIgnoresNonBearerChallenge() {
        assertMcpOAuthError(McpOAuthErrorCodes.DISCOVERY_FAILED) {
            McpOAuthDiscovery.resolve(
                resourceUrl = "   ",
                challengeHeader = null,
                protectedResourceJson = null,
                authorizationServerJson = authorizationServerJson(),
            )
        }

        // 非 Bearer 挑战不参与合并，也不报错
        val metadata = McpOAuthDiscovery.resolve(
            resourceUrl = "https://mcp.example.com/mcp",
            challengeHeader = "Basic realm=\"mcp\"",
            protectedResourceJson = null,
            authorizationServerJson = authorizationServerJson(),
        )
        assertEquals("https://mcp.example.com/mcp", metadata.resource)
        assertEquals("", metadata.defaultScope)
    }

    // ------------------------------------------------------------------
    // 测试辅助
    // ------------------------------------------------------------------

    /**
     * 构造一份最小的 RFC 8414 文档；issuer 传 null 可模拟"服务端没写 issuer"。
     */
    private fun authorizationServerJson(
        issuer: String? = "https://auth.example.com",
        authorizationEndpoint: String = "https://auth.example.com/authorize",
        tokenEndpoint: String = "https://auth.example.com/token",
        extraFields: String = "",
    ): String = buildString {
        append('{')
        if (issuer != null) {
            append("\"issuer\":\"").append(issuer).append("\",")
        }
        append("\"authorization_endpoint\":\"").append(authorizationEndpoint).append("\",")
        append("\"token_endpoint\":\"").append(tokenEndpoint).append('"')
        if (extraFields.isNotEmpty()) {
            append(',').append(extraFields)
        }
        append('}')
    }

    private fun assertMcpOAuthError(expectedCode: String, block: () -> Unit) {
        try {
            block()
            fail("期望抛出 McpOAuthException，code=$expectedCode")
        } catch (failure: McpOAuthException) {
            assertEquals(expectedCode, failure.code)
        }
    }
}
