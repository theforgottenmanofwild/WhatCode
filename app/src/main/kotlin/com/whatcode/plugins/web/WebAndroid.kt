package com.whatcode.plugins.web

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.lsp.BuiltinJobEnvironment
import com.whatcode.lsp.TermuxJobEnvironment
import com.whatcode.lsp.ensureTerminalServer
import com.whatcode.lsp.followJob
import com.whatcode.lsp.jobEnvironmentFor
import com.whatcode.plugins.PluginHub
import com.whatcode.settings.TerminalSettings
import com.whatcode.terminal.BuiltinEnv
import com.whatcode.terminal.FsClient
import com.whatcode.terminal.FsResult
import com.whatcode.terminal.JobClient
import com.whatcode.terminal.TerminalHub
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Requests over https for plugins. Redirects are left to [RepoClient], and nothing secret is ever sent. */
object HttpsWeb : WebHttp {
    override fun get(url: String, accept: String?, maxBytes: Int): WebResponse {
        if (!url.startsWith("https://", ignoreCase = true)) throw IOException("Only https addresses are used.")
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "WhatCode-plugins")
            if (accept != null) c.setRequestProperty("Accept", accept)
            val status = c.responseCode
            if (status != 200) return WebResponse(status, ByteArray(0), c.getHeaderField("Location"))
            val out = ByteArrayOutputStream()
            c.inputStream.use { input ->
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    if (out.size() + n > maxBytes) throw IOException("The file is too large.")
                    out.write(chunk, 0, n)
                }
            }
            return WebResponse(status, out.toByteArray())
        } finally {
            c.disconnect()
        }
    }
}

/** A folder of the app, which the built-in Linux is given at the same path. */
class LocalBuildSpace(private val dir: File) : BuildSpace {
    init {
        if (!dir.mkdirs()) throw IOException("A folder to build in could not be made.")
    }

    override val path: String get() = dir.absolutePath

    override fun write(name: String, bytes: ByteArray) = File(dir, name).writeBytes(bytes)

    override fun read(name: String, limit: Int): ByteArray? {
        val file = File(dir, name)
        // A build could leave a link here; only a plain file of its own folder is read back.
        if (!file.isFile || file.canonicalFile.parentFile != dir.canonicalFile) return null
        if (file.length() > limit) throw IOException("What the build made is too large.")
        return file.readBytes()
    }

    override fun delete() {
        dir.deleteRecursively()
    }
}

/** A folder in Termux's temporary folder, reached through the terminal server. */
class TermuxBuildSpace : BuildSpace {
    private val fs = FsClient({ TerminalHub.currentEndpoint() })

    override val path: String

    init {
        val tmp = await<String> { done -> fs.info { r -> done(if (r is FsResult.Ok) FsResult.Ok(r.value.tmp) else r as FsResult.Failed) } }
        path = "$tmp/whatcode-plugin-build-" + UUID.randomUUID()
        await<String> { fs.create(path, true, it) }
    }

    private fun <T> await(call: ((FsResult<T>) -> Unit) -> Unit): T {
        val latch = CountDownLatch(1)
        var result: FsResult<T>? = null
        call { result = it; latch.countDown() }
        if (!latch.await(3, TimeUnit.MINUTES)) throw IOException("Termux did not answer.")
        return when (val r = result!!) {
            is FsResult.Ok -> r.value
            is FsResult.Failed -> throw IOException(r.failure.words())
        }
    }

    override fun write(name: String, bytes: ByteArray) {
        await<Any> { done -> fs.save("$path/$name", bytes, 0, AtomicBoolean()) { done(it) } }
    }

    override fun read(name: String, limit: Int): ByteArray? {
        val file = await<com.whatcode.terminal.FsFileBytes> { fs.read("$path/$name", limit.toLong(), AtomicBoolean(), it) }
        if (!file.complete) throw IOException("What the build made is too large.")
        return file.data
    }

    override fun delete() {
        try {
            await<String> { fs.delete(path, it) }
        } finally {
            fs.shutdown()
        }
    }
}

/** A build as a job of the terminal server, in whichever environment the terminal is set to. */
class JobBuild(context: Context) {
    private val app = context.applicationContext

    @Volatile
    var cancelled = false
        private set

    @Volatile
    private var jobId: String? = null

    private fun client() = JobClient({ TerminalHub.currentEndpoint() })

    fun cancel() {
        cancelled = true
        val id = jobId ?: return
        Thread { runCatching { client().stop(id, true) } }.start()
    }

