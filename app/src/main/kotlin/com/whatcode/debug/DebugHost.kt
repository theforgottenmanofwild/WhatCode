package com.whatcode.debug

import android.content.Context
import com.whatcode.ErrorLog
import com.whatcode.lsp.BuiltinJobEnvironment
import com.whatcode.lsp.TermuxJobEnvironment
import com.whatcode.lsp.ensureTerminalServer
import com.whatcode.lsp.followJob
import com.whatcode.lsp.jobEnvironmentFor
import com.whatcode.settings.TerminalSettings
import com.whatcode.terminal.BuiltinEnv
import com.whatcode.terminal.JobClient
import com.whatcode.terminal.JobSpec
import com.whatcode.terminal.TerminalHub
import java.io.IOException
import java.io.InputStream
import java.net.Socket

/**
 * Runs the debug adapters as jobs of the terminal server, in Termux or the built-in Linux. Everything here blocks, so
 * never call it on the main thread.
 */
internal class DebugHost(context: Context) {

    /** A running adapter: [connect] opens a connection to it, [close] ends it and the program. */
    class Adapter(val connect: () -> DapConnection, val close: () -> Unit)

    private val app = context.applicationContext
    private val client = JobClient({ TerminalHub.currentEndpoint() })

    private fun spec(name: String, script: String, folder: String, leaseSeconds: Int): JobSpec {
        val environment = jobEnvironmentFor(
            TerminalHub.settings.backend,
            BuiltinJobEnvironment({ BuiltinEnv.proot(app) }, { BuiltinEnv.hostEnv() }),
            TermuxJobEnvironment(),
        )
        return environment.spec(
            id = JOB_PREFIX + System.currentTimeMillis(), kind = "other", name = name, belongsTo = folder,
            command = environment.shell(script), cwd = folder, binds = listOfNotNull(folder.ifEmpty { null }),
            leaseSeconds = leaseSeconds,
        )
    }

    /** Runs [script] to its end; gives the exit code and what it printed. */
    fun run(name: String, script: String, output: (String) -> Unit = {}): Pair<Int, String> {
        ensureTerminalServer()
        val log = StringBuilder()
        var code = -1
        val id = client.run(spec(name, "exec 2>&1\n$script", "", LEASE_SECONDS))
        followJob(client, id, "job", { Thread.sleep(it) }, POLL_MS, { chunk ->
            log.append(chunk)
            if (log.length > LOG_KEPT) log.delete(0, log.length - LOG_KEPT)
            output(chunk)
        }) { exit, failure ->
            code = exit ?: -1
            if (failure != null) log.append(failure)
        }
        return code to log.toString()
    }

    fun installed(adapter: DebugAdapter): Boolean = run("Check " + adapter.label, adapter.checkScript()).first == 0

    fun install(adapter: DebugAdapter, output: (String) -> Unit): Pair<Int, String> =
        run("Install " + adapter.label, adapter.installScript(TerminalHub.settings.backend == TerminalSettings.Backend.TERMUX), output)

    fun start(adapter: DebugAdapter, folder: String): Adapter {
        ensureTerminalServer()
        val pipe = client.openStream(spec(adapter.label, adapter.runScript(), folder, 0))
        return try {
            when (adapter) {
                DebugAdapter.PYTHON -> Adapter({ DapConnection(pipe.input, pipe.output, pipe) }, { pipe.close() })
                DebugAdapter.NODE -> {
                    var port: Int? = null
                    var line = readLine(pipe.input)
                    while (line != null && DebugAdapter.port(line).also { port = it } == null) line = readLine(pipe.input)
                    val at = port ?: throw IOException(pipe.error ?: "The Node.js debugger did not start.")
                    // What it prints from now on is read and dropped, so that it is never left waiting.
                    Thread { runCatching { val b = ByteArray(4096); while (pipe.input.read(b) >= 0) Unit } }.apply { isDaemon = true }.start()
                    Adapter({
                        val socket = Socket("127.0.0.1", at)
                        DapConnection(socket.getInputStream(), socket.getOutputStream(), socket)
                    }, { pipe.close() })
                }
            }
        } catch (e: Exception) {
            pipe.close()
            ErrorLog.log(app, "Starting a debugger", e)
            throw e
        }
    }

    private fun readLine(input: InputStream): String? {
        val out = StringBuilder()
        while (out.length < 500) {
            val b = input.read()
            if (b < 0) return null
            if (b == '\n'.code) break
            out.append(b.toChar())
        }
        return out.toString()
    }

    companion object {
        /** How the ids of the debuggers' jobs begin, so that they are counted as work to keep alive. */
        const val JOB_PREFIX = "debug-"
        private const val LEASE_SECONDS = 120
        private const val POLL_MS = 400L
        private const val LOG_KEPT = 4000
    }
}
