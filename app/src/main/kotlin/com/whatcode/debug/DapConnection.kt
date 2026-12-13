package com.whatcode.debug

import com.whatcode.lsp.Json
import com.whatcode.lsp.Lsp
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger

/** The answer to a request: its [body] when it worked, else why not. */
class DapReply(val ok: Boolean, val body: Map<*, *>, val message: String)

/**
 * One connection to a debug adapter (the Debug Adapter Protocol, framed like the language servers' messages). Nothing
 * here blocks the caller: messages are written on a thread of their own, and answers and events arrive on the reading
 * thread. No Android here (unit tested).
 */
class DapConnection(input: InputStream, private val output: OutputStream, private val closer: Closeable) : Closeable {

    private val input = BufferedInputStream(input)
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "dap-writer").apply { isDaemon = true } }
    private val pending = ConcurrentHashMap<Int, (DapReply) -> Unit>()
    private val seq = AtomicInteger()

    @Volatile var onEvent: (String, Map<*, *>) -> Unit = { _, _ -> }

    /** A request the adapter makes of the app; true answers it with success. */
    @Volatile var onRequest: (String, Map<*, *>) -> Boolean = { _, _ -> false }

    /** Called once when the adapter stops talking (not when [close] was called). */
    @Volatile var onClosed: () -> Unit = {}

    @Volatile private var closed = false

    fun start() {
        Thread({ read() }, "dap-reader").apply { isDaemon = true }.start()
    }

    /** Sends [command]; [done] is told the answer, on the reading thread. */
    fun request(command: String, arguments: Map<String, Any?> = emptyMap(), done: (DapReply) -> Unit = {}) {
        val id = seq.incrementAndGet()
        pending[id] = done
        send(mapOf("seq" to id, "type" to "request", "command" to command, "arguments" to arguments))
    }

    private fun send(message: Map<String, Any?>) {
        try {
            writer.execute {
                try {
                    output.write(Lsp.frame(Json.write(message)))
                    output.flush()
                } catch (_: IOException) {
                    // The reading thread notices that the adapter has gone.
                }
            }
        } catch (_: RejectedExecutionException) {
        }
    }

    private fun read() {
        try {
            while (true) {
                val text = Lsp.readFrame(input) ?: break
                val message = try {
                    Json.parse(text) as? Map<*, *>
                } catch (_: Json.ParseException) {
                    null
                } ?: continue
                handle(message)
            }
        } catch (_: IOException) {
        }
        if (!closed) {
            val waiting = ArrayList(pending.values)
            pending.clear()
            for (done in waiting) done(DapReply(false, emptyMap<String, Any?>(), "The debugger stopped answering."))
            onClosed()
        }
    }

    private fun handle(message: Map<*, *>) {
        val empty = emptyMap<String, Any?>()
        when (message["type"]) {
            "response" -> {
                val id = (message["request_seq"] as? Number)?.toInt() ?: return
                val done = pending.remove(id) ?: return
                val body = message["body"] as? Map<*, *> ?: empty
                val why = (body["error"] as? Map<*, *>)?.get("format") as? String
                    ?: message["message"] as? String ?: "The debugger refused."
                done(DapReply(message["success"] == true, body, why))
            }
            "event" -> onEvent(message["event"] as? String ?: return, message["body"] as? Map<*, *> ?: empty)
            "request" -> {
                val command = message["command"] as? String ?: return
                val ok = onRequest(command, message["arguments"] as? Map<*, *> ?: empty)
                send(
                    mapOf(
                        "seq" to seq.incrementAndGet(), "type" to "response", "request_seq" to message["seq"],
                        "command" to command, "success" to ok,
                    ),
                )
            }
        }
    }

    /** Closes after what is already waiting to be written has gone out. */
    override fun close() {
        if (closed) return
        closed = true
        pending.clear()
        try {
            writer.execute { runCatching { closer.close() } }
        } catch (_: RejectedExecutionException) {
        }
        writer.shutdown()
    }
}
