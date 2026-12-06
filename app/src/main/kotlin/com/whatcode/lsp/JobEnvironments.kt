package com.whatcode.lsp

import com.whatcode.settings.TerminalSettings
import com.whatcode.terminal.JobApi
import com.whatcode.terminal.JobSpec
import com.whatcode.terminal.Proot
import com.whatcode.terminal.ServerFiles

/**
 * Turns "run this shell script" or "run this server" into the whole command the terminal server needs for the
 * environment of a backend: the built-in Linux runs it through proot with the project folders bound at their own
 * paths, Termux runs it with Termux's own shell and folders. No Android here (unit tested).
 */
interface JobEnvironment {
    fun spec(
        id: String,
        kind: String,
        name: String,
        belongsTo: String,
        command: List<String>,
        cwd: String = "",
        binds: List<String> = emptyList(),
        env: Map<String, String> = emptyMap(),
        leaseSeconds: Int = 0,
    ): JobSpec

    /** The command that runs the shell script [script] with this environment's shell. */
    fun shell(script: String): List<String>
}

class BuiltinJobEnvironment(
    private val proot: () -> Proot,
    private val hostEnv: () -> Map<String, String>,
    private val seccomp: () -> Boolean = { true },
) : JobEnvironment {

    override fun shell(script: String): List<String> = listOf("/bin/sh", "-c", script)

    override fun spec(
        id: String, kind: String, name: String, belongsTo: String, command: List<String>,
        cwd: String, binds: List<String>, env: Map<String, String>, leaseSeconds: Int,
    ): JobSpec {
        val l = proot().launch(command, cwd = cwd.ifEmpty { "/root" }, seccomp = seccomp(), hostEnv = hostEnv(), extraEnv = env, binds = binds)
        return JobSpec(id, kind, name, belongsTo, l.argv, l.env, "", leaseSeconds)
    }
}

class TermuxJobEnvironment : JobEnvironment {

    override fun shell(script: String): List<String> = listOf(ServerFiles.TERMUX_BASH, "-c", script)

    override fun spec(
        id: String, kind: String, name: String, belongsTo: String, command: List<String>,
        cwd: String, binds: List<String>, env: Map<String, String>, leaseSeconds: Int,
    ): JobSpec {
        // A server is started by name, so the first word is looked up in Termux's folders; a shell script already has a full path.
        val argv = if (command.first().startsWith("/")) command else listOf(ServerFiles.TERMUX_BASH, "-c", "exec " + command.joinToString(" ") { InstallScripts.quote(it) })
        val full = LinkedHashMap<String, String>()
        full["PREFIX"] = PREFIX
        full["HOME"] = ServerFiles.TERMUX_HOME
        full["PATH"] = "$PREFIX/bin"
        full["TMPDIR"] = "$PREFIX/tmp"
        full["LANG"] = "en_US.UTF-8"
        full["DEBIAN_FRONTEND"] = "noninteractive"
        full.putAll(env)
        return JobSpec(id, kind, name, belongsTo, argv, full, cwd.ifEmpty { ServerFiles.TERMUX_HOME }, leaseSeconds)
    }

    companion object {
        const val PREFIX = "/data/data/com.termux/files/usr"
    }
}

/** The environment for [backend]. */
fun jobEnvironmentFor(backend: TerminalSettings.Backend, builtin: JobEnvironment, termux: JobEnvironment): JobEnvironment =
    if (backend == TerminalSettings.Backend.TERMUX) termux else builtin

/**
 * Runs install scripts as jobs of the terminal server: the script's output goes to the job's log, which is read as it
 * grows and handed to the installer; the end is told when the server reports the job as finished. [sleep] is only
 * replaced in tests.
 */
class JobInstallRunner(
    private val api: () -> JobApi,
    private val environment: (TerminalSettings.Backend) -> JobEnvironment,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    private val pollMs: Long = 400,
    private val stopGraceMs: Long = 4000,
) : LspInstaller.Runner {

    override fun start(job: LspInstaller.Job, script: String, sink: LspInstaller.Sink): LspInstaller.Handle {
        val client = api()
        val spec = environment(job.backend).let {
            it.spec(
                id = "install-${job.def.id}-${System.currentTimeMillis()}-${job.id}", kind = "install", name = "Install ${job.def.spec.name}",
                belongsTo = job.def.spec.name, command = it.shell(script), leaseSeconds = LEASE_SECONDS,
            )
        }
        val serverId = client.run(spec)
        val stop = Stopper()
        Thread({ follow(client, serverId, sink, stop) }, "install-" + job.def.id).apply { isDaemon = true; start() }
        return object : LspInstaller.Handle {
            override fun stop() {
                stop.asked = true
                Thread({
                    runCatching { client.stop(serverId, false) }
                    sleep(stopGraceMs)
                    if (!stop.ended) runCatching { client.stop(serverId, true) }
                }, "install-stop").apply { isDaemon = true; start() }
            }
        }
    }

    private class Stopper {
        @Volatile var asked = false
        @Volatile var ended = false
    }

    private fun follow(client: JobApi, id: String, sink: LspInstaller.Sink, stop: Stopper) {
        var offset = 0L
        var failures = 0
        while (true) {
            val chunk = runCatching { client.log(id, offset, CHUNK) }.getOrNull()
            if (!chunk.isNullOrEmpty()) {
                offset += chunk.toByteArray(Charsets.UTF_8).size
                sink.output(chunk)
            }
            val rows = runCatching { client.list() }
            if (rows.isFailure) {
                if (++failures >= MAX_FAILURES) { stop.ended = true; sink.failed("Lost contact with the terminal server: " + (rows.exceptionOrNull()?.message ?: "no answer") + "."); return }
            } else {
                failures = 0
                val row = rows.getOrThrow().firstOrNull { it.id == id }
                if (row == null) { stop.ended = true; sink.failed("The terminal server no longer lists this install, so it ended before it could finish."); return }
                if (row.status != "running") {
                    // What was printed last is read before the end is told.
                    val rest = runCatching { client.log(id, offset, CHUNK) }.getOrNull()
                    if (!rest.isNullOrEmpty()) sink.output(rest)
                    stop.ended = true
                    sink.exited(if (stop.asked) null else row.exitCode)
                    return
                }
            }
            if (chunk.isNullOrEmpty()) sleep(pollMs)
        }
    }

    private companion object {
        const val CHUNK = 64 * 1024
        const val MAX_FAILURES = 5
        const val LEASE_SECONDS = 120
    }
}
