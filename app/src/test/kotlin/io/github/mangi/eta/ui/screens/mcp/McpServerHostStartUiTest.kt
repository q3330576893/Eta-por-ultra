package io.github.mangi.eta.ui.screens.mcp

import android.app.Application
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.mcp.server.EtaMcpServerHost
import io.github.mangi.eta.agent.mcp.server.McpServerHostSettings
import io.github.mangi.eta.agent.mcp.server.McpServerHostSettingsRepository
import io.github.mangi.eta.agent.mcp.server.McpServerTokenStore
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.components.SettingsComposeTestHost
import java.security.KeyStoreException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 真机上「点启用服务开关没有任何反应」的回归：系统密钥库卡住时，
 * 开关仍要立刻翻面并显示「启动中」，之后给出运行中或明确的失败原因与重试入口。
 *
 * 这里刻意不初始化 SettingsDataStore：页面进入后计算「可用工具分级」的那一步会因此抛异常，
 * 正好用来确认页面里别的协程出错时，开关照样能用（以前一个协程出错会连带取消本页其余协程）。
 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class McpServerHostStartUiTest {

    private val context get() = RuntimeEnvironment.getApplication()

    /** 不为 null 时令牌读取一直等到它放开，模拟系统密钥库卡住。 */
    private val tokenGate = AtomicReference<CountDownLatch?>(null)
    /** 令牌线程真正开始读令牌时放开；需要重新等待时整体换一个新的。 */
    private var tokenReadStarted = CountDownLatch(1)
    private var tokenStoreFailure: Exception? = null

    @Before
    fun setUp() {
        McpServerHostSettingsRepository.tokenStoreFactory = {
            object : McpServerTokenStore {
                override fun read(): String? {
                    tokenReadStarted.countDown()
                    tokenGate.get()?.await()
                    tokenStoreFailure?.let { throw it }
                    return "unit-test-token-0123456789abcdef"
                }

                override fun write(token: String) {
                    tokenStoreFailure?.let { throw it }
                }
            }
        }
        McpServerHostSettingsRepository.resetForTest()
        McpServerHostSettingsRepository.init(context)
        resetToDisabled()
    }

    @After
    fun tearDown() {
        tokenGate.get()?.countDown()
        resetToDisabled()
        McpServerHostSettingsRepository.tokenStoreFactory = null
        McpServerHostSettingsRepository.resetForTest()
        McpServerHostSettingsRepository.tokenTimeoutMs = McpServerHostSettingsRepository.TOKEN_TIMEOUT_MS
    }

    private fun resetToDisabled() {
        McpServerHostSettingsRepository.update(context) { McpServerHostSettings(lanEnabled = false) }
        EtaMcpServerHost.startTimeoutMs = EtaMcpServerHost.START_TIMEOUT_MS
        EtaMcpServerHost.applySettings(context)
    }

    private fun string(id: Int, vararg args: Any) = context.getString(id, *args)

    private fun texts(host: SettingsComposeTestHost): List<String> =
        host.nodes(merged = true).flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()
        }

    private fun awaitText(host: SettingsComposeTestHost, expected: String): List<String> {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            host.advance()
            val current = texts(host)
            if (current.contains(expected)) return current
            Thread.sleep(20)
        }
        throw AssertionError(
            "界面上没有出现「$expected」，实际文字：${texts(host)}\n" +
                "服务状态：${EtaMcpServerHost.status.value}；设置：${McpServerHostSettingsRepository.settings.value}\n" +
                "最近事件：${EtaMcpServerHost.recentEvents().takeLast(8)}"
        )
    }

    private fun SemanticsNode.hasText(text: String) = text in config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()

    private fun clickRow(host: SettingsComposeTestHost, text: String) {
        // 等首帧稳定、进入页面后的那几次状态刷新跑完再点，贴近真机上用户看到页面后才点开关的时序
        repeat(5) {
            shadowOf(Looper.getMainLooper()).idle()
            host.advance()
            Thread.sleep(20)
        }
        val clickable = host.nodes(merged = true).firstOrNull { it.hasText(text) && it.config.contains(SemanticsActions.OnClick) }
        assertTrue("页面上找不到可点击的「$text」", clickable != null)
        host.performSemanticsClick(clickable!!)
    }

    private fun enableSwitchState(host: SettingsComposeTestHost): ToggleableState =
        host.nodes(merged = true)
            .first { it.hasText(string(R.string.mcp_host_enable)) && it.config.contains(SemanticsProperties.ToggleableState) }
            .config.getOrNull(SemanticsProperties.ToggleableState) ?: ToggleableState.Off

    @Test
    fun enableTapFlipsTheSwitchAndShowsStartingWhileTheKeystoreHangs() {
        tokenGate.set(CountDownLatch(1))
        SettingsComposeTestHost { McpServerHostScreen(onNavigate = {}, onBack = {}) }.use { host ->
            assertEquals(ToggleableState.Off, enableSwitchState(host))
            clickRow(host, string(R.string.mcp_host_enable))

            // 密钥库此时仍然卡着：开关已经翻开，并明确显示「正在启动」
            val whileStarting = awaitText(host, string(R.string.mcp_host_status_starting))
            assertTrue(tokenGate.get()!!.count == 1L)
            assertEquals(ToggleableState.On, enableSwitchState(host))
            assertFalse("启动完成前不应显示失败原因", whileStarting.any { it.startsWith("启动失败") })

            tokenGate.get()!!.countDown()
            // 等启动出结果（同一测试进程里别的用例可能还占着默认端口，这时服务会换一个空闲端口）
            val deadline = System.currentTimeMillis() + 8_000
            while (!EtaMcpServerHost.status.value.running && System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                host.advance()
                Thread.sleep(20)
            }
            val port = EtaMcpServerHost.status.value.port
            assertTrue("放开密钥库后服务应启动成功，实际状态：${EtaMcpServerHost.status.value}", port != null)
            val running = awaitText(host, string(R.string.mcp_host_status_running_with_url, "http://127.0.0.1:$port/mcp"))
            assertFalse(running.contains(string(R.string.mcp_host_status_starting)))
            assertTrue(EtaMcpServerHost.status.value.running)
        }
    }

    @Test
    fun tokenStoreFailureIsShownWithRetryAndCompatibilityOffer() {
        tokenStoreFailure = KeyStoreException("keystore unavailable")
        SettingsComposeTestHost { McpServerHostScreen(onNavigate = {}, onBack = {}) }.use { host ->
            clickRow(host, string(R.string.mcp_host_enable))

            val failed = awaitText(host, string(R.string.mcp_host_status_token_failed, "java.security.KeyStoreException"))
            assertTrue("要提供重试", failed.contains(string(R.string.mcp_host_retry)))
            assertTrue("密钥库不可用时要提供由用户主动开启的兼容模式", failed.contains(string(R.string.mcp_host_token_compat_enable)))
            assertFalse(EtaMcpServerHost.status.value.running)
            assertEquals(EtaMcpServerHost.StatusError.TOKEN_STORE_FAILED, EtaMcpServerHost.status.value.error)
        }
    }

    @Test
    fun serviceCheckRowRunsTheCheckWithoutEnablingTheService() {
        tokenReadStarted = CountDownLatch(1)
        SettingsComposeTestHost { McpServerHostScreen(onNavigate = {}, onBack = {}) }.use { host ->
            assertTrue(texts(host).contains(string(R.string.mcp_host_self_check)))
            clickRow(host, string(R.string.mcp_host_self_check))

            // 自检会逐项探测，其中一项是读取访问令牌：这里用它确认点一下真的开始检查了
            // （结果弹窗是独立窗口，不属于这个测试宿主的界面树，判定逻辑由 McpServerSelfCheckTest 覆盖）
            assertTrue("点「服务自检」后应开始逐项检查", tokenReadStarted.await(5, TimeUnit.SECONDS))
            assertFalse("自检不应把服务打开", McpServerHostSettingsRepository.settings.value.enabled)
        }
    }
}
