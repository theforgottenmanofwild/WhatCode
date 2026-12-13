package com.whatcode.git

import com.whatcode.terminal.Endpoint
import com.whatcode.terminal.FsClient
import com.whatcode.terminal.WebSocket
import com.whatcode.terminal.WebSocketRefused
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * The app's side of the terminal server's git view: WebSockets to `/git`, each carrying one request at a time on a
 * thread of its own, so the main thread never waits for git. There are two lanes, so that a push that takes a minute
 * does not hold up the status or the log: the network commands (fetch, pull, push, clone) and the install go on the
 * slow lane, everything else on the quick one. Every method returns at once and calls its callback on a worker thread
 * (the caller posts to the main thread). A connection is made when a request needs it, is made again when it sat idle,
 * and is ended after a few seconds of nothing, so that the server is not kept busy for no reason.
 */
class GitClient(
    private val endpoint: () -> Endpoint?,
    private val maxMessage: Long = FsClient.MAX_MESSAGE,
    /** True when git for the folder (null: no folder in particular) runs in the app rather than in the server. */
    private val useNative: (String?) -> Boolean = { cwd -> cwd == null || GitAccess.appCanReach(cwd) },
    /** Told of a network command (name, folder, how to cancel) as it starts; what it returns is called when it ends. */
    private val track: (String, String, () -> Unit) -> () -> Unit = { _, _, _ -> {} },
) {
    private val quick = Lane("git-quick")
    private val slow = Lane("git-slow")
    private val idle: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { Thread(it, "git-idle").apply { isDaemon = true } }
    private val nativeCancel = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Whether git can run for [cwd] (null: in the app), and which git it is. */
    fun probe(cwd: String? = null, done: (GitResult<GitProbe>) -> Unit) {
        if (useNative(cwd)) {
            quick.async(done) { GitResult.Ok(NativeGitBackend.probe()) }
            return
        }
        quick.async(done) { quick.ask(30, { GitProtocol.op(it, "probe") }, null).then(GitProtocol::probe) }
    }

    /** Which long operation the repository at [cwd] is in the middle of. */
    fun state(cwd: String, done: (GitResult<GitOpState>) -> Unit) {
        if (useNative(cwd)) {
            quick.async(done) { GitResult.Ok(NativeGitBackend.state(cwd)) }
            return
        }
        quick.async(done) { quick.ask(30, { GitProtocol.op(it, "state", cwd) }, null).then(GitProtocol::state) }
    }

    /** Installs git (and OpenSSH with [ssh]) with Termux's package manager; [onLog] gets what it prints. */
    fun install(onLog: (String) -> Unit, ssh: Boolean = false, done: (GitResult<Unit>) -> Unit) =
        slow.async(done) { slow.ask(1230, { GitProtocol.op(it, "install", ssh = ssh) }, onLog).then { }}

    /** Runs git with [args] in [cwd]. [onLog] gets git's progress while it runs, when [options] ask for it. */
    fun run(
        cwd: String,
        args: List<String>,
        options: GitRunOptions = GitRunOptions(),
        onLog: ((String) -> Unit)? = null,
        done: (GitResult<GitOutput>) -> Unit,
    ) {
        val lane = if (GitCommands.isNetwork(args)) slow else quick
        if (useNative(cwd)) {
            val cancelFlag = if (lane === slow) {
                nativeCancel.set(false)
                nativeCancel
            } else {
                java.util.concurrent.atomic.AtomicBoolean(false)
            }
            lane.async(done) { tracked(lane === slow, cwd, args) { NativeGitBackend.run(cwd, args, options, onLog, cancelFlag) } }
            return
        }
        val timeout = if (options.timeoutSec > 0) options.timeoutSec else DEFAULT_TIMEOUT
        lane.async(done) {
            tracked(lane === slow, cwd, args) {
                lane.ask(timeout, { GitProtocol.run(it, cwd, args, options) }, onLog).then(GitProtocol::output)
            }
        }
    }

    private fun <T> tracked(network: Boolean, cwd: String, args: List<String>, block: () -> T): T {
        if (!network) return block()
        val release = track("git " + args.first(), cwd) { cancelNetwork() }
        try {
            return block()
        } finally {
            release()
        }
    }

    /** True when git for [cwd] needs the terminal server, because the app cannot open that folder itself. */
    fun needsServer(cwd: String): Boolean = !useNative(cwd)

    /** Stops the network command that is running; its answer is a `cancelled` failure. */
    fun cancelNetwork() {
        nativeCancel.set(true)
        slow.cancel()
    }

    /** Ends the connections. A later request opens new ones. */
    fun close() {
        quick.close()
        slow.close()
    }

    /** Ends the connections and the threads, for good. */
    fun shutdown() {
        close()
        quick.stop()
        slow.stop()
        idle.shutdown()
    }

    private fun <T> GitResult<GitMessage.Reply>.then(parse: (GitMessage.Reply) -> T?): GitResult<T> = when (this) {
        is GitResult.Failed -> this
        is GitResult.Ok -> parse(value)?.let { GitResult.Ok(it) } ?: GitResult.Failed(GitFailure("protocol", "Unreadable answer"))
    }

    private inner class Lane(name: String) {
        private val work = Executors.newSingleThreadExecutor { Thread(it, name).apply { isDaemon = true } }

        // Only the worker thread changes these; the idle timer and cancel only read them.
        private var socket: WebSocket? = null
        private var next = 1L

        @Volatile private var open: WebSocket? = null
        @Volatile private var cancelled = false
        @Volatile private var busy = false
        @Volatile private var lastUsed = 0L

        fun <T> async(done: (GitResult<T>) -> Unit, block: () -> GitResult<T>) {
            try {
                work.execute {
                    val result = try {
                        block()
                    } catch (e: RuntimeException) {
                        GitResult.Failed(GitFailure("failed", e.message.orEmpty()))
                    }
                    done(result)
                    try {
                        idle.schedule({ closeIfIdle() }, IDLE_MS, TimeUnit.MILLISECONDS)
                    } catch (_: RejectedExecutionException) {
                    }
                }
            } catch (_: RejectedExecutionException) {
                done(GitResult.Failed(GitFailure("failed", "The git view was shut down")))
            }
        }

        private fun closeIfIdle() {
            if (!busy && System.currentTimeMillis() - lastUsed >= IDLE_MS) close()
        }

        /** One request and its answer; a transport problem or an answer that says no is a failure. Worker thread only. */
        fun ask(timeoutSec: Int, build: (Long) -> String, onLog: ((String) -> Unit)?): GitResult<GitMessage.Reply> {
            cancelled = false
            busy = true
            try {
                return exchange(timeoutSec, build, onLog)
            } finally {
                lastUsed = System.currentTimeMillis()
                busy = false
            }
        }

        private fun exchange(timeoutSec: Int, build: (Long) -> String, onLog: ((String) -> Unit)?): GitResult<GitMessage.Reply> {
            var attempt = 0
            while (true) {
                try {
                    val ws = socketForUse()
                    ws.setReadTimeout((timeoutSec + 30) * 1000)
                    val id = next++
                    try {
                        ws.sendText(build(id))
                    } catch (e: IOException) {
                        // Nothing reached the server over a connection it had closed: it is safe to try again.
                        drop()
                        if (attempt++ == 0 && !cancelled) continue
                        throw e
                    }
                    while (true) {
                        val message = ws.read() ?: throw IOException("The connection closed")
                        if (message.binary) continue
                        when (val m = GitProtocol.parse(message.data.toString(Charsets.UTF_8))) {
                            null -> continue
                            is GitMessage.Log -> if (m.id == id) onLog?.invoke(m.text)
                            is GitMessage.Reply -> if (m.id == id) {
                                return if (m.ok) GitResult.Ok(m) else GitResult.Failed(m.failure ?: GitFailure("failed", ""))
                            }
                        }
                    }
                } catch (e: WebSocketRefused) {
                    drop()
                    // A server with no git view answers the upgrade with "not found"; a wrong secret is "forbidden".
                    val code = if (e.status == 404) "old" else "offline"
                    return GitResult.Failed(GitFailure(code, e.message.orEmpty()))
                } catch (e: IOException) {
                    drop()
                    if (cancelled) return GitResult.Failed(GitFailure("cancelled", "Cancelled"))
                    return GitResult.Failed(GitFailure("offline", e.message.orEmpty()))
                }
            }
        }

        private fun socketForUse(): WebSocket {
            // A connection that sat unused may have been closed by the server, and a request must never be sent twice.
            if (socket != null && System.currentTimeMillis() - lastUsed > STALE_MS) drop()
            return socket ?: connect()
        }

        private fun connect(): WebSocket {
            val at = endpoint() ?: throw IOException("The server is not running")
            val ws = WebSocket.connect(at.port, GitProtocol.path(at.token), maxMessage = maxMessage)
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

        fun cancel() {
            cancelled = true
            val ws = open
            if (ws != null) Thread { runCatching { ws.close() } }.start()
        }

        fun close() {
            val ws = open
            open = null
            if (ws != null) Thread { runCatching { ws.close() } }.start()
        }

        fun stop() {
            work.shutdown()
        }
    }

    companion object {
        /** Seconds git may take when a request does not say; the server stops it after that. */
        const val DEFAULT_TIMEOUT = 120
        private const val STALE_MS = 10_000L
        private const val IDLE_MS = 15_000L
    }
}
