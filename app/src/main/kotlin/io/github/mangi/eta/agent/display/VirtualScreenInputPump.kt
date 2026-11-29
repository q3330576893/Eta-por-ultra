package io.github.mangi.eta.agent.display

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

/** Bounded serial dispatch. Discrete text, keys and complete swipes are never merged. */
internal object VirtualScreenInputPump {
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "eta-input-pump").apply { isDaemon = true }
    }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val engine = Engine(
        isCurrent = VirtualScreenSession::isInputBindingCurrent,
        envelopeFactory = VirtualScreenSession::newInputEnvelope,
        send = VirtualScreenSession::dispatchInput,
        schedule = { worker.execute(it) },
        deliver = { main.post(it) },
    )

    fun submit(
        context: Context,
        binding: VirtualScreenInputBinding,
        args: JSONObject,
        onResult: (VirtualScreenInputAck) -> Unit,
    ): Boolean {
        // Context is intentionally not retained by queue items or callbacks.
        VirtualScreenFrameGate.markInput()
        return engine.submit(binding, args, onResult)
    }

    fun invalidate(binding: VirtualScreenInputBinding) {
        VirtualScreenSession.invalidateInput(binding)
        engine.invalidate(binding)
    }

    /**
     * Compatibility only: the caller supplies no captured generation, so this cannot represent an
     * IME host lifetime. New hosts must bind explicitly and use the structured overload above.
     * It uses only an already-bound session and never silently rebinds a stale host or legacy helper.
     */
    fun submit(context: Context, sessionId: String, args: JSONObject, onResult: ((Boolean) -> Unit)? = null) {
        val binding = VirtualScreenSession.currentInputBinding(sessionId)
        if (binding == null) {
            main.post { onResult?.invoke(false) }
            return
        }
        submit(context, binding, args) { onResult?.invoke(it.terminal == VirtualScreenInputTerminal.DISPATCHED) }
    }

    /** Actual production queue, with injectable transport/schedulers for deterministic consumers. */
    internal class Engine(
        private val isCurrent: (VirtualScreenInputBinding) -> Boolean,
        private val envelopeFactory: (VirtualScreenInputBinding, JSONObject) -> VirtualScreenInputEnvelope?,
        private val send: (VirtualScreenInputBinding, VirtualScreenInputEnvelope) -> VirtualScreenInputAck,
        private val schedule: (Runnable) -> Unit,
        private val deliver: (Runnable) -> Unit,
        capacity: Int = 64,
    ) {
        private val capacity = capacity.coerceIn(1, 256)
        private val lock = Any()
        private val queue = ArrayDeque<Item>()
        private var active: Item? = null
        private var running = false
        private class Item(val envelope: VirtualScreenInputEnvelope, val callback: (VirtualScreenInputAck) -> Unit) {
            val finished = AtomicBoolean()
        }

        fun submit(binding: VirtualScreenInputBinding, args: JSONObject, onResult: (VirtualScreenInputAck) -> Unit): Boolean {
            var rejected: String? = null
            var item: Item? = null
            var start = false
            synchronized(lock) {
                when {
                    !isCurrent(binding) -> rejected = "INPUT_BINDING_STALE"
                    queue.size + (if (active != null) 1 else 0) >= capacity -> rejected = "INPUT_QUEUE_FULL"
                    else -> {
                        val envelope = runCatching { envelopeFactory(binding, JSONObject(args.toString())) }.getOrNull()
                        if (envelope == null) rejected = "INPUT_ARGUMENT_REJECTED" else {
                            item = Item(envelope, onResult)
                            queue.addLast(item!!)
                            if (!running) { running = true; start = true }
                        }
                    }
                }
            }
            val code = rejected
            if (code != null) {
                deliver(Runnable { onResult(VirtualScreenInputAck(binding, 0, "", VirtualScreenInputTerminal.REJECTED, code)) })
                return false
            }
            if (start) {
                try { schedule(Runnable { drain() }) } catch (_: Exception) {
                    val cancelled = synchronized(lock) {
                        running = false
                        queue.toList().also { queue.clear() }
                    }
                    cancelled.forEach { finish(it, VirtualScreenInputProtocol.terminal(it.envelope, VirtualScreenInputTerminal.CANCELLED, "INPUT_PUMP_STOPPED")) }
                    return false
                }
            }
            return item != null
        }

        fun invalidate(binding: VirtualScreenInputBinding) {
            val cancelled = synchronized(lock) {
                queue.filter { it.envelope.binding == binding }.also { old -> old.forEach { queue.remove(it) } }
            }
            cancelled.forEach { finish(it, VirtualScreenInputProtocol.terminal(it.envelope, VirtualScreenInputTerminal.CANCELLED, "INPUT_BINDING_RETIRED")) }
            // An in-flight effect may already have happened: let its one completion report UNKNOWN.
        }

        private fun drain() {
            while (true) {
                val item = synchronized(lock) {
                    queue.pollFirst().also {
                        active = it
                        if (it == null) running = false
                    }
                } ?: return
                val envelope = item.envelope
                val outcome = if (!isCurrent(envelope.binding)) {
                    VirtualScreenInputProtocol.terminal(envelope, VirtualScreenInputTerminal.CANCELLED, "INPUT_BINDING_STALE")
                } else try {
                    send(envelope.binding, envelope)
                } catch (_: Exception) {
                    VirtualScreenInputProtocol.terminal(envelope, VirtualScreenInputTerminal.UNKNOWN, "INPUT_TRANSPORT_UNKNOWN")
                }
                synchronized(lock) { if (active === item) active = null }
                finish(item, outcome)
            }
        }

        private fun finish(item: Item, result: VirtualScreenInputAck) {
            if (!item.finished.compareAndSet(false, true)) return
            deliver(Runnable {
                val envelope = item.envelope
                val matching = result.binding == envelope.binding && result.requestId == envelope.requestId && result.sequence == envelope.sequence
                val current = isCurrent(envelope.binding)
                val terminal = when {
                    !matching -> VirtualScreenInputProtocol.terminal(envelope, VirtualScreenInputTerminal.UNKNOWN, "INPUT_ACK_MISMATCH")
                    !current && result.terminal in setOf(VirtualScreenInputTerminal.DISPATCHED, VirtualScreenInputTerminal.UNKNOWN, VirtualScreenInputTerminal.TIMED_OUT) ->
                        VirtualScreenInputProtocol.terminal(envelope, VirtualScreenInputTerminal.UNKNOWN, "INPUT_BINDING_RETIRED")
                    !current -> VirtualScreenInputProtocol.terminal(envelope, VirtualScreenInputTerminal.CANCELLED, "INPUT_BINDING_RETIRED")
                    else -> result.copy(verified = false)
                }
                runCatching { item.callback(terminal) }
            })
        }
    }
}
