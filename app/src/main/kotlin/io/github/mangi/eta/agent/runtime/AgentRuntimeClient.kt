package io.github.mangi.eta.agent.runtime

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import io.github.mangi.eta.core.AgentLogger
import io.github.mangi.eta.core.safeLogType
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * 入口进程侧的 Runtime 客户端。
 *
 * 它只负责把一次 Agent 请求交给模块进程，并把事件/结果带回入口适配层；
 * 不执行模型、不执行工具、不渲染 UI。
 */
internal class AgentRuntimeClient(
    private val context: Context,
    private val logger: AgentLogger,
    private val onExecutionTarget: (Boolean) -> Unit = {},
) {
    /**
     * `run` 的两种结局。
     *
     * [Detached] 表示「等待结束，但后台运行仍在继续」——用户从流体云/通知等入口进来后
     * 侧滑返回、Activity 被系统销毁，viewModelScope 取消会中断等待线程。此时若按失败上报，
     * 界面会显示一条「等待被中断」的错误，而后台其实还在跑；用户再进来时看到的是同一轮任务。
     */
    sealed interface RunOutcome {
        data class Completed(val result: AgentRuntimeWire.RunResult) : RunOutcome
        data object Detached : RunOutcome
    }

    sealed interface AttachOutcome {
        data class Completed(val result: AgentRuntimeWire.RunResult) : AttachOutcome
        data object NotActive : AttachOutcome
        data object Unavailable : AttachOutcome
    }

    sealed interface ActiveRunQuery {
        data class Known(
            val runId: String?,
            val runIds: Set<String> = emptySet(),
        ) : ActiveRunQuery
        data object Unavailable : ActiveRunQuery
    }

    sealed interface CompletedRunsQuery {
        data class Known(val runs: List<AgentRuntimeWire.CompletedRun>) : CompletedRunsQuery
        data object Unavailable : CompletedRunsQuery
    }

    fun run(
        request: AgentRuntimeWire.RunRequest,
        onEvent: (AgentEvent) -> Unit,
    ): AgentRuntimeWire.RunResult = run(request, cancelOnInterrupt = true, onEvent = onEvent)

    /**
     * 可脱离的等待：中断只代表观察者离开，不取消后台运行。
     *
     * 显式停止统一走 [cancelRun]。
     */
    fun runDetachable(
        request: AgentRuntimeWire.RunRequest,
        onEvent: (AgentEvent) -> Unit,
    ): RunOutcome = runCore(request, detachOnInterrupt = true, onEvent = onEvent)

    /** A transient observer may detach on interruption without stopping its already-submitted run. */
    fun run(
        request: AgentRuntimeWire.RunRequest,
        cancelOnInterrupt: Boolean,
        onEvent: (AgentEvent) -> Unit,
    ): AgentRuntimeWire.RunResult = when (
        val outcome = runCore(request, detachOnInterrupt = !cancelOnInterrupt, onEvent = onEvent)
    ) {
        is RunOutcome.Completed -> outcome.result
        // 旧签名没有「脱离」这个返回值：调用方在此语义下本来就不关心结果，给一条可读收尾即可。
        RunOutcome.Detached -> AgentRuntimeWire.RunResult(
            request.runId,
            false,
            "",
            "Agent Runtime 等待被中断",
            contextSnapshotRef = request.runId,
        )
    }

    private fun runCore(
        request: AgentRuntimeWire.RunRequest,
        detachOnInterrupt: Boolean,
        onEvent: (AgentEvent) -> Unit,
    ): RunOutcome {
        val resultLatch = CountDownLatch(1)
        val resultRef = AgentResultMailbox()
        val preparedImagesRef = AtomicReference<AgentRuntimeImageTransfer.PreparedImages?>()
        // 脱离后必须立刻静音：事件回调可能来自主线程队列，此时 UI 作用域已销毁。
        val activeOnEvent = AtomicReference<((AgentEvent) -> Unit)?>(onEvent)
        val clientMessenger = Messenger(
            ClientHandler(
                onEvent = { event -> activeOnEvent.get()?.invoke(event) },
                onExecutionTarget = onExecutionTarget,
                onResult = { result ->
                    resultRef.set(result)
                    resultLatch.countDown()
                },
                onRequestIngested = {
                    preparedImagesRef.getAndSet(null)?.close()
                },
            )
        )

        val lease = AgentRuntimeConnection.acquire(context, logger)
            ?: return RunOutcome.Completed(
                AgentRuntimeWire.RunResult("", false, "", "Agent Runtime 服务绑定失败"),
            )
        val serviceMessenger = lease.messenger
        val deathRecipient = IBinder.DeathRecipient {
            if (resultRef.get() == null) {
                resultRef.set(
                    AgentRuntimeWire.toBundle(AgentRuntimeWire.RunResult(request.runId, false, "", "Agent Runtime 服务连接已断开", contextSnapshotRef = request.runId))
                )
                resultLatch.countDown()
            }
        }

        try {
            lease.binder.linkToDeath(deathRecipient, 0)
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_START_RUN)
            msg.replyTo = clientMessenger
            val preparedImages = AgentRuntimeImageTransfer.prepare(context, request.images)
            preparedImagesRef.set(preparedImages)
            msg.data = AgentRuntimeWire.toBundle(request, preparedImages.images, context.cacheDir)
            AgentWireText.send(serviceMessenger, msg)
            // 最终结果或 Binder 断连负责唤醒；正常长任务不因客户端等待时长被取消。
            resultLatch.await()
            return RunOutcome.Completed(
                resultRef.get()?.let(AgentRuntimeWire::runResultFromBundle)
                    ?: AgentRuntimeWire.RunResult("", false, "", "Agent Runtime 未返回结果"),
            )
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            if (detachOnInterrupt) return RunOutcome.Detached
            return RunOutcome.Completed(interruptedRuntimeWait(request.runId, true) {
                val cancelMessage = Message.obtain(null, AgentRuntimeWire.MSG_CANCEL)
                cancelMessage.data = AgentRuntimeWire.ackBundle(request.runId)
                serviceMessenger.send(cancelMessage)
            })
        } catch (throwable: Throwable) {
            logger.warn("Agent runtime start request failed: type=${throwable.safeLogType()}")
            return RunOutcome.Completed(AgentRuntimeWire.RunResult(
                runId = request.runId,
                contextSnapshotRef = request.runId,
                ok = false,
                content = "",
                error = when (throwable) {
                    is AgentRuntimeWire.PayloadTooLargeException -> throwable.message
                    is AgentRuntimeImageTransfer.ImageTransferException -> throwable.message
                    else -> "Agent Runtime 请求发送失败（${throwable.safeLogType()}）"
                },
            ))
        } finally {
            activeOnEvent.set(null)
            resultRef.close()
            preparedImagesRef.getAndSet(null)?.close()
            runCatching { lease.binder.unlinkToDeath(deathRecipient, 0) }
            lease.close()
        }
    }

    fun cancelRun(runId: String) {
        if (runId.isBlank()) return
        withRuntimeMessenger(Unit) { serviceMessenger ->
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_CANCEL)
            msg.data = AgentRuntimeWire.ackBundle(runId)
            serviceMessenger.send(msg)
        }
    }

    /**
     * 暂停指定 run：不取消在途请求，下一个检查点生效。
     * runId 为空时退化成「全部暂停」（只有胶囊这类聚合入口会用）。
     */
    fun pauseRun(runId: String = "") {
        withRuntimeMessenger(Unit) { serviceMessenger ->
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_PAUSE)
            if (runId.isNotBlank()) msg.data = AgentRuntimeWire.ackBundle(runId)
            serviceMessenger.send(msg)
        }
    }

    /** 恢复指定 run（空 runId = 恢复全部）。 */
    fun resumeRun(runId: String = "") {
        withRuntimeMessenger(Unit) { serviceMessenger ->
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_RESUME)
            if (runId.isNotBlank()) msg.data = AgentRuntimeWire.ackBundle(runId)
            serviceMessenger.send(msg)
        }
    }

    /** Call on IO. Keep the same messageId after an uncertain transport result. */
    fun steerRun(
        text: String,
        conversationId: String = "",
        messageId: String = UUID.randomUUID().toString(),
        expectedRunId: String = "",
    ): AgentSupplementReceipt = supplementCommand(
        AgentRuntimeWire.MSG_STEER, messageId, conversationId, expectedRunId, text,
    )

    fun withdrawSupplement(
        messageId: String,
        conversationId: String = "",
        expectedRunId: String = "",
    ): AgentSupplementReceipt = supplementCommand(
        AgentRuntimeWire.MSG_WITHDRAW_SUPPLEMENT, messageId, conversationId, expectedRunId,
    )

    fun querySupplement(
        messageId: String,
        conversationId: String = "",
        expectedRunId: String = "",
    ): AgentSupplementReceipt = supplementCommand(
        AgentRuntimeWire.MSG_QUERY_SUPPLEMENT, messageId, conversationId, expectedRunId,
    )

    private fun supplementCommand(
        what: Int,
        messageId: String,
        conversationId: String,
        expectedRunId: String,
        text: String = "",
    ): AgentSupplementReceipt {
        fun unconfirmed(reason: String) = AgentSupplementReceipt(
            messageId, conversationId, expectedRunId, AgentSupplementStatus.UNCONFIRMED,
            reasonCode = reason,
        )
        // The acknowledgement Handler runs on Main; never wait on that same looper.
        if (Looper.myLooper() == Looper.getMainLooper()) return unconfirmed("CALL_REQUIRES_IO")
        val latch = CountDownLatch(1)
        val result = AtomicReference<AgentSupplementReceipt?>()
        val reply = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(message: Message) {
                if (message.what != AgentRuntimeWire.MSG_SUPPLEMENT_RECEIPT) return
                val receipt = AgentRuntimeWire.supplementReceiptFromBundle(message.data)
                if (receipt.messageId != messageId) return
                result.compareAndSet(null, receipt)
                latch.countDown()
            }
        })
        val lease = try {
            AgentRuntimeConnection.acquire(context, logger)
        } catch (_: Throwable) {
            return unconfirmed("CONNECTION_UNAVAILABLE")
        } ?: return unconfirmed("CONNECTION_UNAVAILABLE")
        val deathRecipient = IBinder.DeathRecipient {
            result.compareAndSet(null, unconfirmed("CONNECTION_LOST"))
            latch.countDown()
        }
        try {
            lease.binder.linkToDeath(deathRecipient, 0)
            val request = Message.obtain(null, what).apply {
                replyTo = reply
                data = AgentRuntimeWire.supplementRequestBundle(messageId, conversationId, expectedRunId, text)
            }
            AgentWireText.send(lease.messenger, request)
            if (!latch.await(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) return unconfirmed("TIMEOUT")
            return result.get() ?: unconfirmed("MISSING_RECEIPT")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return unconfirmed("INTERRUPTED")
        } catch (throwable: Throwable) {
            logger.warn("Agent supplement transport failed: type=${throwable.safeLogType()}")
            return unconfirmed("TRANSPORT_ERROR")
        } finally {
            runCatching { lease.binder.unlinkToDeath(deathRecipient, 0) }
            lease.close()
        }
    }

    fun ackResult(runId: String): Boolean {
        if (runId.isBlank()) return false
        return withRuntimeMessenger(false) { serviceMessenger ->
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_ACK_RESULT)
            msg.data = AgentRuntimeWire.ackBundle(runId)
            serviceMessenger.send(msg)
            true
        }
    }

    fun drainCompletedRuns(): List<AgentRuntimeWire.CompletedRun> {
        return when (val query = queryCompletedRuns()) {
            is CompletedRunsQuery.Known -> query.runs
            CompletedRunsQuery.Unavailable -> emptyList()
        }
    }

    fun queryCompletedRuns(): CompletedRunsQuery {
        val resultLatch = CountDownLatch(1)
        val resultRef = AtomicReference<List<AgentRuntimeWire.CompletedRun>>(emptyList())
        val clientMessenger = Messenger(
            DrainHandler { results ->
                resultRef.set(results)
                resultLatch.countDown()
            }
        )

        return withRuntimeMessenger<CompletedRunsQuery>(CompletedRunsQuery.Unavailable) { serviceMessenger ->
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_DRAIN_RESULTS)
            msg.data = Bundle().apply { putBoolean("complete_result_refs", true) }
            msg.replyTo = clientMessenger
            serviceMessenger.send(msg)
            if (resultLatch.await(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                val resolved = resultRef.get().map { completed ->
                    if (completed.result.contextSnapshotRef.isBlank()) completed else {
                        val full = readCompletedResult(serviceMessenger, completed.result.runId, completed.handoff.payload)
                            ?: return@withRuntimeMessenger CompletedRunsQuery.Unavailable
                        completed.copy(result = full)
                    }
                }
                CompletedRunsQuery.Known(resolved)
            } else {
                CompletedRunsQuery.Unavailable
            }
        }
    }

    /** Resolve one durable result using the exact opaque owner sent with its original handoff. */
    fun resolveCompletedResult(runId: String, contextOwner: String): AgentRuntimeWire.RunResult? {
        if (runId.isBlank() || contextOwner.isBlank()) return null
        return withRuntimeMessenger(null) { service ->
            readCompletedResult(service, runId, contextOwner)
        }
    }

    private fun readCompletedResult(
        service: Messenger,
        runId: String,
        contextOwner: String,
    ): AgentRuntimeWire.RunResult? = AgentResultMailbox().use { mailbox ->
        val received = CountDownLatch(1)
        val receiver = Messenger(ClientHandler(onEvent = {}, onResult = {
            mailbox.set(it)
            received.countDown()
        }, onRequestIngested = {}))
        service.send(Message.obtain(null, AgentRuntimeWire.MSG_READ_CONTEXT_RESULT).apply {
            replyTo = receiver
            data = AgentRuntimeWire.ackBundle(runId).apply {
                putString("context_owner", contextOwner)
            }
        })
        if (!received.await(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) return@use null
        val bundle = mailbox.get() ?: return@use null
        AgentRuntimeWire.runResultFromBundle(bundle).takeIf {
            it.runId == runId && it.contextSnapshotRef.isBlank()
        }
    }

    fun queryActiveRun(): ActiveRunQuery {
        val responseLatch = CountDownLatch(1)
        val runIdRef = AtomicReference("")
        val runIdsRef = AtomicReference<List<String>>(emptyList())
        val clientMessenger = Messenger(
            ActiveRunHandler { runId, runIds ->
                runIdRef.set(runId)
                runIdsRef.set(runIds)
                responseLatch.countDown()
            }
        )

        return withRuntimeMessenger<ActiveRunQuery>(ActiveRunQuery.Unavailable) { serviceMessenger ->
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_QUERY_ACTIVE_RUN)
            msg.replyTo = clientMessenger
            serviceMessenger.send(msg)
            if (!responseLatch.await(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                ActiveRunQuery.Unavailable
            } else {
                val ids = runIdsRef.get().ifEmpty {
                    listOfNotNull(runIdRef.get().takeIf(String::isNotBlank))
                }
                ActiveRunQuery.Known(ids.firstOrNull(), ids.toSet())
            }
        }
    }

    /** 历史一次性交给 onReplay；未指定时沿用 onEvent。后续新增事件始终交给 onEvent。 */
    fun attachRun(
        runId: String,
        onReplay: ((List<AgentEvent>) -> Unit)? = null,
        onEvent: (AgentEvent) -> Unit,
    ): AttachOutcome {
        if (runId.isBlank()) return AttachOutcome.NotActive
        val terminalLatch = CountDownLatch(1)
        val attachLatch = CountDownLatch(1)
        val attachedRef = AtomicReference<Boolean?>(null)
        val resultRef = AgentResultMailbox()
        val clientMessenger = Messenger(
            AttachHandler(
                onReplay = onReplay,
                onEvent = onEvent,
                onAttachResponse = { attached ->
                    attachedRef.set(attached)
                    attachLatch.countDown()
                    if (!attached) terminalLatch.countDown()
                },
                onResult = { result ->
                    resultRef.set(result)
                    attachLatch.countDown()
                    terminalLatch.countDown()
                },
            )
        )
        val lease = AgentRuntimeConnection.acquire(context, logger)
            ?: return AttachOutcome.Unavailable
        val deathRecipient = IBinder.DeathRecipient {
            attachLatch.countDown()
            terminalLatch.countDown()
        }

        try {
            lease.binder.linkToDeath(deathRecipient, 0)
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_ATTACH_RUN)
            msg.replyTo = clientMessenger
            msg.data = AgentRuntimeWire.ackBundle(runId)
            lease.messenger.send(msg)
            if (!attachLatch.await(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                return AttachOutcome.Unavailable
            }
            terminalLatch.await()
            resultRef.get()?.let { return AttachOutcome.Completed(AgentRuntimeWire.runResultFromBundle(it)) }
            return if (attachedRef.get() == false) {
                AttachOutcome.NotActive
            } else {
                AttachOutcome.Unavailable
            }
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            return AttachOutcome.Unavailable
        } catch (throwable: Throwable) {
            logger.warn("Agent runtime attach failed: type=${throwable.safeLogType()}")
            return AttachOutcome.Unavailable
        } finally {
            resultRef.close()
            runCatching { lease.binder.unlinkToDeath(deathRecipient, 0) }
            lease.close()
        }
    }

    private fun <T> withRuntimeMessenger(defaultValue: T, block: (Messenger) -> T): T {
        val lease = AgentRuntimeConnection.acquire(context, logger) ?: return defaultValue
        try {
            return block(lease.messenger)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            return defaultValue
        } catch (throwable: Throwable) {
            logger.warn("Agent runtime service call failed: type=${throwable.safeLogType()}")
            return defaultValue
        } finally {
            lease.close()
        }
    }

    private class ClientHandler(
        private val onEvent: (AgentEvent) -> Unit,
        private val onResult: (Bundle) -> Unit,
        private val onRequestIngested: () -> Unit,
        private val onExecutionTarget: (Boolean) -> Unit = {},
    ) : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                AgentRuntimeWire.MSG_EVENT -> {
                    val bundle = msg.data ?: return
                    val event = AgentRuntimeWire.eventFromBundle(bundle) ?: return
                    AgentRuntimeWire.eventVirtualScreenFromBundle(bundle)?.let(onExecutionTarget)
                    onEvent(event)
                }

                AgentRuntimeWire.MSG_RESULT -> {
                    onResult(msg.data ?: return)
                }

                AgentRuntimeWire.MSG_REQUEST_INGESTED -> onRequestIngested()
            }
        }
    }

    private class DrainHandler(
        private val onResults: (List<AgentRuntimeWire.CompletedRun>) -> Unit
    ) : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what == AgentRuntimeWire.MSG_DRAIN_RESULTS_RESPONSE) {
                onResults(AgentRuntimeWire.completedRunsFromBundle(msg.data ?: return))
            }
        }
    }

    private class ActiveRunHandler(
        private val onResponse: (String, List<String>) -> Unit,
    ) : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what == AgentRuntimeWire.MSG_QUERY_ACTIVE_RUN_RESPONSE) {
                val data = msg.data ?: return
                onResponse(
                    AgentRuntimeWire.runIdFromBundle(data),
                    AgentRuntimeWire.activeRunIdsFromBundle(data),
                )
            }
        }
    }

    private class AttachHandler(
        onReplay: ((List<AgentEvent>) -> Unit)?,
        onEvent: (AgentEvent) -> Unit,
        onAttachResponse: (Boolean) -> Unit,
        private val onResult: (Bundle) -> Unit,
    ) : Handler(Looper.getMainLooper()) {
        private val delivery = AgentRuntimeAttachDelivery(
            onReplay = onReplay,
            onEvent = onEvent,
            onAttachResponse = onAttachResponse,
            onResult = {},
        )

        override fun handleMessage(msg: Message) {
            when (msg.what) {
                AgentRuntimeWire.MSG_EVENT ->
                    AgentRuntimeWire.eventFromBundle(msg.data ?: return)?.let(delivery::event)
                AgentRuntimeWire.MSG_RESULT ->
                    if (delivery.beginResult()) onResult(msg.data ?: return)
                AgentRuntimeWire.MSG_ATTACH_RUN_RESPONSE ->
                    delivery.attachResponse(AgentRuntimeWire.attachRunSucceeded(msg.data ?: return))
            }
        }
    }

    private companion object {
        const val RESPONSE_TIMEOUT_SECONDS = 8L
    }
}

/** Keep transient entry-surface cancellation separate from an explicit runtime cancellation. */
internal fun interruptedRuntimeWait(
    runId: String,
    cancelOnInterrupt: Boolean,
    sendCancel: () -> Unit,
): AgentRuntimeWire.RunResult {
    Thread.currentThread().interrupt()
    if (cancelOnInterrupt) runCatching(sendCancel)
    return AgentRuntimeWire.RunResult(
        runId = runId,
        ok = false,
        content = "",
        error = "Agent Runtime 等待被中断",
        contextSnapshotRef = runId,
    )
}
