package com.whatcode.lsp

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.whatcode.terminal.BuiltinEnv
import com.whatcode.terminal.JobClient
import com.whatcode.terminal.TerminalHub
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Joins [ManagedServers] to the device: the saved choices, the folders and the terminal server. */
fun managedServers(context: Context, workspace: () -> String?, main: (Runnable) -> Unit): ManagedServers {
    val app = context.applicationContext
    TerminalHub.init(app)
    val store = lspStore(app)
    val client = JobClient({ TerminalHub.currentEndpoint() })
    val builtin = BuiltinJobEnvironment({ BuiltinEnv.proot(app) }, { BuiltinEnv.hostEnv() })
    val termux = TermuxJobEnvironment()
    val starts = AtomicInteger()
    lateinit var made: ManagedServers
    made = ManagedServers(
        defs = { LspCatalog.all },
        settings = { LspServerSettings(store) },
        installed = { id ->
            // A server of a plugin is not installed by the app: its program is the plugin's business, and a start that fails says so.
            if (LspCatalog.byId(id)?.external == true) true
            else {
                val state = InstallState(store).forBackend(TerminalHub.settings.backend)
                state.state(id, binaryPresent = true, running = false) != InstallState.State.NOT_INSTALLED
            }
        },
        roots = LspRoots({ dir -> File(dir).list()?.toSet() }, workspace),
        connect = { key, def ->
            ensureTerminalServer()
            val environment = jobEnvironmentFor(TerminalHub.settings.backend, builtin, termux)
            val spec = environment.spec(
                id = "lsp-${def.id}-${Integer.toHexString(key.root.hashCode())}-${System.currentTimeMillis()}-${starts.incrementAndGet()}",
                kind = "lsp", name = def.spec.name, belongsTo = key.root,
                command = def.launch, cwd = key.root, binds = listOf(key.root),
            )
            val pipe = client.openStream(spec)
            ServerJobs.add("job:" + spec.id, made, key)
            LspConnection.overStreams(pipe.input, pipe.output, pipe)
        },
        main = main,
    )
    return made
}

/** Which running job is which server of which editor, so the Processes page can stop one the right way. */
object ServerJobs {
    class Owner(val servers: ManagedServers, val key: LspScheduler.Key)

    private val owners = java.util.concurrent.ConcurrentHashMap<String, Owner>()

    internal fun add(jobId: String, servers: ManagedServers, key: LspScheduler.Key) {
        owners[jobId] = Owner(servers, key)
    }

    fun of(jobId: String): Owner? = owners[jobId]
}

/** Starts the terminal server if it is not answering. Blocks, so never call it on the main thread. */
internal fun ensureTerminalServer() {
    check(Looper.myLooper() != Looper.getMainLooper())
    if (!TerminalHub.settings.enabled) throw LspException("Switch the terminal on in Settings to run language servers.")
    val done = CountDownLatch(1)
    var problem: String? = null
    Handler(Looper.getMainLooper()).post {
        TerminalHub.ensureServer { failed ->
            problem = failed?.let { "${it.problem.explanation} ${it.detail}".trim() }
            done.countDown()
        }
    }
    if (!done.await(120, TimeUnit.SECONDS)) throw LspException("The terminal server did not start.")
    problem?.let { throw LspException(it) }
}
