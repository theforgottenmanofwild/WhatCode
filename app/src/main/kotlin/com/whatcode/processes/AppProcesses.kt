package com.whatcode.processes

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.whatcode.lsp.LspInstalls
import com.whatcode.debug.DebugHost
import com.whatcode.lsp.ServerJobs
import com.whatcode.tasks.TaskRunner
import com.whatcode.terminal.JobClient
import com.whatcode.terminal.SessionState
import com.whatcode.terminal.TerminalHub
import com.whatcode.terminal.TerminalSession
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The one registry of the app: what the app itself runs is registered here, and the terminal server's list is added. */
object AppProcesses {

    private val main = Handler(Looper.getMainLooper())
    private val numbers = AtomicInteger()
    private var appContext: Context? = null

    val registry = ProcessRegistry(
        ProcFiles { path -> runCatching { File(path).readText() }.getOrNull() },
    )

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        TerminalHub.init(context)
        registry.setRemote(ServerProcesses(context.applicationContext, JobClient({ TerminalHub.currentEndpoint() })))
    }

    /** Lists a program the app started as its own child, until the returned function is called. */
    fun child(context: Context, name: String, process: Process): () -> Unit {
        init(context)
        val id = "child:" + numbers.incrementAndGet()
        val started = System.currentTimeMillis()
        registry.register(
            id,
            object : ProcessController {
                override fun terminate() = process.destroy()
                override fun kill() {
                    process.destroyForcibly()
                }
                override fun isAlive() = process.isAlive
            },
        ) {
            ProcessInfo(id, Kind.JOB, name, "WhatCode", null, started, if (process.isAlive) Status.RUNNING else Status.STOPPED)
        }
        return { registry.unregister(id) }
    }

    /** Lists the server that shows a page of [folder], until the returned function is called. [stop] closes it. */
    fun preview(context: Context, folder: String, port: Int, stop: () -> Unit): () -> Unit {
        init(context)
        val id = "preview:" + numbers.incrementAndGet()
        val started = System.currentTimeMillis()
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        registry.register(
            id,
            object : ProcessController {
                override fun terminate() {
                    running.set(false)
                    stop()
                }
                override fun kill() = terminate()
                override fun isAlive() = running.get()
            },
        ) {
            ProcessInfo(id, Kind.PREVIEW, "Preview server (port $port)", folder, null, started, if (running.get()) Status.RUNNING else Status.STOPPED)
        }
        return {
            running.set(false)
            registry.unregister(id)
        }
    }

    /**
     * Lists one of the app's own long tasks (an archive being made, say) that runs on a thread of the app, until the
     * returned function is called. [cancel] asks it to stop. While it is listed the app is kept alive in the background.
     */
    fun task(name: String, belongsTo: String, cancel: () -> Unit): () -> Unit {
        val id = com.whatcode.background.BackgroundLogic.TASK_PREFIX + numbers.incrementAndGet()
        val started = System.currentTimeMillis()
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        registry.register(
            id,
            object : ProcessController {
                override fun terminate() = cancel()
                override fun kill() = cancel()
                override fun isAlive() = running.get()
            },
        ) {
            ProcessInfo(id, Kind.JOB, name, belongsTo, null, started, if (running.get()) Status.RUNNING else Status.STOPPED)
        }
        com.whatcode.background.BackgroundKeeper.poke()
        return {
            running.set(false)
            registry.unregister(id)
            com.whatcode.background.BackgroundKeeper.poke()
        }
    }

    internal fun onMain(work: () -> Unit) {
        main.post(work)
    }
}

/** How the ids of the jobs the app starts for itself begin: project tasks and debuggers. */
private val OWN_JOBS = listOf(TaskRunner.JOB_PREFIX, DebugHost.JOB_PREFIX)

/**
 * What the terminal server runs (itself, terminal sessions, language servers, installs and git commands), with the
 * SSH shells of the terminal, and for each the way to stop it so that the rest of the app learns of it.
 */
private class ServerProcesses(private val context: Context, private val client: JobClient) : ProcessRegistry.Remote {

    private fun tabs(): List<TerminalSession> = runCatching { ArrayList(TerminalHub.sessions) }.getOrDefault(ArrayList())

    private val seenSince = HashMap<String, Long>()

