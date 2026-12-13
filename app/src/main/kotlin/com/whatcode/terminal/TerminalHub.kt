package com.whatcode.terminal

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.whatcode.run.ShellQuote
import com.whatcode.settings.TerminalSettings
import com.whatcode.settings.ValueStore
import java.io.IOException
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/** The saved preferences behind [TerminalSettings]. */
fun terminalSettings(context: Context): TerminalSettings {
    val prefs = context.applicationContext.getSharedPreferences(TerminalSettings.FILE, Context.MODE_PRIVATE)
    return TerminalSettings(object : ValueStore {
        override fun get(key: String): Any? = prefs.all[key]
        override fun put(key: String, value: Any?) {
            val e = prefs.edit()
            when (value) {
                null -> e.remove(key)
                is Boolean -> e.putBoolean(key, value)
                is Int -> e.putInt(key, value)
                else -> e.putString(key, value.toString())
            }
            e.apply()
        }
    })
}

/**
 * The terminal's tabs and its server, kept for as long as the app's process lives, so that no screen change or
 * rebuilt screen loses a session or its scrollback. The list of tabs and the server's address are also saved, so a
 * new process finds the sessions the server kept. Everything here is called on the main thread unless it says not.
 */
object TerminalHub {

    interface Ui {
        fun tabsChanged()
        fun screenChanged(session: TerminalSession)
        fun bell(session: TerminalSession)
    }

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor { Thread(it, "terminal-server").apply { isDaemon = true } }

    val sessions = ArrayList<TerminalSession>()
    var active = 0
        private set
    val current: TerminalSession? get() = sessions.getOrNull(active)

    @Volatile var ui: Ui? = null

    /** Why the server did not start the last time, in plain words, or null. */
    @Volatile var lastError: String? = null
        private set

    @Volatile private var endpoint: Endpoint? = null
    @Volatile private var localProcess: Process? = null
    @Volatile private var stopped = false
    private var lastRevival = 0L

