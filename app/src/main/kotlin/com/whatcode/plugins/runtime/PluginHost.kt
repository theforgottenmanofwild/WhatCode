package com.whatcode.plugins.runtime

import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.Gate
import com.whatcode.plugins.InstalledPlugin
import com.whatcode.plugins.PermissionGate
import com.whatcode.plugins.PermissionMode
import com.whatcode.plugins.PluginState
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.ApiError
import com.whatcode.plugins.api.ApiResult
import com.whatcode.plugins.api.PluginApp
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * One running plugin: its engine, the thread that alone uses it, and the answers to its calls. Everything that changes
 * happens on that thread; the public methods only post to it, so the app never waits for a plugin. A plugin that goes
 * over a limit is stopped here and stays stopped. No Android here (unit tested).
 */
class PluginHost(
    plugin: InstalledPlugin,
    private val prelude: String,
    private val factory: JsEngineFactory,
    private val app: PluginApp,
    private val logs: PluginLogs,
    private val watchdog: ScheduledExecutorService,
    private val approve: (String) -> Unit,
    private val changed: () -> Unit,
    private val graceMs: Long = 1_000,
) {
    enum class Status { STARTING, RUNNING, STOPPED }

    val id: String = plugin.manifest.id
    val version: String = plugin.manifest.version
    val choices: LimitChoices = plugin.state.limits
    private val limits = choices.resolve()

    @Volatile
    var status = Status.STARTING
        private set

    /** Why the plugin was stopped, or null. */
    @Volatile
    var stopReason: String? = null
        private set

    private val commands: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The commands the plugin has registered a function for. */
    val registered: Set<String> get() = commands

    private val thread = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(null, r, "plugin-$id", THREAD_STACK_BYTES).apply { isDaemon = true }
    }

    @Volatile
    private var engine: JsEngine? = null

    // Only the plugin's thread touches what follows.
    private var plugin = plugin
    private val limiter = CallRateLimiter(limits.callsPerSecond)
    private val replies = ArrayList<String>()
    private var deliveryPosted = false
    private var wake: ScheduledFuture<*>? = null
    private val waiting = HashMap<String, MutableList<(String?) -> Unit>>()
    private val refused = HashSet<String>()

    fun start() = post { boot() }

    fun runCommand(command: String) = post {
        if (status != Status.RUNNING) return@post
        need("ui.commands", { turn(PluginProtocol.command(command)) }, {})
    }

    /** The person changed a switch. */
    fun update(now: InstalledPlugin) = post {
        if (status == Status.STOPPED) return@post
        if (now.state.slackOff != plugin.state.slackOff) refused.clear()
        plugin = now
        turn(PluginProtocol.permissions(granted()))
    }

    /** Stops the plugin without a word in its log, because the app no longer wants it. */
    fun close() {
        status = Status.STOPPED
        commands.clear()
        engine?.interrupt()
        post {
            wake?.cancel(false)
            engine?.close()
            engine = null
        }
        thread.shutdown()
    }

    /** Waits until everything posted so far has run; for tests. */
    fun await() {
        try {
            thread.submit {}.get(10, TimeUnit.SECONDS)
        } catch (e: RejectedExecutionException) {
            thread.awaitTermination(10, TimeUnit.SECONDS)
        }
    }

    private fun post(block: () -> Unit) {
        try {
            thread.execute {
                try {
                    block()
                } catch (e: Throwable) {
                    stop(LogKind.SYSTEM, "Stopped: the app failed while running it (${e.javaClass.simpleName}: ${e.message}).")
                }
            }
        } catch (e: RejectedExecutionException) {
            // Closed: there is nothing left to tell.
        }
    }

    private fun boot() {
        if (status == Status.STOPPED) return
        val created = factory.create(limits)
        if (created == null) {
            stop(LogKind.SYSTEM, "The script engine could not be started on this device.")
            return
        }
        engine = created
        val main = File(plugin.dir, plugin.manifest.main)
        val code = if (main.isFile) main.readText() else null
        if (code == null) {
            stop(LogKind.SYSTEM, "Could not start: ${plugin.manifest.main} is not in the plugin.")
            return
        }
        if (entry { it.prepare(prelude, time()) }?.status != JsStatus.OK) {
            stop(LogKind.SYSTEM, "Could not start: the plugin's world could not be built.")
            return
        }
        turn(PluginProtocol.init(plugin.manifest, granted()))
        if (status == Status.STOPPED) return
        val ran = entry { it.run(plugin.manifest.main, code, plugin.manifest.main.endsWith(".mjs"), time()) } ?: return
        if (ran.status == JsStatus.ERROR) log(LogKind.ERROR, LogLevel.ERROR, ran.text)
        turn("")
        if (status == Status.STOPPED) return
        if (ran.status != JsStatus.OK) {
            stop(LogKind.SYSTEM, "Could not start: ${plugin.manifest.main} failed.")
            return
        }
        status = Status.RUNNING
        log(LogKind.SYSTEM, LogLevel.INFO, "Started version $version.")
        changed()
    }

    private fun time() = limits.timeMs.toLong()

    /**
     * One entry into the engine. Null when the plugin is stopped, before or because of it. The engine watches the time
     * itself between steps of the script; the watchdog is for a single step of the language that goes on too long.
     */
    private fun entry(block: (JsEngine) -> JsOutcome): JsOutcome? {
        val e = engine ?: return null
        if (status == Status.STOPPED) return null
        val guard = watchdog.schedule({ stop(LogKind.LIMIT, tooSlow()) }, limits.timeMs + graceMs, TimeUnit.MILLISECONDS)
        val outcome = try {
            block(e)
        } finally {
            guard.cancel(false)
        }
        if (status == Status.STOPPED) return null
        when (outcome.status) {
            JsStatus.TIME -> stop(LogKind.LIMIT, tooSlow())
            JsStatus.MEMORY -> stop(LogKind.LIMIT, "Stopped: it needed more than ${limits.memoryMb} MB of memory.")
            JsStatus.OUTPUT -> stop(LogKind.LIMIT, "Stopped: it handed the app more than 4 MB at once.")
            JsStatus.INTERRUPTED -> stop(LogKind.SYSTEM, "Stopped.")
            JsStatus.OK, JsStatus.ERROR -> return outcome
        }
        return null
    }

    private fun tooSlow() = "Stopped: it ran for longer than ${limits.timeMs} ms without giving way."

    /** Delivers [message] (or nothing, when empty) and acts on what the plugin wants done. */
    private fun turn(message: String) {
        val input = if (message.isEmpty()) "" else PluginProtocol.batch(listOf(message))
        take(entry { it.turn(input, time()) } ?: return)
    }

    private fun take(outcome: JsOutcome) {
        if (outcome.status == JsStatus.ERROR) {
            log(LogKind.ERROR, LogLevel.ERROR, outcome.text)
            return
        }
        val box = try {
            PluginProtocol.parseOutbox(outcome.text)
        } catch (e: PluginProtocol.Malformed) {
            stop(LogKind.ERROR, "Stopped: ${e.message}")
            return
        }
        for (line in box.lines) log(if (line.thrown) LogKind.ERROR else LogKind.CONSOLE, line.level, line.text)
        if (box.calls.isNotEmpty() && !limiter.record(box.calls.size)) {
            stop(LogKind.LIMIT, "Stopped: it made more than ${limits.callsPerSecond} calls in one second.")
            return
        }
        wake?.cancel(false)
        wake = box.wakeMs?.let { ms ->
            try {
                thread.schedule({ post { turn(PluginProtocol.tick()) } }, ms.coerceAtLeast(MIN_WAKE_MS), TimeUnit.MILLISECONDS)
            } catch (e: RejectedExecutionException) {
                null
            }
        }
        for (call in box.calls) dispatch(call)
    }

    // ------------------------------------------------------------------ the calls

    private fun dispatch(call: PluginCall) {
        if (status == Status.STOPPED) return
        val refuse = { permission: String -> { message: String? -> answer(call.id, ApiResult.denied(permission, message.orEmpty())) } }
        when (call.method) {
            "commands.register" -> need("ui.commands", {
                val command = (call.args as? Map<*, *>)?.get("id") as? String
                if (command == null || plugin.manifest.commands.none { it.id == command }) {
                    answer(call.id, ApiResult.Err(ApiError.NOT_DECLARED, "That command is not listed in plugin.json."))
                } else {
                    commands.add(command)
                    answer(call.id, ApiResult.Ok())
                    changed()
                }
            }, refuse("ui.commands"))
            "editor.getActiveFile" -> need("editor.read", {
                app.activeFile { file -> post { answer(call.id, fileResult(file)) } }
            }, refuse("editor.read"))
            else -> answer(call.id, ApiResult.Err(ApiError.UNKNOWN_METHOD, "WhatCode has no call named \"${call.method.take(80)}\"."))
        }
    }

    private fun fileResult(file: ActiveFile?): ApiResult = when {
        file == null -> ApiResult.Err(ApiError.UNAVAILABLE, "No file is open.")
        file.text == null -> ApiResult.Err(ApiError.UNAVAILABLE, "The file is too long to hand to a plugin.")
        else -> ApiResult.Ok(
            mapOf(
                "name" to file.name,
                "path" to file.path,
                "language" to file.language,
                "text" to file.text,
                "modified" to file.modified,
                "length" to file.length,
            ),
        )
    }

    /** Runs [allowed] when the permission is in force, asking the person first for a risky one; else [denied] with why. */
    private fun need(permission: String, allowed: () -> Unit, denied: (String?) -> Unit) {
        when (val gate = PermissionGate.check(plugin, permission)) {
            Gate.Allowed -> allowed()
            is Gate.Denied -> {
                log(LogKind.DENIED, LogLevel.WARN, gate.message)
                denied(gate.message)
            }
            is Gate.NeedsApproval -> ask(gate.permission, allowed, denied)
        }
    }

    private fun ask(declared: DeclaredPermission, allowed: () -> Unit, denied: (String?) -> Unit) {
        val name = declared.name
        val no = "You did not allow \"$name\"."
        if (name in refused) {
            denied(no)
            return
        }
        val next: (String?) -> Unit = { why -> if (why == null) allowed() else denied(why) }
        val queue = waiting[name]
        if (queue != null) {
            queue.add(next)
            return
        }
        waiting[name] = mutableListOf(next)
        app.askFirstUse(plugin.manifest, declared) { answer ->
            post { answered(declared, answer) }
        }
    }

    private fun answered(declared: DeclaredPermission, answer: Boolean?) {
        val name = declared.name
        val queue = waiting.remove(name) ?: return
        if (status == Status.STOPPED) return
        var why: String? = null
        when (answer) {
            true -> {
                approve(name)
                val state: PluginState = plugin.state.copy(firstUse = plugin.state.firstUse + name)
                plugin = InstalledPlugin(plugin.manifest, state, plugin.dir)
            }
            false -> {
                refused.add(name)
                why = "You did not allow \"$name\"."
                log(LogKind.DENIED, LogLevel.WARN, why)
                if (declared.mode == PermissionMode.STRICT) {
                    stop(LogKind.SYSTEM, "Stopped: it cannot run without \"$name\", which you did not allow.")
                    return
                }
            }
            null -> why = "\"$name\" still has to be approved, and there was no screen to ask on."
        }
        queue.forEach { it(why) }
    }

    /** Keeps an answer until the thread is free to deliver it, so that answers given together arrive together. */
    private fun answer(call: Long, result: ApiResult) {
        if (status == Status.STOPPED) return
        replies.add(PluginProtocol.reply(call, result))
        if (deliveryPosted) return
        deliveryPosted = true
        post {
            deliveryPosted = false
            val input = PluginProtocol.batch(replies)
            replies.clear()
            take(entry { it.turn(input, time()) } ?: return@post)
        }
    }

    private fun granted(): List<String> =
        if (!plugin.state.enabled) emptyList()
        else plugin.manifest.permissions.filter { PermissionGate.granted(plugin, it) }.map { it.name }

    /** May be called from the watchdog's thread, so it only sets flags and posts the rest. */
    @Synchronized
    private fun stop(kind: LogKind, reason: String) {
        if (status == Status.STOPPED) return
        status = Status.STOPPED
        stopReason = reason
        commands.clear()
        log(kind, LogLevel.ERROR, reason)
        engine?.interrupt()
        post {
            wake?.cancel(false)
            waiting.clear()
            replies.clear()
            engine?.close()
            engine = null
        }
        changed()
    }

    private fun log(kind: LogKind, level: LogLevel, text: String) = logs.add(id, kind, level, text)

    private companion object {
        const val THREAD_STACK_BYTES = 2L * 1024 * 1024
        const val MIN_WAKE_MS = 10L
    }
}
