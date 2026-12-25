package com.whatcode.lsp

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** What went wrong with one request: the server's own error, a timeout, or a connection that ended. */
class LspException(message: String, val code: Int = 0) : IOException(message)

/**
 * One connection to a language server over a pair of streams (a plain TCP socket, or the pipes of a server the app
 * started itself): messages go out framed, a thread reads what comes back, an answer wakes the request that waits for
 * it, and everything else (notifications) goes to [onNotification]. The server's own requests get an answer (a question
 * about configuration is answered by [onConfiguration]), so a server that waits for one does not hang.
 * No Android here (unit tested with a socket and with pipes on the computer).
 */
class LspConnection private constructor(
    source: InputStream,
    sink: OutputStream,
    /** Ends the streams; called once the connection is over, however it ended. */
    private val closer: Closeable,
) : Closeable {

    private class Pending {
        val done = CountDownLatch(1)
        @Volatile var result: Any? = null
        @Volatile var error: LspException? = null
    }

    private val input = BufferedInputStream(source)
    private val output = BufferedOutputStream(sink)
    private val pending = ConcurrentHashMap<Long, Pending>()
    private val ids = AtomicLong(0)

    /** Called on the reading thread for each notification: its method and its parameters. */
    @Volatile var onNotification: (String, Any?) -> Unit = { _, _ -> }

    /**
     * Called on the reading thread for each request of the server (other than the question about configuration): its
     * method and parameters. What it returns is the answer; null is an empty one.
     */
    @Volatile var onRequest: (String, Any?) -> Any? = { _, _ -> null }

    /** The answer to one item of `workspace/configuration`, by its section. An empty object means the server's defaults. */
    @Volatile var onConfiguration: (String?) -> Any? = { emptyMap<String, Any?>() }

    /** Called once, on the reading thread, when the connection has ended. [reason] is null when it was closed on purpose. */
    @Volatile var onClosed: (String?) -> Unit = {}

    @Volatile private var closedOnPurpose = false
    @Volatile private var ended = false

    val alive: Boolean get() = !ended

    fun start() {
        Thread({ readLoop() }, "lsp-reader").apply { isDaemon = true }.start()
    }

    private fun readLoop() {
        var reason: String? = null
        try {
            while (true) {
                val text = Lsp.readFrame(input) ?: break
                val message = try {
                    Json.parse(text)
                } catch (_: Json.ParseException) {
                    continue
                }
                handle(message)
            }
            reason = "The server closed the connection."
        } catch (e: Exception) {
            reason = e.message ?: "The connection broke."
        } finally {
            ended = true
            val why = if (closedOnPurpose) null else reason
            val failure = LspException(why ?: "The connection was closed.")
            for (p in pending.values) {
                p.error = failure
                p.done.countDown()
            }
            pending.clear()
            runCatching { closer.close() }
            runCatching { onClosed(why) }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun handle(message: Any?) {
        val m = message as? Map<String, Any?> ?: return
        val id = m["id"]
        val method = m["method"] as? String
        when {
            method != null && id != null -> answerServer(id, method, m["params"])
            method != null -> runCatching { onNotification(method, m["params"]) }
            id is Number -> {
                val p = pending.remove(id.toLong()) ?: return
                val err = m["error"] as? Map<String, Any?>
                if (err != null) p.error = LspException(err["message"] as? String ?: "The server refused", (err["code"] as? Number)?.toInt() ?: 0) else p.result = m["result"]
                p.done.countDown()
            }
        }
    }

    /** A request from the server: a configuration question is answered item by item, anything else by [onRequest]. */
    private fun answerServer(id: Any, method: String, params: Any?) {
        val result: Any? = if (method == "workspace/configuration") {
            val items = (params as? Map<*, *>)?.get("items") as? List<*>
            items.orEmpty().map { item ->
                try {
                    onConfiguration((item as? Map<*, *>)?.get("section") as? String)
                } catch (_: Exception) {
                    null
                }
            }
        } else {
            try {
                onRequest(method, params)
            } catch (_: Exception) {
                null
            }
        }
        try {
            send(mapOf("jsonrpc" to "2.0", "id" to id, "result" to result))
        } catch (_: IOException) {
            // The reading loop ends with the connection.
        }
    }

    private fun send(message: Map<String, Any?>) {
        val bytes = Lsp.frame(Json.write(message))
        synchronized(output) {
            output.write(bytes)
            output.flush()
        }
    }

    /** Sends a request and waits for its answer. Throws [LspException] when the server refuses, when it takes longer than [timeoutMs], or when the connection ends. */
    fun request(method: String, params: Any?, timeoutMs: Long = 10_000): Any? {
        if (ended) throw LspException("The connection is closed.")
        val id = ids.incrementAndGet()
        val p = Pending()
        pending[id] = p
        try {
            send(mapOf("jsonrpc" to "2.0", "id" to id, "method" to method, "params" to params))
        } catch (e: IOException) {
            pending.remove(id)
            throw LspException(e.message ?: "Could not send to the server.")
        }
        if (!p.done.await(timeoutMs, TimeUnit.MILLISECONDS)) {
            pending.remove(id)
            runCatching { notify("\$/cancelRequest", mapOf("id" to id)) }
            throw LspException("The server did not answer $method in time.")
        }
        p.error?.let { throw it }
        return p.result
    }

    /** Sends a message that wants no answer. */
    fun notify(method: String, params: Any?) {
        if (ended) throw LspException("The connection is closed.")
        try {
            send(mapOf("jsonrpc" to "2.0", "method" to method, "params" to params))
        } catch (e: IOException) {
            throw LspException(e.message ?: "Could not send to the server.")
        }
    }

    override fun close() {
        closedOnPurpose = true
        runCatching { closer.close() }
    }

    companion object {
        /** Opens a connection to [host]:[port], waiting at most [timeoutMs]. Throws [LspException] with a plain sentence when it fails. */
        fun open(host: String, port: Int, timeoutMs: Int = LspTuning.current.connectMs): LspConnection {
            val socket = Socket()
            try {
                val address = InetSocketAddress(host, port)
                if (address.isUnresolved) throw LspException("Could not find $host.")
                socket.tcpNoDelay = true
                socket.connect(address, timeoutMs)
            } catch (e: LspException) {
                runCatching { socket.close() }
                throw e
            } catch (e: java.net.SocketTimeoutException) {
                runCatching { socket.close() }
                throw LspException("$host:$port did not answer.")
            } catch (e: IOException) {
                runCatching { socket.close() }
                throw LspException("Could not connect to $host:$port (${e.message ?: "refused"}).")
            }
            return LspConnection(socket.getInputStream(), socket.getOutputStream(), socket).also { it.start() }
        }

        /**
         * A connection over [source] (what the server writes) and [sink] (what it reads), for a server the app started
         * itself. [closer] is called when the connection ends, to stop the server's side.
         */
        fun overStreams(source: InputStream, sink: OutputStream, closer: Closeable): LspConnection =
            LspConnection(source, sink, closer).also { it.start() }
    }
}