    /** Builds [sourceZip] with [command]. Blocks, so never call it from the screen's thread. */
    fun build(sourceZip: ByteArray, command: String, output: (String) -> Unit): ByteArray {
        if (!TerminalHub.settings.enabled) throw IOException("Switch the terminal on in Settings to build a plugin.")
        ensureTerminalServer()
        val backend = TerminalHub.settings.backend
        val space =
            if (backend == TerminalSettings.Backend.TERMUX) TermuxBuildSpace()
            else LocalBuildSpace(File(app.cacheDir, "plugin-build/" + UUID.randomUUID()))
        return PluginBuilder.build(sourceZip, command, space, ::run, output)
    }

    private fun run(script: String, folder: String, output: (String) -> Unit): Int? {
        if (cancelled) return null
        val environment = jobEnvironmentFor(
            TerminalHub.settings.backend,
            BuiltinJobEnvironment({ BuiltinEnv.proot(app) }, { BuiltinEnv.hostEnv() }),
            TermuxJobEnvironment(),
        )
        val client = client()
        val spec = environment.spec(
            id = "plugin-build-" + System.currentTimeMillis(), kind = "other", name = "Build a plugin", belongsTo = "Plugins",
            command = environment.shell("exec 2>&1\n$script"), cwd = folder, binds = listOf(folder), leaseSeconds = 120,
        )
        val id = client.run(spec)
        jobId = id
        if (cancelled) client.stop(id, true)
        val started = System.currentTimeMillis()
        var late = false
        fun watch() {
            if (!late && System.currentTimeMillis() - started > TIME_LIMIT_MS) {
                late = true
                runCatching { client.stop(id, true) }
            }
        }
        var code: Int? = null
        var problem: String? = null
        followJob(client, id, "build", { watch(); Thread.sleep(it) }, 500, { watch(); output(it) }) { c, failure ->
            code = c
            problem = failure
        }
        jobId = null
        if (late) throw IOException("The build took longer than ${TIME_LIMIT_MS / 60_000} minutes and was stopped.")
        if (cancelled) return null
        problem?.let { throw IOException(it) }
        return code
    }

    private companion object {
        const val TIME_LIMIT_MS = 15 * 60_000L
    }
}

/** Looks for updates: by itself at most once a day when the editor is opened, or when asked to. */
object PluginUpdates {

    private const val PREFS = "plugin_updates"
    private const val LAST = "last"
    private const val EVERY_MS = 24 * 60 * 60_000L
    private const val RETRY_MS = 60 * 60_000L

    private val running = AtomicBoolean()
    private val main = Handler(Looper.getMainLooper())

    fun maybeCheck(context: Context) {
        val app = context.applicationContext
        val last = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(LAST, 0)
        if (System.currentTimeMillis() - last >= EVERY_MS) check(app, asked = false)
    }

    /** [done] runs on the screen's thread when the check has ended; false when one is already running. */
    fun check(context: Context, asked: Boolean, done: () -> Unit = {}): Boolean {
        val app = context.applicationContext
        if (!running.compareAndSet(false, true)) return false
        Thread({
            val outcomes = ArrayList<UpdateOutcome>()
            var looked = false
            try {
                val store = PluginHub.store(app)
                val updater = PluginUpdater(store, RepoClient(HttpsWeb))
                for (plugin in store.list()) {
                    if (plugin.state.origin?.repo == null) continue
                    looked = true
                    updater.check(plugin.manifest.id)?.let { outcomes.add(it) }
                }
                // Looked again in an hour, not a day, when nothing could be reached.
                val offline = outcomes.isNotEmpty() && outcomes.all { it.kind == UpdateOutcome.Kind.FAILED }
                val at = System.currentTimeMillis() - if (offline) EVERY_MS - RETRY_MS else 0
                if (looked) app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(LAST, at).apply()
            } catch (e: Exception) {
                ErrorLog.log(app, "Looking for plugin updates", e)
            }
            main.post {
                running.set(false)
                if (outcomes.any { it.kind == UpdateOutcome.Kind.UPDATED }) PluginHub.runner(app).sync()
                val words = words(outcomes, asked)
                if (words != null) Toast.makeText(app, words, Toast.LENGTH_LONG).show()
                done()
            }
        }, "plugin-updates").apply { isDaemon = true }.start()
        return true
    }

    /** A failure is only told when the person asked. */
    private fun words(outcomes: List<UpdateOutcome>, asked: Boolean): String? {
        val lines = outcomes.mapNotNull {
            when (it.kind) {
                UpdateOutcome.Kind.UPDATED -> "${it.name} updated to ${it.detail}"
                UpdateOutcome.Kind.WAITING -> "${it.name} ${it.detail} asks for more: review it under Plugins"
                UpdateOutcome.Kind.AVAILABLE -> "${it.name} ${it.detail} is available under Plugins"
                UpdateOutcome.Kind.FAILED -> if (asked) "${it.name}: ${it.detail}" else null
            }
        }
        if (lines.isNotEmpty()) return lines.joinToString("\n")
        return if (asked) "No new plugin updates" else null
    }
}