    private val state get() = app.getSharedPreferences("terminal_state", Context.MODE_PRIVATE)
    val settings: TerminalSettings get() = terminalSettings(app)
    val bridge: TermuxBridge get() = TermuxBridge(app)

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        com.whatcode.git.NativeGitBackend.globalConfigFile = java.io.File(BuiltinEnv.homeDir(app), ".gitconfig")
        val port = state.getInt("port", 0)
        val token = state.getString("token", null)
        if (port != 0 && token != null) endpoint = Endpoint(port, token)
        for (row in state.getString("tabs", "").orEmpty().split('\n')) {
            if (row.isEmpty()) continue
            sessions.add(session(row.substringBefore('\t'), row.substringAfter('\t', "")))
        }
        active = state.getInt("active", 0).coerceIn(0, maxOf(sessions.size - 1, 0))
    }

    fun shippedVersion(): String = app.assets.open("${ServerFiles.DIR}/VERSION").use { it.readBytes().toString(Charsets.UTF_8).trim() }

    /** Where the server listens and the secret it wants, or null while none is known. Any thread. */
    fun currentEndpoint(): Endpoint? = endpoint

    // ------------------------------------------------------------------ tabs

    private val listener = object : TerminalSession.Listener {
        override fun screenChanged(session: TerminalSession) {
            ui?.screenChanged(session)
        }

        override fun stateChanged(session: TerminalSession) = tabsChanged()
        override fun titleChanged(session: TerminalSession) = tabsChanged()
        override fun bell(session: TerminalSession) {
            main.post { ui?.bell(session) }
        }

        override fun unreachable(session: TerminalSession) {
            main.post { revive() }
        }
    }

    private fun tabsChanged() {
        main.post { ui?.tabsChanged() }
    }

    private fun session(id: String, cwd: String) =
        TerminalSession(id, cwd, { settings.shell }, { endpoint }, settings.scrollback, listener)

    private fun saveTabs() {
        state.edit()
            .putString("tabs", sessions.filter { !it.isLink }.joinToString("\n") { "${it.id}\t${it.cwd}" })
            .putInt("active", active)
            .apply()
    }

    fun newTab(cwd: String): TerminalSession {
        val s = session(UUID.randomUUID().toString(), cwd.filter { it >= ' ' })
        sessions.add(s)
        active = sessions.lastIndex
        saveTabs()
        stopped = false
        s.start()
        tabsChanged()
        return s
    }

    /** A tab with a shell that is not in Termux (an SSH shell), named [label]. It is not kept for the next start. */
    fun newLinkTab(link: ShellLink, label: String): TerminalSession {
        val s = TerminalSession(UUID.randomUUID().toString(), "", { settings.shell }, { endpoint }, settings.scrollback, listener, link)
        s.label = label
        sessions.add(s)
        active = sessions.lastIndex
        s.start()
        tabsChanged()
        return s
    }

    /** The tab Run used last, so that the next Run goes to the same place. */
    private var runSession: TerminalSession? = null

    /**
     * Runs [command] in [dir] in the Run tab: the one Run used last while it is still open (a program running in it is
     * stopped first), else a new tab. The tab is shown by the screen that calls this.
     */
    fun runIn(dir: String, command: String, after: String = ""): TerminalSession {
        val then = if (after.isEmpty()) "" else "; $after"
        val typed = "clear; cd ${ShellQuote.word(dir)} && ${ShellQuote.oneLine(command)}$then\r".toByteArray()
        com.whatcode.background.BackgroundKeeper.noteRun(app, dir, command)
        val old = runSession?.takeIf { it in sessions && it.state != SessionState.EXITED && it.state != SessionState.CLOSED }
        if (old != null) {
            select(sessions.indexOf(old))
            old.outputTap = null // whoever read the last command's output is done with it
            old.send(byteArrayOf(3)) // Ctrl+C for what is running
            main.postDelayed({ old.sendWhenConnected(typed) }, 400)
            return old
        }
        val tab = newTab(dir)
        runSession = tab
        tab.sendWhenConnected(typed)
        return tab
    }

    fun select(i: Int) {
        if (i !in sessions.indices) return
        active = i
        saveTabs()
        tabsChanged()
    }

    fun close(session: TerminalSession) {
        val i = sessions.indexOf(session)
        if (i < 0) return
        val connected = session.state == SessionState.CONNECTED
        val at = endpoint
        session.close()
        // With no connection the server still holds the shell: connect once only to end it.
        if (!session.isLink && !connected && at != null && session.state != SessionState.EXITED) {
            Thread {
                runCatching {
                    val ws = WebSocket.connect(at.port, SessionProtocol.path(at.token, session.id, 80, 24, "", "", null))
                    ws.sendText(SessionProtocol.CLOSE)
                    ws.close()
                }
            }.start()
        }
        sessions.removeAt(i)
        if (active > i || active >= sessions.size) active = maxOf(active - 1, 0)
        saveTabs()
        tabsChanged()
    }

    /** Connects every tab that is not connected, starting the server if it has to. */
    fun resume() {
        stopped = false
        sessions.filter { !it.isLink }.forEach { it.start() }
    }

    fun applyScrollback() = sessions.forEach { it.setScrollback(settings.scrollback) }

    // ------------------------------------------------------------------ the server

    /** The version of the running server, or null when none answers. Not for the main thread. */
    fun runningVersion(): String? = serverStatus()?.version

    /** How many shells the running server holds, or null when none answers. Not for the main thread. */
    fun runningSessions(): Int? = serverStatus()?.sessions

    private fun serverStatus(): SessionProtocol.Status? {
        val at = endpoint ?: return null
        return try {
            val r = LocalHttp.request(at.port, "GET", "/status", at.token)
            if (r.status == 200) SessionProtocol.status(r.body) else null
        } catch (_: IOException) {
            null
        }
    }

    /** A tab lost the server: start it again, at most once in half a minute, unless the person stopped it. */
    private fun revive() {
        val now = System.currentTimeMillis()
        if (stopped || !settings.enabled || now - lastRevival < 30_000) return
        if (settings.backend == TerminalSettings.Backend.TERMUX && (!bridge.installed() || !bridge.permissionGranted())) return
        lastRevival = now
        ensureServer {}
    }

    /** Switches between Built-in (Alpine) and Termux backends, stopping any running server first. */
    fun switchBackend(backend: TerminalSettings.Backend, done: () -> Unit = {}) {
        if (settings.backend == backend) {
            done()
            return
        }
        stopServer {
            settings.backend = backend
            lastError = null
            done()
        }
    }

    /**
     * Makes sure a server is running, after the checks: copies the program into Termux when the app ships a newer one
     * (or [reinstall] asks for it), starts it and connects the tabs. [done] gets null on success, else what failed.
     */
    fun ensureServer(reinstall: Boolean = false, restart: Boolean = false, done: (CheckOutcome.Failed?) -> Unit) {
        stopped = false
        work.execute {
            val failure = try {
                startServer(reinstall, restart)
            } catch (e: Exception) {
                CheckOutcome.Failed(TermuxProblem.RUN_FAILED, e.message.orEmpty())
            }
            lastError = failure?.let { "${it.problem.explanation} ${it.detail}".trim() }
            main.post {
                if (failure == null) sessions.filter { !it.isLink }.forEach { it.reconnect() }
                ui?.tabsChanged()
                done(failure)
            }
        }
    }

    private fun startServer(reinstall: Boolean, restart: Boolean): CheckOutcome.Failed? {
        val shipped = shippedVersion()
        val running = serverStatus()
        // A server that is older than the app's stays while it holds shells; Update and Restart replace it.
        if (running != null && !reinstall && !restart && (running.version == shipped || running.sessions > 0)) return null
        if (settings.backend == TerminalSettings.Backend.BUILTIN) {
            return startBuiltinServer(reinstall, running != null)
        }
        val outcome = TermuxChecks.run(bridge)
        if (outcome is CheckOutcome.Failed) return outcome
        outcome as CheckOutcome.Ready
        if (running != null) shutdown()
        if (reinstall || ServerFiles.needsCopy(outcome.installed, shipped)) {
            install(outcome.arch, shipped)?.let { return it }
        }
        var why = ""
        repeat(2) {
            val at = Endpoint(20000 + SecureRandom().nextInt(40000), ServerFiles.newToken())
            val ended = AtomicReference<RunResult>()
            bridge.start(ServerFiles.BINARY, ServerFiles.startArguments(at, settings.keepSeconds)) { r -> ended.set(r) }
            endpoint = at
            for (i in 0 until 40) {
                Thread.sleep(200)
                if (runningVersion() != null) {
                    state.edit().putInt("port", at.port).putString("token", at.token).apply()
                    return null
                }
                if (ended.get() != null) break
            }
            why = ended.get()?.let { r -> r.errorMessage.ifBlank { r.stderr.trim() } } ?: "It did not answer in time."
            endpoint = null
        }
        return CheckOutcome.Failed(TermuxProblem.RUN_FAILED, "The server would not start. $why")
    }

    private fun startBuiltinServer(reinstall: Boolean, wasRunning: Boolean): CheckOutcome.Failed? {
        if (wasRunning) shutdown()
        if (reinstall || !BuiltinEnv.isInstalled(app)) {
            try {
                BuiltinEnv.install(app, force = reinstall)
            } catch (e: Exception) {
                return CheckOutcome.Failed(
                    TermuxProblem.RUN_FAILED,
                    "Setting up built-in Alpine Linux failed: ${e.message ?: "unknown error"}",
                )
            }
        }
        var why = ""
        repeat(2) {
            val at = Endpoint(20000 + SecureRandom().nextInt(40000), ServerFiles.newToken())
            val proc = try {
                BuiltinEnv.startServer(app, at, settings.keepSeconds)
            } catch (e: Exception) {
                why = e.message ?: "Could not launch built-in server."
                return@repeat
            }
            localProcess = proc
            endpoint = at
            for (i in 0 until 40) {
                Thread.sleep(100)
                if (runningVersion() != null) {
                    state.edit().putInt("port", at.port).putString("token", at.token).apply()
                    return null
                }
                if (!proc.isAlive) break
            }
            why = if (!proc.isAlive) "Built-in server exited with code ${proc.exitValue()}." else "It did not answer in time."
            runCatching { proc.destroyForcibly() }
            localProcess = null
            endpoint = null
        }
        return CheckOutcome.Failed(TermuxProblem.RUN_FAILED, "The built-in server would not start. $why")
    }

    private fun install(arch: String, version: String): CheckOutcome.Failed? {
        val program = app.assets.open("${ServerFiles.DIR}/$arch/wcterm").use { it.readBytes() }
        OneShotServer(program).use { server ->
            val serving = Thread { server.serve() }.apply { start() }
            val r = bridge.runAndWait(ServerFiles.installScript(server.baseUrl, version), 100)
            server.close()
            serving.join(1000)
            if (r == null) return CheckOutcome.Failed(TermuxProblem.NO_ANSWER)
            if (r.error != -1 || r.exitCode != 0) {
                return CheckOutcome.Failed(
                    TermuxProblem.RUN_FAILED, "Installing the server failed. " + r.stderr.trim().ifBlank { r.errorMessage },
                )
            }
        }
        return null
    }

    private fun shutdown() {
        val at = endpoint
        if (at != null) runCatching { LocalHttp.request(at.port, "POST", "/shutdown", at.token) }
        endpoint = null
        localProcess?.let { proc ->
            runCatching {
                if (proc.isAlive) {
                    Thread.sleep(150)
                    if (proc.isAlive) proc.destroy()
                }
            }
            localProcess = null
        }
    }

    /** Stops the server and with it every shell; the tabs go too. */
    fun stopServer(done: () -> Unit = {}) {
        stopped = true
        sessions.forEach { it.close() }
        sessions.clear()
        active = 0
        saveTabs()
        tabsChanged()
        work.execute {
            shutdown()
            main.post(done)
        }
    }

    fun closeAllSessions(done: () -> Unit) {
        val at = endpoint
        sessions.forEach { it.close() }
        sessions.clear()
        active = 0
        saveTabs()
        tabsChanged()
        work.execute {
            if (at != null) runCatching { LocalHttp.request(at.port, "POST", "/close-all", at.token) }
            main.post(done)
        }
    }

    /** Tells a running server how long to keep shells nobody is connected to. */
    fun applyKeep() {
        val at = endpoint ?: return
        val seconds = settings.keepSeconds
        work.execute { runCatching { LocalHttp.request(at.port, "POST", "/config", at.token, SessionProtocol.keep(seconds)) } }
    }
}
