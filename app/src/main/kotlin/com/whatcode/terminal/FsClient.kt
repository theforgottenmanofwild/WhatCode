package com.whatcode.terminal

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/** What a request to the file view came to. */
sealed class FsResult<out T> {
    class Ok<T>(val value: T) : FsResult<T>()
    class Failed(val failure: FsFailure) : FsResult<Nothing>()
}

/** The first [data] bytes of a file of [size] bytes; [complete] is false when the file goes on past them. */
class FsFileBytes(val data: ByteArray, val size: Long, val complete: Boolean)

/**
 * The app's side of the terminal server's file view: one WebSocket to `/fs`, one request at a time, all on a thread of
 * its own, so the main thread never waits for the network. Every method returns at once and calls [done] on that
 * worker thread (the caller posts to the main thread). The connection is made when the first request needs it and is
 * made again, once, if it was lost; [close] ends it, and a later request opens a new one.
 */
class FsClient(
    private val endpoint: () -> Endpoint?,
    private val maxMessage: Long = MAX_MESSAGE,
) {
    private val work = Executors.newSingleThreadExecutor { Thread(it, "termux-files").apply { isDaemon = true } }

    // Only the worker thread uses these two.
    private var socket: WebSocket? = null
    private var next = 1L

    @Volatile private var open: WebSocket? = null

    /** Where Termux lives: its home folder, its program folder and its temporary folder. */
    fun info(done: (FsResult<FsInfo>) -> Unit) = async(done) { ask("info").then(FsProtocol::info) }

    fun list(path: String, done: (FsResult<FsListing>) -> Unit) = async(done) { ask("list", path).then(FsProtocol::listing) }

    fun stat(path: String, done: (FsResult<FsStat>) -> Unit) = async(done) { ask("stat", path).then(FsProtocol::stat) }

    /**
     * The first [limit] bytes of the file at [path], fetched in pieces. Setting [cancelled] stops it between two pieces
     * (the answer is then a `cancelled` failure).
     */
    fun read(path: String, limit: Long, cancelled: AtomicBoolean, done: (FsResult<FsFileBytes>) -> Unit) =
        async(done) { readPieces(path, limit, cancelled) }

    private fun readPieces(path: String, limit: Long, cancelled: AtomicBoolean): FsResult<FsFileBytes> {
        val all = ByteArrayOutputStream()
        var offset = 0L
        while (true) {
            if (cancelled.get()) return FsResult.Failed(FsFailure("cancelled", "Cancelled"))
            val want = minOf(PIECE, limit - offset)
            val piece = when (val r = ask("read", path, offset, want).then(FsProtocol::chunk)) {
                is FsResult.Failed -> return r
                is FsResult.Ok -> r.value
            }
            all.write(piece.data)
            offset += piece.length
            // An empty piece ends it too, so a file that shrank while it was read cannot keep this going.
            if (piece.eof || piece.length == 0 || offset >= limit) {
                return FsResult.Ok(FsFileBytes(all.toByteArray(), piece.size, piece.eof || offset >= piece.size))
            }
        }
    }

    /** Ends the connection, which the server then no longer counts as a client. A later request opens a new one. */
    fun close() {
        val ws = open
        open = null
        if (ws != null) Thread { runCatching { ws.close() } }.start()
    }

    /** Ends the connection and the thread, for good. */
    fun shutdown() {
        close()
        work.shutdown()
    }

    private fun <T> async(done: (FsResult<T>) -> Unit, block: () -> FsResult<T>) {
        try {
            work.execute {
                val result = try {
                    block()
                } catch (e: RuntimeException) {
                    FsResult.Failed(FsFailure("failed", e.message.orEmpty()))
                }
                done(result)
            }
        } catch (_: RejectedExecutionException) {
            done(FsResult.Failed(FsFailure("failed", "The file view was shut down")))
        }
    }

    /** One request and its answer; a transport problem or an answer that says no is a failure. Worker thread only. */
    private fun ask(op: String, path: String = "", offset: Long = 0, length: Long = 0): FsResult<FsReply> {
        var retried = false
        while (true) {
            try {
                val ws = socket ?: connect()
                val id = next++
                ws.sendText(FsProtocol.request(id, op, path, offset, length))
                while (true) {
                    val message = ws.read() ?: throw IOException("The connection closed")
                    if (message.binary) continue
                    val reply = FsProtocol.parse(message.data.toString(Charsets.UTF_8)) ?: continue
                    if (reply.id != id) continue
                    return if (reply.ok) FsResult.Ok(reply) else FsResult.Failed(reply.failure ?: FsFailure("failed", ""))
                }
            } catch (e: WebSocketRefused) {
                drop()
                // A server with no file view answers the upgrade with "not found"; a wrong secret is "forbidden".
                val code = if (e.status == 404) "old" else "offline"
                return FsResult.Failed(FsFailure(code, e.message.orEmpty()))
            } catch (e: IOException) {
                drop()
                // A connection that sat unused may have been closed by the server: try once on a new one.
                if (retried || e is NoServer) return FsResult.Failed(FsFailure("offline", e.message.orEmpty()))
                retried = true
            }
        }
    }

    private class NoServer : IOException("The server is not running")

    private fun connect(): WebSocket {
        val at = endpoint() ?: throw NoServer()
        val ws = WebSocket.connect(at.port, FsProtocol.path(at.token), maxMessage = maxMessage)
        ws.setReadTimeout(READ_TIMEOUT_MS)
        socket = ws
        open = ws
        return ws
    }

    private fun drop() {
        val ws = socket
        socket = null
        open = null
        if (ws != null) runCatching { ws.close() }
    }

    private fun <T> FsResult<FsReply>.then(parse: (FsReply) -> T?): FsResult<T> = when (this) {
        is FsResult.Failed -> this
        is FsResult.Ok -> parse(value)?.let { FsResult.Ok(it) } ?: FsResult.Failed(FsFailure("protocol", "Unreadable answer"))
    }

    companion object {
        /** A folder of 20 000 things (the most the server lists) is about 5 MB of text. */
        const val MAX_MESSAGE = 32L * 1024 * 1024

        /** The size of one piece of a file asked for; the server may give less. */
        const val PIECE = 256L * 1024

        const val READ_TIMEOUT_MS = 30_000
    }
}