    override fun list(): List<ProcessInfo> {
        val rows = runCatching { client.list() }.getOrDefault(emptyList())
        val tabs = tabs()
        val fromServer = rows.map { r ->
            val kind = when (r.kind) {
                "lsp" -> Kind.LANGUAGE_SERVER
                "install" -> Kind.INSTALL
                "terminal" -> Kind.TERMINAL
                "terminal-server" -> Kind.TERMINAL_SERVER
                "job" -> Kind.JOB
                // A project's background task is work to keep alive, like a build.
                else -> if (OWN_JOBS.any { r.id.startsWith("job:$it") }) Kind.JOB else Kind.OTHER
            }
            val tab = if (kind == Kind.TERMINAL) tabs.firstOrNull { "session:" + it.id == r.id } else null
            ProcessInfo(
                id = r.id,
                kind = kind,
                name = if (kind == Kind.TERMINAL) tab?.title ?: "Terminal session" else r.name,
                belongsTo = if (kind == Kind.TERMINAL) tab?.cwd?.ifEmpty { "Home folder" } ?: "No open tab" else r.belongsTo,
                identity = if (r.pid > 0) Identity(r.pid, r.startTicks) else null,
                startedAtMs = r.startedAtMs,
                status = when {
                    r.status == "running" -> Status.RUNNING
                    r.exitCode != 0 -> Status.FAILED
                    else -> Status.STOPPED
                },
                memoryKb = r.rssKb.takeIf { it > 0 },
                hasLog = r.hasLog,
                busy = r.busy,
                canRestart = r.kind == "terminal-server" || r.kind == "lsp" && ServerJobs.of(r.id) != null,
                checkedByServer = true,
            )
        }
        val links = tabs.filter { it.isLink && it.state != SessionState.EXITED && it.state != SessionState.CLOSED }.map { tab ->
            val id = "link:" + tab.id
            val since = synchronized(seenSince) { seenSince.getOrPut(id) { System.currentTimeMillis() } }
            // What runs in a shell on another computer cannot be seen, so it is taken to be busy.
            ProcessInfo(id, Kind.TERMINAL, tab.title, "SSH shell", null, since, Status.RUNNING, busy = true)
        }
        return fromServer + links
    }

    private fun running(id: String): Boolean =
        runCatching { client.list().any { it.id == id && it.status == "running" } }.getOrDefault(false)

    private fun closeTab(sessionId: String) {
        AppProcesses.onMain { TerminalHub.sessions.firstOrNull { it.id == sessionId }?.let { TerminalHub.close(it) } }
    }

    override fun controller(id: String): ProcessController? = when {
        id == "server" -> object : ProcessController {
            override fun terminate() = AppProcesses.onMain { TerminalHub.stopServer() }
            override fun kill() = terminate()
            override fun isAlive() = TerminalHub.runningVersion() != null
            override fun restart(): Boolean {
                AppProcesses.onMain { TerminalHub.ensureServer(restart = true) {} }
                return true
            }
        }
        id.startsWith("link:") -> object : ProcessController {
            override fun terminate() = closeTab(id.removePrefix("link:"))
            override fun kill() = terminate()
            override fun isAlive() = tabs().any { "link:" + it.id == id && it.state != SessionState.CLOSED }
        }
        id.startsWith("session:") -> object : ProcessController {
            val session = id.removePrefix("session:")
            override fun terminate() {
                if (tabs().any { it.id == session }) closeTab(session) else runCatching { client.stop(id, false) }
            }
            override fun kill() {
                runCatching { client.stop(id, true) }
                closeTab(session)
            }
            override fun isAlive() = running(id)
        }
        id.startsWith("job:") -> object : ProcessController {
            private fun stopJob(force: Boolean) {
                val server = ServerJobs.of(id)
                val install = if (id.startsWith("job:install-")) LspInstalls.jobWithServerId(context, id) else null
                // The owner is told first, so that the end is not taken for a crash or a failure.
                server?.servers?.stop(server.key)
                if (install != null) LspInstalls.cancel(context, install)
                if (force || server == null && install == null) runCatching { client.stop(id, force) }
            }
            override fun terminate() = stopJob(false)
            override fun kill() = stopJob(true)
            override fun isAlive() = running(id)
            override fun restart(): Boolean {
                val server = ServerJobs.of(id) ?: return false
                // The old process goes first, so there are never two for one project.
                server.servers.stop(server.key)
                val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                while (running(id) && System.nanoTime() < end) Thread.sleep(100)
                server.servers.restart(server.key)
                return true
            }
            override fun log(): String? = runCatching { client.log(id) }.getOrNull()
        }
        else -> null
    }
}
