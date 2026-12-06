package com.whatcode.lsp

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.whatcode.terminal.BuiltinEnv
import com.whatcode.terminal.JobClient
import com.whatcode.terminal.TerminalHub
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** The one installer of the app: installs go on when the settings page that asked for them is left. */
object LspInstalls {

    private var installer: LspInstaller? = null
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    // Asking is done off the main thread: starting a job may first have to start the terminal server.
    private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "lsp-install").apply { isDaemon = true } }
    private val starters = Executors.newCachedThreadPool { r -> Thread(r, "lsp-install-start").apply { isDaemon = true } }

    @Synchronized
    private fun get(context: Context): LspInstaller {
        installer?.let { return it }
        val app = context.applicationContext
        TerminalHub.init(app)
        val builtin = BuiltinJobEnvironment({ BuiltinEnv.proot(app) }, { BuiltinEnv.hostEnv() })
        val termux = TermuxJobEnvironment()
        val jobs = JobInstallRunner(
            { JobClient({ TerminalHub.currentEndpoint() }) },
            { backend -> jobEnvironmentFor(backend, builtin, termux) },
        )
        val runner = object : LspInstaller.Runner {
            override fun start(job: LspInstaller.Job, script: String, sink: LspInstaller.Sink): LspInstaller.Handle {
                // This may be called while an earlier job is ending, so the waiting is done on a thread of its own.
                val pending = PendingHandle()
                starters.execute {
                    try {
                        if (job.backend != TerminalHub.settings.backend) {
                            throw LspException("The terminal was switched to the other environment.")
                        }
                        ensureTerminalServer()
                        if (pending.stopped) sink.exited(null) else pending.set(jobs.start(job, script, sink))
                    } catch (e: Exception) {
                        val why = e.message ?: "Could not start"
                        sink.output(why + "\n")
                        sink.failed(why)
                    }
                }
                return pending
            }
        }
        val made = LspInstaller(InstallState(lspStore(app)), runner)
        made.recover()
        made.onChange = { main.post { listeners.forEach { it() } } }
        installer = made
        return made
    }

    /** A job that is still being started: a stop that comes first is passed on when it has started. */
    private class PendingHandle : LspInstaller.Handle {
        @Volatile var stopped = false
        private var real: LspInstaller.Handle? = null

        @Synchronized
        fun set(handle: LspInstaller.Handle) {
            real = handle
            if (stopped) handle.stop()
        }

        @Synchronized
        override fun stop() {
            stopped = true
            real?.stop()
        }
    }

    fun listen(listener: () -> Unit) = listeners.add(listener)

    fun forget(listener: () -> Unit) = listeners.remove(listener)

    fun jobFor(context: Context, id: String): LspInstaller.Job? = get(context).jobFor(id, TerminalHub.settings.backend)

    fun state(context: Context, id: String): InstallState.State {
        val installer = get(context)
        val backend = TerminalHub.settings.backend
        return InstallState(lspStore(context)).forBackend(backend).state(id, binaryPresent = true, running = installer.busy(id, backend))
    }

    fun enqueue(context: Context, def: ServerDef, op: InstallOp) {
        val installer = get(context)
        val backend = TerminalHub.settings.backend
        work.execute { installer.enqueue(def, op, backend) }
    }

    /** The unfinished job the terminal server knows as [jobId] (`job:install-<server>-<time>-<number>`). */
    fun jobWithServerId(context: Context, jobId: String): LspInstaller.Job? {
        val number = jobId.substringAfterLast('-').toIntOrNull() ?: return null
        return get(context).jobs().firstOrNull { it.id == number && !it.finished && jobId.startsWith("job:install-${it.def.id}-") }
    }

    fun cancel(context: Context, job: LspInstaller.Job) {
        val installer = get(context)
        work.execute { installer.cancel(job) }
    }
}
