package io.github.mangi.eta.agent.mcp.server

import android.app.Application
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import java.security.KeyStoreException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 本地 MCP 服务的启动状态机：成功、失败、超时都要落到可见状态；
 * 真机上出现过「点开关没反应」，这里把几种会卡住的时序钉住。
 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class McpServerHostStartStateTest {

    private val context get() = RuntimeEnvironment.getApplication()

    /** 不为 null 时，令牌读取会一直等到它放开，用来模拟系统密钥库卡住。 */
    private val tokenGate = AtomicReference<CountDownLatch?>(null)
    /** 令牌线程真正开始读密钥库时放开，测试据此对齐时序。 */
    private val tokenReadStarted = CountDownLatch(1)
    private var tokenStoreFailure: Exception? = null

    @Before
    fun setUp() {
        // Robolectric 没有 AndroidKeyStore：注入可卡住、可失败的令牌存储，不依赖密钥库夹具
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
        EtaMcpServerHost.startTimeoutMs = EtaMcpServerHost.START_TIMEOUT_MS
    }

    /** 等应用级协程把这一步做完；超时会让测试失败而不是一直挂着。 */
    private fun awaitJob(job: Job) = runBlocking { withTimeout(15_000) { job.join() } }

    private fun resetToDisabled() {
        McpServerHostSettingsRepository.update(context) { McpServerHostSettings(lanEnabled = false) }
        EtaMcpServerHost.startTimeoutMs = EtaMcpServerHost.START_TIMEOUT_MS
        EtaMcpServerHost.applySettings(context)
    }

    @Test
    fun startSucceedsAndReportsRunning() {
        McpServerHostSettingsRepository.update(context) { it.copy(enabled = true) }
        EtaMcpServerHost.applySettings(context)

        val status = EtaMcpServerHost.status.value
        assertTrue("服务应处于运行中", status.running)
        assertFalse("运行中不应再显示启动中", status.starting)
        assertNull("不应有失败原因", status.error)
        assertEquals(McpServerHostSettings.DEFAULT_PORT, status.port)
        assertTrue(
            "启动完成要留痕",
            EtaMcpServerHost.recentEvents().any { it.contains("start ready") },
        )
    }

    @Test
    fun saveSettingsPersistsAndStartsOnTheApplicationScope() {
        // 设置页的开关走这里：不依赖页面自己的协程，调用方拿到任务后不必等它
        val job = EtaMcpServerHost.saveSettings(context) { it.copy(enabled = true) }
        awaitJob(job)

        assertTrue("设置应已保存", McpServerHostSettingsRepository.settings.value.enabled)
        assertTrue("服务应已按新设置启动", EtaMcpServerHost.status.value.running)
    }

    @Test
    fun retryStartRestartsAfterAFailureWhileRestoreStaysIdle() {
        tokenStoreFailure = KeyStoreException("keystore unavailable")
        awaitJob(EtaMcpServerHost.saveSettings(context) { it.copy(enabled = true) })
        assertEquals(EtaMcpServerHost.StatusError.TOKEN_STORE_FAILED, EtaMcpServerHost.status.value.error)

        // 回前台触发的恢复不自动重试上一次的失败
        awaitJob(EtaMcpServerHost.restore(context))
        assertFalse(EtaMcpServerHost.status.value.running)

        tokenStoreFailure = null
        awaitJob(EtaMcpServerHost.retryStart(context))
        assertTrue("点「重试」要真的再启动一次", EtaMcpServerHost.status.value.running)
    }

    @Test
    fun tokenStoreFailureBecomesVisibleFailureWithoutThrowing() {
        tokenStoreFailure = KeyStoreException("keystore unavailable")

        McpServerHostSettingsRepository.update(context) { it.copy(enabled = true) }
        // 这里不能抛异常：抛出去就是开关所在的协程崩溃
        EtaMcpServerHost.applySettings(context)

        val status = EtaMcpServerHost.status.value
        val events = EtaMcpServerHost.recentEvents().takeLast(12)
        assertFalse("失败后不应停在启动中：$status\n$events", status.starting)
        assertEquals(EtaMcpServerHost.StatusError.TOKEN_STORE_FAILED, status.error)
        assertNotNull("要带上失败的具体原因", status.errorDetail)
        // 诊断报告能看到失败原因，且不含令牌内容
        val report = EtaMcpServerHost.diagnosticReport()
        assertTrue(report.contains("TOKEN_STORE_FAILED"))
        assertFalse(report.contains("unit-test-token"))
    }

    @Test
    fun compatibilityModeStartsWithoutKeystore() {
        tokenStoreFailure = KeyStoreException("keystore unavailable")
        McpServerHostSettingsRepository.update(context) { it.copy(enabled = true) }
        EtaMcpServerHost.applySettings(context)
        assertEquals(EtaMcpServerHost.StatusError.TOKEN_STORE_FAILED, EtaMcpServerHost.status.value.error)
        assertEquals("java.security.KeyStoreException", EtaMcpServerHost.status.value.errorDetail)

        // 用户主动打开兼容模式：令牌不再经过密钥库
        tokenStoreFailure = null
        McpServerHostSettingsRepository.update(context) { it.copy(enabled = true, tokenCompatMode = true) }
        EtaMcpServerHost.applySettings(context)

        assertTrue(EtaMcpServerHost.status.value.running)
        assertNotNull(McpServerHostSettingsRepository.cachedToken())
    }

    @Test
    fun tokenThatNeverReturnsBecomesTimeoutFailure() {
        tokenGate.set(CountDownLatch(1))
        EtaMcpServerHost.startTimeoutMs = 500L
        McpServerHostSettingsRepository.tokenTimeoutMs = 30_000L

        McpServerHostSettingsRepository.update(context) { it.copy(enabled = true) }
        val startedAt = System.nanoTime()
        EtaMcpServerHost.applySettings(context)
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000

        val status = EtaMcpServerHost.status.value
        assertEquals(EtaMcpServerHost.StatusError.START_TIMEOUT, status.error)
        assertFalse(status.running)
        assertFalse(status.starting)
        assertTrue("看门狗应按时判失败，而不是陪着卡住（实际 ${elapsedMs}ms）", elapsedMs < 3_000)

        // 密钥库很久之后才返回：这次启动已经判过失败，晚到的结果必须被丢弃
        tokenGate.get()!!.countDown()
        val deadline = System.currentTimeMillis() + 5_000
        while (!EtaMcpServerHost.recentEvents().any { it.contains("late start result") || it.contains("stale start") }) {
            if (System.currentTimeMillis() > deadline) break
            Thread.sleep(20)
        }
        assertFalse("晚到的启动结果不能把服务拉起来", EtaMcpServerHost.status.value.running)
    }

    @Test
    fun repeatedApplyWhileStartingStartsOnlyOnce() {
        tokenGate.set(CountDownLatch(1))
        val startsBefore = EtaMcpServerHost.recentEvents().count { it.contains("start requested") }
        val first = Thread { applyEnabled() }
        first.start()
        assertTrue(tokenReadStarted.await(5, TimeUnit.SECONDS))

        val second = Thread { applyEnabled() }
        second.start()
        // 第二次请求应当加入同一次启动；放开密钥库后两次调用都应返回
        tokenGate.get()!!.countDown()
        first.join(10_000)
        second.join(10_000)

        assertFalse(first.isAlive)
        assertFalse(second.isAlive)
        assertTrue(EtaMcpServerHost.status.value.running)
        assertEquals(
            "同一份配置连点两下只应发起一次启动",
            1,
            EtaMcpServerHost.recentEvents().count { it.contains("start requested") } - startsBefore,
        )
    }

    private fun applyEnabled() {
        McpServerHostSettingsRepository.update(context) { it.copy(enabled = true) }
        EtaMcpServerHost.applySettings(context)
    }

    @Test
    fun staleForegroundCallbacksAreIgnoredAfterStopAndRestart() {
        applyEnabled()
        assertTrue(EtaMcpServerHost.status.value.running)
        val firstGeneration = EtaMcpServerHost.currentGeneration()

        // 停止后立刻重新启动
        resetToDisabled()
        applyEnabled()
        assertTrue(EtaMcpServerHost.status.value.running)

        // 旧前台服务实例迟到的销毁回调：不能停掉新服务
        EtaMcpServerHost.onForegroundDestroyed(context, firstGeneration)
        assertTrue("过期代次的销毁回调不应停掉新服务", EtaMcpServerHost.status.value.running)
        EtaMcpServerHost.onForegroundRejected(context, firstGeneration)
        assertTrue("过期代次的拒绝回调不应影响新服务", EtaMcpServerHost.status.value.running)

        // 当前代次的回调仍然有效
        EtaMcpServerHost.onForegroundDestroyed(context, EtaMcpServerHost.currentGeneration())
        assertFalse("当前代次的销毁回调应停止服务", EtaMcpServerHost.status.value.running)
    }

    @Test
    fun destroyOfOutdatedForegroundServiceInstanceKeepsNewService() {
        applyEnabled()
        val staleGeneration = EtaMcpServerHost.currentGeneration()
        val outdated = Robolectric.buildService(
            McpServerForegroundService::class.java,
            McpServerForegroundService.startIntent(context, staleGeneration),
        ).create()
        outdated.startCommand(0, 1)

        resetToDisabled()
        applyEnabled()

        outdated.destroy()

        assertTrue("旧前台服务实例的 onDestroy 不能停掉刚启动的新服务", EtaMcpServerHost.status.value.running)
    }

    @Test
    fun slowTokenDoesNotBlockSettingsUpdate() {
        tokenGate.set(CountDownLatch(1))
        val reader = Thread { McpServerHostSettingsRepository.tokenOrNull(context, 30_000) }
        reader.start()
        assertTrue(tokenReadStarted.await(5, TimeUnit.SECONDS))

        // 页面一打开就会读令牌；此时点开关，设置更新必须立即完成，开关才能立刻翻面
        val startedAt = System.nanoTime()
        McpServerHostSettingsRepository.update(context) { it.copy(enabled = true) }
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000

        assertTrue("设置更新不应被密钥库卡住（实际 ${elapsedMs}ms）", elapsedMs < 1_000)
        assertTrue(McpServerHostSettingsRepository.settings.value.enabled)
        // 令牌读取自身也有超时，不会无限期等下去
        EtaMcpServerHost.startTimeoutMs = 500L
        EtaMcpServerHost.applySettings(context)
        assertEquals(EtaMcpServerHost.StatusError.START_TIMEOUT, EtaMcpServerHost.status.value.error)
        tokenGate.get()!!.countDown()
        reader.join(10_000)
    }
}
