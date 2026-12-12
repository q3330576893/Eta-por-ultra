package io.github.mangi.eta.agent.mcp.server

import android.app.Application
import io.github.mangi.eta.agent.mcp.McpRefreshConcurrencyTest
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.security.Provider
import java.security.Security

/** 进程回收后回到前台：按已保存配置恢复 MCP 服务；开关关闭时不拉。 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [33, 34], application = Application::class)
class McpServerHostRecoveryTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private var previousProvider: Provider? = null
    private var previousProviderIndex = -1

    @Before
    fun setUp() {
        // Robolectric 没有 AndroidKeyStore，复用既有 JCA 夹具让凭据读写走 JVM 实现。
        previousProvider = Security.getProvider(KEYSTORE_PROVIDER)
        previousProviderIndex = Security.getProviders().indexOf(previousProvider)
        Security.removeProvider(KEYSTORE_PROVIDER)
        Security.addProvider(McpRefreshConcurrencyTest.FixtureKeyStoreProvider())
        McpServerHostSettingsRepository.init(context)
        McpServerConfirmation.reset()
    }

    @After
    fun tearDown() {
        Security.removeProvider(KEYSTORE_PROVIDER)
        previousProvider?.let { Security.insertProviderAt(it, previousProviderIndex + 1) }
    }

    @Test
    fun savedEnabledConfigurationStartsServerOnRecovery() {
        McpServerHostSettingsRepository.update(context) { it.copy(enabled = true, lanEnabled = false) }
        EtaMcpServerHost.applySettings(context)
        assertTrue(
            "开关已打开时恢复应拉起服务：${EtaMcpServerHost.status.value}\n${EtaMcpServerHost.recentEvents().takeLast(12)}",
            EtaMcpServerHost.status.value.running,
        )
    }

    @Test
    fun savedDisabledConfigurationDoesNotStartServer() {
        McpServerHostSettingsRepository.update(context) { it.copy(enabled = false, lanEnabled = false) }
        EtaMcpServerHost.applySettings(context)
        assertFalse("开关关闭时恢复不应拉起服务", EtaMcpServerHost.status.value.running)
    }

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    }
}
