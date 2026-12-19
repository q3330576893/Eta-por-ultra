package io.github.mangi.eta.agent.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelOutputLimitsTest {

    @Test
    fun sanitizeRejectsNullAndOutOfRange() {
        assertNull(ModelOutputLimits.sanitize(null))
        assertNull(ModelOutputLimits.sanitize(0))
        assertNull(ModelOutputLimits.sanitize(-5))
        assertNull(ModelOutputLimits.sanitize(ABSOLUTE_MAX_OUTPUT_TOKENS + 1))
    }

    @Test
    fun sanitizeKeepsBoundaryValues() {
        assertEquals(ABSOLUTE_MIN_OUTPUT_TOKENS, ModelOutputLimits.sanitize(1))
        assertEquals(ABSOLUTE_MAX_OUTPUT_TOKENS, ModelOutputLimits.sanitize(ABSOLUTE_MAX_OUTPUT_TOKENS))
    }

    @Test
    fun clampTakesSmallerOfRequestAndContextWindow() {
        assertEquals(1000, ModelOutputLimits.clamp(4000, 1000))
        assertEquals(4000, ModelOutputLimits.clamp(4000, 32_000))
    }

    @Test
    fun clampIgnoresUntrustedContextWindow() {
        assertEquals(4000, ModelOutputLimits.clamp(4000, 200))
        assertEquals(4000, ModelOutputLimits.clamp(4000, null))
    }

    @Test
    fun clampReturnsNullForInvalidRequest() {
        assertNull(ModelOutputLimits.clamp(null, 32_000))
        assertNull(ModelOutputLimits.clamp(0, 32_000))
    }

    @Test
    fun resolvePrefersUserOverride() {
        val resolved = ModelOutputLimits.resolve(userOverride = 8000, catalogValue = 4000, providerDefault = 2048)
        assertEquals(8000, resolved.tokens)
        assertEquals(OutputLimitSource.USER_OVERRIDE, resolved.source)
        assertTrue(resolved.isExplicit)
    }

    @Test
    fun resolveFallsBackToCatalog() {
        val resolved = ModelOutputLimits.resolve(userOverride = null, catalogValue = 4000, providerDefault = 2048)
        assertEquals(4000, resolved.tokens)
        assertEquals(OutputLimitSource.CATALOG, resolved.source)
    }

    @Test
    fun resolveFallsBackToProviderDefault() {
        val resolved = ModelOutputLimits.resolve(userOverride = null, catalogValue = null, providerDefault = 2048)
        assertEquals(2048, resolved.tokens)
        assertEquals(OutputLimitSource.PROVIDER_DEFAULT, resolved.source)
    }

    @Test
    fun resolveReturnsNoneWhenNothingIsKnown() {
        val resolved = ModelOutputLimits.resolve(userOverride = null, catalogValue = null, providerDefault = null)
        assertNull(resolved.tokens)
        assertEquals(OutputLimitSource.NONE, resolved.source)
        assertEquals(false, resolved.isExplicit)
    }

    @Test
    fun resolveSkipsInvalidCandidates() {
        val resolved = ModelOutputLimits.resolve(userOverride = 0, catalogValue = -1, providerDefault = 2048)
        assertEquals(2048, resolved.tokens)
        assertEquals(OutputLimitSource.PROVIDER_DEFAULT, resolved.source)
    }

    @Test
    fun resolveClampsOverrideToContextWindow() {
        val resolved = ModelOutputLimits.resolve(
            userOverride = 32_000,
            catalogValue = null,
            providerDefault = null,
            contextWindow = 8192,
        )
        assertEquals(8192, resolved.tokens)
        assertEquals(OutputLimitSource.USER_OVERRIDE, resolved.source)
    }

    @Test
    fun resolveClampsToAbsoluteMinimum() {
        val resolved = ModelOutputLimits.resolve(
            userOverride = 500,
            catalogValue = null,
            providerDefault = null,
            contextWindow = 256,
        )
        // 窗口 256 已达可信下界，夹紧后就是 256；下限只兜住非法窗口，不改写合法窗口。
        assertEquals(256, resolved.tokens)
    }

    @Test
    fun describeSourceUsesStableLabels() {
        assertEquals("用户设置", ModelOutputLimits.describeSource(OutputLimitSource.USER_OVERRIDE))
        assertEquals("模型目录", ModelOutputLimits.describeSource(OutputLimitSource.CATALOG))
        assertEquals("服务商默认", ModelOutputLimits.describeSource(OutputLimitSource.PROVIDER_DEFAULT))
        assertEquals("未指定", ModelOutputLimits.describeSource(OutputLimitSource.NONE))
    }
}
