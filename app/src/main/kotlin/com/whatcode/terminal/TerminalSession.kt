package com.whatcode.terminal

import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

enum class SessionState { CONNECTING, CONNECTED, DISCONNECTED, EXITED, CLOSED }

/**
 * One tab: its screen and its connection to the shell the server keeps. A thread of its own reads and parses the
 * output, so the main thread never does; another one writes. When the connection drops it tries again, waiting longer
 * each time, and asks only for the output it has not had.
 */
class TerminalSession(
    val id: String,
    val cwd: String,
    private val shell: () -> String,
    private val endpoint: () -> Endpoint?,
    scrollback: Int,
    private val listener: Listener,
    /** A shell that is not in Termux (SSH); then there is no server, and a dropped shell is not started again alone. */
    private val link: ShellLink? = null,
) {
    /** True for a shell that is not the one in Termux. */
    val isLink: Boolean get() = link != null

    /** The name of a tab that has no title of its own, for a [link] shell. */
    var label: String? = null

    /** All of these may be called from a background thread. */
    interface Listener {
        fun screenChanged(session: TerminalSession)
        fun stateChanged(session: TerminalSession)
        fun titleChanged(session: TerminalSession)
        fun bell(session: TerminalSession)

        /** The server could not be reached; the owner may start it again. */
        fun unreachable(session: TerminalSession) {}
    }

    private var scrollbackLines = scrollback
    private var cols = 80
    private var rows = 24

    @Volatile private var replayUntil = 0L
    @Volatile private var received = 0L
    @Volatile private var socket: WebSocket? = null
    @Volatile private var running = false
    private var everConnected = false
    private val wake = Object()
    private var woken = false
    private val backoff = Backoff()
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "terminal-write").apply { isDaemon = true } }

    @Volatile var state = SessionState.DISCONNECTED
        private set

    @Volatile var lastError: String? = null
        private set

    @Volatile var emulator: TerminalEmulator = newEmulator()
        private set

    val title: String get() = emulator.title.ifBlank { label ?: "Terminal" }

    /** Also given everything the shell prints, on the reading thread; a task reads it for problems. */
    @Volatile var outputTap: ((ByteArray) -> Unit)? = null

    private fun newEmulator(): TerminalEmulator {
        // Answers to questions found in replayed output were given when it was new; giving them again would type them.
        val e = TerminalEmulator(cols, rows, scrollbackLines) { if (received >= replayUntil) send(it) }
        e.onTitleChanged = { listener.titleChanged(this) }
        e.onBell = { if (received >= replayUntil) listener.bell(this) }
        return e
    }

    fun setScrollback(lines: Int) {
        scrollbackLines = lines
        emulator.scrollbackLimit = lines
    }

    @Synchronized
    fun start() {
        if (running || state == SessionState.CLOSED || state == SessionState.EXITED) return
        running = true
        Thread({ loop() }, "terminal-read").apply { isDaemon = true }.start()
    }

    private fun runLinkLoop(l: ShellLink) {
        try {
            setState(SessionState.CONNECTING)
            try {
                l.open(cols, rows)
                lastError = null
                setState(SessionState.CONNECTED)
                flushPending()
                listener.screenChanged(this)
                val buffer = ByteArray(8192)
                while (running) {
                    val n = l.read(buffer)
                    if (n < 0) break
                    val chunk = buffer.copyOf(n)
                    emulator.feed(chunk)
                    outputTap?.invoke(chunk)
                    listener.screenChanged(this)
                }
                if (running) emulator.feed("\r\n[The shell ended. Tap Reconnect for a new one.]\r\n")
            } catch (e: Exception) {
                lastError = e.message
                if (running) emulator.feed("\r\n[${e.message ?: "The connection failed."} Tap Reconnect to try again.]\r\n")
            }
            runCatching { l.close() }
            listener.screenChanged(this)
        } finally {
            running = false
            if (state != SessionState.CLOSED) setState(SessionState.DISCONNECTED)
        }
    }

    private fun loop() {
        link?.let { return runLinkLoop(it) }
        while (running) {
            val at = endpoint()
            if (at != null) {
                setState(SessionState.CONNECTING)
                try {
                    runConnection(at)
                } catch (e: IOException) {
                    lastError = e.message
                } catch (e: RuntimeException) {
                    lastError = e.message
                }
                socket?.close()
                socket = null
            }
            if (!running) break
            setState(SessionState.DISCONNECTED)
            listener.unreachable(this)
            val wait = backoff.delay()
            synchronized(wake) {
                if (!woken) wake.wait(wait)
                woken = false
            }
        }
    }

    private fun runConnection(at: Endpoint) {
        val offset = if (everConnected) received else null
        val path = SessionProtocol.path(at.token, id, cols, rows, cwd, shell(), offset)
        val ws = WebSocket.connect(at.port, path)
        socket = ws
        if (!running) return
        while (running) {
            val message = ws.read() ?: return
            if (message.binary) {
                emulator.feed(message.data)
                received += message.data.size
                outputTap?.invoke(message.data)
                listener.screenChanged(this)
                continue
            }
            when (val m = SessionProtocol.parse(message.data.toString(Charsets.UTF_8))) {
                is ServerMessage.Hello -> hello(m)
                is ServerMessage.Exit -> {
                    running = false
                    emulator.feed("\r\n[Process completed with code ${m.code}. Press Enter to close.]\r\n")
                    setState(SessionState.EXITED)
                    listener.screenChanged(this)
                }
                is ServerMessage.Failed -> {
                    lastError = m.message
                    return
                }
                else -> {}
            }
        }
    }

    internal fun hello(m: ServerMessage.Hello) {
        // Everything held is coming again (or the server started a new shell): start from an empty screen.
        if (everConnected && (m.replay == "full" || m.created)) emulator = newEmulator()
        replayUntil = if (m.created) 0 else m.total
        received = m.offset
        everConnected = true
        lastError = null
        backoff.reset()
        setState(SessionState.CONNECTED)
        resize(cols, rows, force = true)
        flushPending()
        listener.screenChanged(this)
    }

    private fun setState(s: SessionState) {
        if (state == SessionState.CLOSED || state == s) return
        state = s
        listener.stateChanged(this)
    }

    private fun write(block: (WebSocket) -> Unit) {
        try {
            writer.execute {
                val ws = socket ?: return@execute
                try {
                    block(ws)
                } catch (_: IOException) {
                    ws.close()
                }
            }
        } catch (_: RejectedExecutionException) {
            // the session was closed
        }
    }

    /** Types [bytes] into the shell. Nothing is kept while there is no connection. */
    fun send(bytes: ByteArray) {
        if (bytes.isEmpty() || state != SessionState.CONNECTED) return
        if (link != null) {
            try {
                writer.execute { try { link.write(bytes) } catch (_: Exception) {} }
            } catch (_: RejectedExecutionException) {
            }
            return
        }
        write { it.sendBinary(bytes) }
    }

    private val pending = ArrayList<ByteArray>()

    /** Types [bytes] as soon as the shell is connected: at once when it is, else when it becomes so. */
    fun sendWhenConnected(bytes: ByteArray) {
        val now = synchronized(pending) {
            if (state == SessionState.CONNECTED) true else {
                pending.add(bytes)
                false
            }
        }
        if (now) send(bytes)
    }

    /** How many typed inputs wait for the connection. */
    internal fun queued(): Int = synchronized(pending) { pending.size }

    private fun flushPending() {
        val items = synchronized(pending) { ArrayList(pending).also { pending.clear() } }
        items.forEach { send(it) }
    }

    fun resize(newCols: Int, newRows: Int, force: Boolean = false) {
        if (newCols < 1 || newRows < 1 || (!force && newCols == cols && newRows == rows)) return
        cols = newCols
        rows = newRows
        emulator.resize(newCols, newRows)
        if (state != SessionState.CONNECTED) return
        if (link != null) {
            try {
                writer.execute { try { link.resize(newCols, newRows) } catch (_: Exception) {} }
            } catch (_: RejectedExecutionException) {
            }
            return
        }
        write { it.sendText(SessionProtocol.resize(newCols, newRows)) }
    }

    /** Tries to connect now instead of waiting. */
    fun reconnect() {
        if (link != null) {
            if (state == SessionState.DISCONNECTED) start()
            return
        }
        backoff.reset()
        synchronized(wake) {
            woken = true
            wake.notifyAll()
        }
        start()
    }

    /** Ends the shell and the session. */
    fun close() {
        val ws = socket
        running = false
        state = SessionState.CLOSED
        link?.let { l -> Thread { runCatching { l.close() } }.start() }
        try {
            writer.execute {
                runCatching { ws?.sendText(SessionProtocol.CLOSE) }
                ws?.close()
            }
        } catch (_: RejectedExecutionException) {
        }
        writer.shutdown()
        synchronized(wake) { wake.notifyAll() }
    }

    /** Drops the connection without ending the shell, for when the server is being stopped. */
    fun disconnect() {
        running = false
        val ws = socket
        Thread { ws?.close() }.start()
        synchronized(wake) { wake.notifyAll() }
        setState(SessionState.DISCONNECTED)
    }
}
