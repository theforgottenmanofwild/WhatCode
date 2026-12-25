package com.whatcode.plugins.runtime

import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.Gate
import com.whatcode.plugins.InstalledPlugin
import com.whatcode.plugins.PermissionCatalog
import com.whatcode.plugins.PermissionGate
import com.whatcode.plugins.PermissionMode
import com.whatcode.plugins.PluginConfig
import com.whatcode.plugins.PluginState
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.ApiError
import com.whatcode.plugins.api.ApiResult
import com.whatcode.plugins.api.AppSettingsCalls
import com.whatcode.plugins.api.DialogCalls
import com.whatcode.plugins.api.SecretCalls
import com.whatcode.plugins.api.PluginSecrets
import com.whatcode.plugins.api.NotificationLimiter
import com.whatcode.plugins.api.NotificationCalls
import com.whatcode.plugins.api.GitRun
import com.whatcode.plugins.api.GitCalls
import com.whatcode.plugins.api.ClipboardCalls
import com.whatcode.plugins.api.EditorCalls
import com.whatcode.plugins.api.EditorEvent
import com.whatcode.plugins.api.FileCalls
import com.whatcode.plugins.api.DecorateCalls
import com.whatcode.plugins.api.NavigateCalls
import com.whatcode.plugins.api.NetCalls
import com.whatcode.plugins.api.PluginDecorations
import com.whatcode.plugins.api.NetTransport
import com.whatcode.plugins.api.PluginApp
import com.whatcode.plugins.api.PluginDialog
import com.whatcode.plugins.api.StorageCalls
import com.whatcode.plugins.api.TermRun
import com.whatcode.plugins.api.TerminalCalls
import com.whatcode.plugins.data.PluginData
import com.whatcode.plugins.ui.PluginRef
import com.whatcode.plugins.ui.PluginSurfaces
import com.whatcode.plugins.web.HttpsNet
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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
    private val surfaces: PluginSurfaces? = null,
    /** What the plugin draws on the open files; null when nothing shows it. */
    private val decorations: PluginDecorations? = null,
    /** What the plugin keeps for itself; by default in the plugin's folder, two above the folder of its version. */
    private val data: PluginData = PluginData.of(plugin.dir.absoluteFile.parentFile!!.parentFile!!),
    private val net: NetTransport = HttpsNet,
    private val netThreads: Executor = defaultNetThreads,
    caps: PluginCaps = PluginCaps(),
) {
    enum class Status { STARTING, RUNNING, STOPPED }

    val id: String = plugin.manifest.id
    val version: String = plugin.manifest.version

    /** Which putting of the plugin's files in place this host was started from; see [com.whatcode.plugins.PluginState.revision]. */
    val revision: Long = plugin.state.revision
    val choices: LimitChoices = plugin.state.limits
    private val limits = choices.resolve(caps)

    @Volatile
    var status = Status.STARTING
        private set

    /** Why the plugin was stopped, or null. */
    @Volatile
    var stopReason: String? = null
        private set

    private val commands: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val hooks: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The hooks asked and not yet answered, by number. */
    private val asked = ConcurrentHashMap<Long, (HookReply?) -> Unit>()
    private val hookNumbers = AtomicLong()
    private val events = EventQueue()
    private val draining = AtomicBoolean(false)

    /** The commands the plugin has registered a function for. */
    val registered: Set<String> get() = commands

    /** True while the plugin runs and has a function for [hook]. */
    fun hooked(hook: Hook): Boolean = status == Status.RUNNING && hook.key in hooks

    private val thread = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(null, r, "plugin-$id", THREAD_STACK_BYTES).apply { isDaemon = true }
    }

    @Volatile
    private var engine: JsEngine? = null

    // Only the plugin's thread changes what follows; a request on its way reads [plugin] to see if it is still allowed.
    @Volatile
    private var plugin = plugin
    private var fetching = 0
    private val limiter = CallRateLimiter(limits.callsPerSecond)
    private val replies = ArrayList<String>()
    private var deliveryPosted = false
    private var wake: ScheduledFuture<*>? = null
    private val waiting = HashMap<String, MutableList<(String?) -> Unit>>()
    private val refused = HashSet<String>()
    private val subscribed = HashSet<String>()
    private var unanswered = 0
    private var settling = true

    fun start() = post { boot() }

    private val uiPending = AtomicInteger()

    /** Posts something the person did on the plugin's screen; a plugin that cannot keep up misses some, so a flood piles nothing up. */
    private fun postUi(block: () -> Unit) {
        if (uiPending.incrementAndGet() > MAX_PENDING_UI) {
            uiPending.decrementAndGet()
            return
        }
        post {
            try {
                block()
            } finally {
                uiPending.decrementAndGet()
            }
        }
    }

    /**
     * The person did something with a piece of the plugin's screen ([kind]: panel, screen, key or status, [source] its
     * id): tapped a button, pressed Done, changed a switch. It reaches the plugin only while that piece is on screen.
     */
    fun action(kind: String, source: String, action: String, item: String?, values: Map<String, Any>) = postUi {
        if (status != Status.RUNNING || surfaces?.exists(id, kind, source) != true) return@postUi
        turn(PluginProtocol.action(kind, source, action, item, values))
    }

    /** The page of the plugin's screen [screen] sent [data]. */
    fun pageMessage(screen: String, data: Any?) = postUi {
        if (status != Status.RUNNING || surfaces?.exists(id, "screen", screen) != true) return@postUi
        turn(PluginProtocol.page(screen, data))
    }

    /** The person changed the plugin's settings, or restored them from a backup. */
    fun configChanged() = post {
        if (status == Status.RUNNING) turn(PluginProtocol.config(PluginConfig(plugin.manifest, data).all()))
    }

    fun runCommand(command: String) = post {
        if (status != Status.RUNNING) return@post
        need("ui.commands", { turn(PluginProtocol.command(command)) }, {})
    }

    /** Asks the plugin's function for [hook]. [reply] is called once, or never if the plugin does not answer. */
    fun hook(hook: Hook, event: Map<String, Any?>, reply: (HookReply?) -> Unit) {
        val number = hookNumbers.incrementAndGet()
        asked[number] = reply
        post {
            if (status != Status.RUNNING || hook.key !in hooks) {
                asked.remove(number)?.invoke(null)
                return@post
            }
            turn(PluginProtocol.hook(number, hook.key, event))
        }
        // Stopped or closed in between: nothing will run the block above.
        if (status == Status.STOPPED) giveUp()
    }

    private fun giveUp() {
        for (number in asked.keys.toList()) asked.remove(number)?.invoke(null)
    }

    /**
     * Keeps [event] for the plugin and hands it over when the plugin is free. It reaches the plugin only if it has
     * asked for events of that name and its permission covers the file.
     */
    fun offer(event: EditorEvent) {
        if (status == Status.STOPPED) return
        events.add(event)
        scheduleDrain()
    }

    private fun scheduleDrain() {
        if (draining.compareAndSet(false, true)) post { drain() }
    }

    /** One event for each entry of the plugin, so that the time limit is for each. */
    private fun drain() {
        draining.set(false)
        // Held back while the plugin starts or waits for the person's answer; both drain when they are done.
        if (status != Status.RUNNING || EVENTS_PERMISSION in waiting) return
        // A plugin that has just started may ask for an event only after some other call was answered, and the event
        // that started it must still reach it. So the first one waits until no call is left without an answer.
        if (settling) {
            if (unanswered > 0 || deliveryPosted) return
            settling = false
        }
        val event = events.poll() ?: return
        if (wanted(event)) turn(PluginProtocol.event(event))
        if (!events.isEmpty) scheduleDrain()
    }

    private fun wanted(event: EditorEvent): Boolean {
        if (event.name !in subscribed) return false
        val declared = plugin.manifest.permission(EVENTS_PERMISSION) ?: return false
        if (!plugin.state.enabled || !PermissionGate.granted(plugin, declared)) return false
        return event.active || PermissionCatalog.covers(declared.def, declared.scope, "open")
    }

    /** The person changed a switch. */
    fun update(now: InstalledPlugin) = post {
        if (status == Status.STOPPED) return@post
        if (now.state.slackOff != plugin.state.slackOff) refused.clear()
        plugin = now
        surfaces?.let { s ->
            fun on(name: String) = now.manifest.permission(name)?.let { it.name in granted() } == true
            s.keep(id, panels = on("ui.panels"), pages = on("ui.webview"), keys = on("ui.keys"), status = on("ui.status"))
        }
        decorations?.let { d ->
            val permission = now.manifest.permission("editor.decorate")
            if (permission == null || "editor.decorate" !in granted()) d.clearPlugin(id)
            else if (!PermissionCatalog.covers(permission.def, permission.scope, "open")) {
                app.editor { surface -> surface?.let { d.clearOutside(id, it.activeId()) } }
            }
        }
        turn(PluginProtocol.permissions(granted()))
    }

    /** Stops the plugin without a word in its log, because the app no longer wants it. */
    fun close() {
        status = Status.STOPPED
        commands.clear()
        hooks.clear()
        events.clear()
        giveUp()
        surfaces?.clear(id)
        decorations?.clearPlugin(id)
        stopCommand?.invoke()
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
        scheduleDrain()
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
        // The answer to a hook the app asked is not a call the plugin chose to make.
        val answers = box.calls.filter { it.method == HOOK_ANSWER }.mapNotNull { hookNumber(it) }.filter { asked.containsKey(it) }.toSet()
        val made = box.calls.size - answers.size
        if (made > 0 && !limiter.record(made)) {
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
        for (call in box.calls) {
            if (call.method == HOOK_ANSWER) {
                hookAnswered(call)
            } else {
                unanswered++
                dispatch(call)
            }
        }
        // Once for all the writes of this turn.
        data.flush()
    }

    private fun hookNumber(call: PluginCall): Long? = (call.args as? Map<*, *>)?.get("id") as? Long

    private fun hookAnswered(call: PluginCall) {
        val args = call.args as? Map<*, *> ?: return
        val reply = asked.remove(hookNumber(call) ?: return) ?: return
        reply(HookReply(args["result"], args["failed"] == true))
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
            "events.subscribe", "events.unsubscribe" -> subscription(call)
            "hooks.register", "hooks.unregister" -> hookSubscription(call)
            "ui.setPanel", "ui.removePanel", "ui.setScreen", "ui.removeScreen", "ui.openScreen", "ui.postToPage",
            "ui.setKey", "ui.removeKey", "ui.setStatus", "ui.removeStatus" -> uiCall(call)
            "settings.list", "settings.get", "settings.set" -> settingsCall(call)
            "ui.toast", "ui.confirm", "ui.prompt", "ui.pick" -> need("ui.panels", { dialogCall(call) }, refuse("ui.panels"))
            "fs.read", "fs.list", "fs.write", "fs.delete" -> fileCall(call)
            "terminal.run" -> need(TerminalCalls.PERMISSION, { terminalCall(call) }, refuse(TerminalCalls.PERMISSION))
            "clipboard.readText", "clipboard.writeText" -> clipboardCall(call)
            "git.status", "git.log", "git.diff", "git.branches", "git.stage", "git.commit", "git.push" -> gitCall(call)
            "secrets.get", "secrets.set", "secrets.delete", "secrets.keys" ->
                need(SecretCalls.PERMISSION, { secretCall(call) }, refuse(SecretCalls.PERMISSION))
            "notifications.post", "notifications.cancel" ->
                need(NotificationCalls.PERMISSION, { notificationCall(call) }, refuse(NotificationCalls.PERMISSION))
            "net.fetch" -> need("net.fetch", { netCall(call) }, refuse("net.fetch"))
            "editor.open", "editor.goToLine", "editor.save" -> need(NavigateCalls.PERMISSION, { navigateCall(call) }, refuse(NavigateCalls.PERMISSION))
            "editor.decorate", "editor.undecorate" -> need(DecorateCalls.PERMISSION, { decorateCall(call) }, refuse(DecorateCalls.PERMISSION))
            else -> if (StorageCalls.handles(call.method)) {
                answer(call.id, StorageCalls.run(call.method, call.args, data, PluginConfig(plugin.manifest, data)))
            } else {
                val permission = EditorCalls.permission(call.method)
                if (permission == null) {
                    answer(call.id, ApiResult.Err(ApiError.UNKNOWN_METHOD, "WhatCode has no call named \"${call.method.take(80)}\"."))
                } else {
                    need(permission, { editorCall(call, permission) }, refuse(permission))
                }
            }
        }
    }

    /** True while a question of this plugin is on screen, so that it cannot stack them. */
    private var asking = false

    private fun dialogCall(call: PluginCall) {
        val parsed = DialogCalls.parse(call.method, call.args)
        val dialog = parsed.dialog
        if (dialog == null) {
            answer(call.id, ApiResult.invalid(parsed.error.orEmpty()))
            return
        }
        val question = dialog !is PluginDialog.Toast
        if (question && asking) {
            answer(call.id, ApiResult.Err(ApiError.UNAVAILABLE, "A question of this plugin is already open."))
            return
        }
        if (question) asking = true
        val done = AtomicBoolean()
        app.dialog(plugin.manifest, dialog) { result ->
            if (done.compareAndSet(false, true)) {
                post {
                    if (question) asking = false
                    answer(call.id, result)
                }
            }
        }
    }

    // ------------------------------------------------------------------ moving around and marking up

    private fun navigateCall(call: PluginCall) {
        val declared = plugin.manifest.permission(NavigateCalls.PERMISSION) ?: return
        // The project's folder is asked first, so that a path is judged against the project as it is now.
        val needsFolder = call.method == "editor.open"
        fun go(root: String?) = app.navigate { surface ->
            val result = try {
                if (!inForce(declared)) {
                    ApiResult.denied(NavigateCalls.PERMISSION, "The permission \"${NavigateCalls.PERMISSION}\" is no longer in force.")
                } else {
                    NavigateCalls.run(call.method, call.args, root, keptFolder(), surface)
                }
            } catch (e: Exception) {
                ApiResult.Err(ApiError.INTERNAL, "WhatCode could not do that (${e.javaClass.simpleName}).")
            }
            post {
                if (result is ApiResult.Err && result.code == ApiError.PERMISSION_DENIED) log(LogKind.DENIED, LogLevel.WARN, result.message)
                answer(call.id, result)
            }
        }
        if (needsFolder) app.projectFolder { root -> go(root) } else go(null)
    }

    private fun decorateCall(call: PluginCall) {
        val declared = plugin.manifest.permission(DecorateCalls.PERMISSION) ?: return
        val store = decorations
        if (store == null) {
            answer(call.id, ApiResult.Err(ApiError.UNAVAILABLE, "There is nowhere to draw that."))
            return
        }
        val wide = PermissionCatalog.covers(declared.def, declared.scope, "open")
        app.editor { surface ->
            if (status == Status.STOPPED) return@editor
            val result = try {
                when {
                    surface == null -> ApiResult.Err(ApiError.UNAVAILABLE, "There is no editor on screen.")
                    !inForce(declared) -> ApiResult.denied(DecorateCalls.PERMISSION, "The permission \"${DecorateCalls.PERMISSION}\" is no longer in force.")
                    else -> DecorateCalls.run(call.method, call.args, wide, surface, id, plugin.manifest.name, store)
                }
            } catch (e: Exception) {
                ApiResult.Err(ApiError.INTERNAL, "WhatCode could not do that (${e.javaClass.simpleName}).")
            }
            post {
                if (result is ApiResult.Err && result.code == ApiError.PERMISSION_DENIED) log(LogKind.DENIED, LogLevel.WARN, result.message)
                answer(call.id, result)
            }
        }
    }

    /** The folder the plugins are kept in, which no call reaches. It is two above the folder of a plugin's version. */
    private fun keptFolder(): File = plugin.dir.absoluteFile.parentFile!!.parentFile!!.parentFile!!

    // ------------------------------------------------------------------ files and the internet

    /** True while [declared] is in force; looked at again when something that took a while is about to happen. */
    private fun inForce(declared: DeclaredPermission): Boolean =
        status != Status.STOPPED && plugin.state.enabled && PermissionGate.granted(plugin, declared)

    private fun fileCall(call: PluginCall) {
        val permission = FileCalls.permission(call.method) ?: return
        need(permission, {
            val declared = plugin.manifest.permission(permission)!!
            app.projectFolder { root ->
                post {
                    if (inForce(declared)) {
                        // The plugins' own folder is two above the folder of a plugin's version.
                        answer(call.id, FileCalls.run(call.method, call.args, root, keptFolder()))
                    } else {
                        answer(call.id, ApiResult.denied(permission, "The permission \"$permission\" is no longer in force."))
                    }
                }
            }
        }, { message -> answer(call.id, ApiResult.denied(permission, message.orEmpty())) })
    }

    private fun netCall(call: PluginCall) {
        val declared = plugin.manifest.permission("net.fetch") ?: return
        if (fetching >= MAX_FETCHES) {
            answer(call.id, ApiResult.Err(ApiError.UNAVAILABLE, "At most $MAX_FETCHES requests can be on their way at once."))
            return
        }
        fetching++
        // A slow site must not hold back the editor's events.
        unanswered--
        netThreads.execute {
            val result = NetCalls.run(
                call.args,
                allowed = { host -> PermissionCatalog.covers(declared.def, declared.scope, host) },
                stillAllowed = { inForce(declared) },
                transport = net,
            )
            post {
                fetching--
                unanswered++
                if (result is ApiResult.Err && result.code == ApiError.PERMISSION_DENIED) log(LogKind.DENIED, LogLevel.WARN, result.message)
                answer(call.id, result)
            }
        }
    }

    // ------------------------------------------------------------------ clipboard, git, secrets, notifications

    private fun gone(permission: String) = ApiResult.denied(permission, "The permission \"$permission\" is no longer in force.")

    private fun failed(e: Exception) = ApiResult.Err(ApiError.INTERNAL, "WhatCode could not do that (${e.javaClass.simpleName}).")

    private fun clipboardCall(call: PluginCall) {
        val permission = ClipboardCalls.permission(call.method) ?: return
        need(permission, {
            val declared = plugin.manifest.permission(permission)!!
            app.clipboard { surface ->
                val result = try {
                    if (inForce(declared)) ClipboardCalls.run(call.method, call.args, surface) else gone(permission)
                } catch (e: Exception) {
                    failed(e)
                }
                post { answer(call.id, result) }
            }
        }, { message -> answer(call.id, ApiResult.denied(permission, message.orEmpty())) })
    }

    private var gitting = 0

    private fun gitCall(call: PluginCall) {
        val permission = GitCalls.permission(call.method) ?: return
        need(permission, {
            val declared = plugin.manifest.permission(permission)!!
            val level = GitCalls.level(call.method)
            if (level != null && !PermissionCatalog.covers(declared.def, declared.scope, level)) {
                val result = ApiResult.denied(permission, "The plugin did not ask to $level in its plugin.json.")
                log(LogKind.DENIED, LogLevel.WARN, result.message)
                answer(call.id, result)
            } else if (gitting >= MAX_GIT) {
                answer(call.id, ApiResult.Err(ApiError.UNAVAILABLE, "At most $MAX_GIT git calls can be on their way at once."))
            } else {
                gitting++
                // A slow push or an open question must not hold back the editor's events.
                unanswered--
                app.projectFolder { root -> post { planGit(call, declared, root) } }
            }
        }, { message -> answer(call.id, ApiResult.denied(permission, message.orEmpty())) })
    }

    private fun endGit(call: PluginCall, result: ApiResult) {
        gitting--
        unanswered++
        if (result is ApiResult.Err && result.code == ApiError.PERMISSION_DENIED) log(LogKind.DENIED, LogLevel.WARN, result.message)
        answer(call.id, result)
    }

    private fun planGit(call: PluginCall, declared: DeclaredPermission, root: String?) {
        if (!inForce(declared)) return endGit(call, gone(declared.name))
        val planned = GitCalls.plan(call.method, call.args, root, keptFolder())
        val plan = planned.plan ?: return endGit(call, planned.error!!)
        val surface = app.git() ?: return endGit(call, ApiResult.Err(ApiError.UNAVAILABLE, "Git cannot be reached from here."))
        fun run() {
            val done = AtomicBoolean()
            surface.run(root!!, plan.args, plan.stdin) { run: GitRun ->
                if (done.compareAndSet(false, true)) {
                    post {
                        val result = try {
                            plan.shape(run)
                        } catch (e: Exception) {
                            failed(e)
                        }
                        endGit(call, result)
                    }
                }
            }
        }
        val question = plan.confirm ?: return run()
        if (asking) return endGit(call, ApiResult.Err(ApiError.UNAVAILABLE, "A question of this plugin is already open."))
        asking = true
        val answered = AtomicBoolean()
        app.dialog(plugin.manifest, PluginDialog.Confirm("Push", question)) { reply ->
            if (answered.compareAndSet(false, true)) {
                post {
                    asking = false
                    when {
                        !inForce(declared) -> endGit(call, gone(declared.name))
                        reply !is ApiResult.Ok -> endGit(call, reply)
                        reply.value != true -> endGit(call, ApiResult.denied(declared.name, "You did not allow the push."))
                        else -> run()
                    }
                }
            }
        }
    }

    /** Stops the command that is running for this plugin, if one is. */
    @Volatile
    private var stopCommand: (() -> Unit)? = null

    private var commanding = false

    private fun terminalCall(call: PluginCall) {
        val declared = plugin.manifest.permission(TerminalCalls.PERMISSION) ?: return
        if (commanding || asking) {
            answer(call.id, ApiResult.Err(ApiError.UNAVAILABLE, "A command of this plugin is already waiting or running."))
            return
        }
        commanding = true
        // A command that runs for a while must not hold back the editor's events.
        unanswered--
        fun end(result: ApiResult) {
            commanding = false
            unanswered++
            if (result is ApiResult.Err && result.code == ApiError.PERMISSION_DENIED) log(LogKind.DENIED, LogLevel.WARN, result.message)
            answer(call.id, result)
        }
        app.projectFolder { root ->
            post {
                if (!inForce(declared)) return@post end(gone(declared.name))
                val planned = TerminalCalls.plan(call.args, root, keptFolder()) { program -> PermissionCatalog.covers(declared.def, declared.scope, program) }
                val plan = planned.plan ?: return@post end(planned.error!!)
                val surface = app.terminal() ?: return@post end(ApiResult.Err(ApiError.UNAVAILABLE, "There is no terminal to run that in."))
                asking = true
                val answered = AtomicBoolean()
                // Every run is asked about, with the whole command, and what was approved is exactly what is run.
                app.dialog(plugin.manifest, PluginDialog.Confirm("Run a command", plan.confirm, "Run")) { reply ->
                    if (!answered.compareAndSet(false, true)) return@dialog
                    post {
                        asking = false
                        when {
                            !inForce(declared) -> end(gone(declared.name))
                            reply !is ApiResult.Ok -> end(reply)
                            reply.value != true -> end(ApiResult.denied(declared.name, "You did not allow the command."))
                            else -> {
                                log(LogKind.SYSTEM, LogLevel.INFO, "Ran: " + TerminalCalls.display(plan.argv).take(300))
                                val finished = AtomicBoolean()
                                stopCommand = surface.run(plan.cwd, plan.argv, plan.timeoutMs, TerminalCalls.MAX_OUTPUT) { run: TermRun ->
                                    if (finished.compareAndSet(false, true)) {
                                        post {
                                            stopCommand = null
                                            end(try { plan.shape(run) } catch (e: Exception) { failed(e) })
                                        }
                                    }
                                }
                                if (status == Status.STOPPED) stopCommand?.invoke()
                            }
                        }
                    }
                }
            }
        }
    }

    private val secrets: PluginSecrets? by lazy {
        app.secretLock()?.let { PluginSecrets(this.plugin.dir.absoluteFile.parentFile!!.parentFile!!, it) }
    }

    private fun secretCall(call: PluginCall) {
        val result = try {
            SecretCalls.run(call.method, call.args, secrets)
        } catch (e: Exception) {
            failed(e)
        }
        answer(call.id, result)
    }

    private val notices = NotificationLimiter({ System.nanoTime() / 1_000_000 })

    private fun notificationCall(call: PluginCall) {
        val result = try {
            NotificationCalls.run(call.method, call.args, id, plugin.manifest.name, app.notifications(), notices)
        } catch (e: Exception) {
            failed(e)
        }
        answer(call.id, result)
    }

    // ------------------------------------------------------------------ the app's settings

    private fun settingsCall(call: PluginCall) {
        val permission = AppSettingsCalls.permission(call.method) ?: return
        need(permission, {
            val declared = plugin.manifest.permission(permission)
            val store = app.appSettings()
            val result = try {
                if (store == null) ApiResult.Err(ApiError.UNAVAILABLE, "The app's settings cannot be reached.")
                else AppSettingsCalls.run(call.method, call.args, store) { section ->
                    declared != null && PermissionCatalog.covers(declared.def, declared.scope, section)
                }
            } catch (e: Exception) {
                ApiResult.Err(ApiError.INTERNAL, "WhatCode could not do that (${e.javaClass.simpleName}).")
            }
            answer(call.id, result)
        }, { message -> answer(call.id, ApiResult.denied(permission, message.orEmpty())) })
    }

    // ------------------------------------------------------------------ the screen

    private fun uiCall(call: PluginCall) {
        val permission = when (call.method) {
            "ui.setKey", "ui.removeKey" -> "ui.keys"
            "ui.setStatus", "ui.removeStatus" -> "ui.status"
            else -> "ui.panels"
        }
        val page = call.method == "ui.setScreen" && (call.args as? Map<*, *>)?.get("page") != null
        needAll(
            if (page) listOf(permission, "ui.webview") else listOf(permission),
            { runUi(call) },
            { name, message -> answer(call.id, ApiResult.denied(name, message.orEmpty())) },
        )
    }

    /** Checks each of [names] in turn (asking the person where it is a first use), then runs [allowed]; [denied] is told which one failed. */
    private fun needAll(names: List<String>, allowed: () -> Unit, denied: (String, String?) -> Unit) {
        if (names.isEmpty()) {
            allowed()
            return
        }
        need(names.first(), { needAll(names.drop(1), allowed, denied) }, { message -> denied(names.first(), message) })
    }

    private fun runUi(call: PluginCall) {
        val surfaces = surfaces
        if (surfaces == null) {
            answer(call.id, ApiResult.Err(ApiError.UNAVAILABLE, "There is no screen to show that on."))
            return
        }
        val ref = PluginRef(id, plugin.manifest.name)
        val args = call.args
        val named = (args as? Map<*, *>)?.get("id") as? String
        fun withId(what: String, block: (String) -> String?): String? =
            if (named == null) "\"id\" must be the id of $what." else block(named)
        val problem: String? = when (call.method) {
            "ui.setPanel" -> surfaces.setPanel(ref, args)
            "ui.setScreen" -> surfaces.setScreen(ref, args)
            "ui.setKey" -> surfaces.setKey(ref, args)
            "ui.setStatus" -> surfaces.setStatus(ref, args)
            "ui.removePanel" -> withId("a panel") { surfaces.removePanel(ref, it); null }
            "ui.removeScreen" -> withId("a screen") { surfaces.removeScreen(ref, it); null }
            "ui.removeKey" -> withId("a key") { surfaces.removeKey(ref, it); null }
            "ui.removeStatus" -> withId("a status item") { surfaces.removeStatus(ref, it); null }
            "ui.openScreen" -> withId("a screen") { surfaces.requestOpen(id, it) }
            "ui.postToPage" -> withId("a screen") { surfaces.postToPage(id, it, (args as Map<*, *>)["data"]) }
            else -> "WhatCode has no call named \"${call.method.take(80)}\"."
        }
        answer(call.id, if (problem == null) ApiResult.Ok() else ApiResult.invalid(problem))
    }

    private fun subscription(call: PluginCall) {
        val name = (call.args as? Map<*, *>)?.get("name") as? String
        if (name == null || name !in EditorEvent.NAMES) {
            answer(call.id, ApiResult.invalid("There is no event of that name. The events are ${EditorEvent.NAMES.joinToString(", ")}."))
        } else if (call.method == "events.unsubscribe") {
            subscribed.remove(name)
            answer(call.id, ApiResult.Ok())
        } else {
            need(EVENTS_PERMISSION, {
                subscribed.add(name)
                answer(call.id, ApiResult.Ok())
            }, { message -> answer(call.id, ApiResult.denied(EVENTS_PERMISSION, message.orEmpty())) })
        }
    }

    private fun hookSubscription(call: PluginCall) {
        val hook = Hook.of((call.args as? Map<*, *>)?.get("name") as? String)
        if (hook == null) {
            answer(call.id, ApiResult.invalid("There is no hook of that name. The hooks are ${Hook.values().joinToString(", ") { it.key }}."))
        } else if (call.method == "hooks.unregister") {
            hooks.remove(hook.key)
            answer(call.id, ApiResult.Ok())
        } else {
            need(hook.permission, {
                hooks.add(hook.key)
                answer(call.id, ApiResult.Ok())
                changed()
            }, { message -> answer(call.id, ApiResult.denied(hook.permission, message.orEmpty())) })
        }
    }

    private fun editorCall(call: PluginCall, permission: String) {
        val declared = plugin.manifest.permission(permission) ?: return
        val wide = PermissionCatalog.covers(declared.def, declared.scope, "open")
        app.editor { surface ->
            // A plugin that was stopped in the meantime changes nothing.
            if (status == Status.STOPPED) return@editor
            val result = try {
                if (surface == null) ApiResult.Err(ApiError.UNAVAILABLE, "There is no editor on screen.")
                else EditorCalls.run(call.method, call.args, wide, surface, id)
            } catch (e: Exception) {
                ApiResult.Err(ApiError.INTERNAL, "WhatCode could not do that (${e.javaClass.simpleName}).")
            }
            post {
                if (result is ApiResult.Err && result.code == ApiError.PERMISSION_DENIED) log(LogKind.DENIED, LogLevel.WARN, result.message)
                answer(call.id, result)
            }
        }
    }

    private fun fileResult(file: ActiveFile?): ApiResult = when {
        file == null -> ApiResult.Err(ApiError.UNAVAILABLE, "No file is open.")
        file.text == null -> ApiResult.Err(ApiError.UNAVAILABLE, "The file is too long to hand to a plugin.")
        else -> ApiResult.Ok(
            mapOf(
                "id" to file.id,
                "version" to file.version,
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
        scheduleDrain()
    }

    /** Keeps an answer until the thread is free to deliver it, so that answers given together arrive together. */
    private fun answer(call: Long, result: ApiResult) {
        if (status == Status.STOPPED) return
        unanswered--
        replies.add(PluginProtocol.reply(call, result))
        if (deliveryPosted) return
        deliveryPosted = true
        post {
            deliveryPosted = false
            val input = PluginProtocol.batch(replies)
            replies.clear()
            take(entry { it.turn(input, time()) } ?: return@post)
            if (!events.isEmpty) scheduleDrain()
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
        hooks.clear()
        events.clear()
        giveUp()
        surfaces?.clear(id)
        decorations?.clearPlugin(id)
        stopCommand?.invoke()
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

    companion object {
        val defaultNetThreads: Executor = Executors.newCachedThreadPool { r -> Thread(r, "plugin-net").apply { isDaemon = true } }

        private const val MAX_FETCHES = 4
        private const val MAX_GIT = 4
        private const val EVENTS_PERMISSION = "editor.events"
        private const val HOOK_ANSWER = "hooks.answer"
        private const val THREAD_STACK_BYTES = 2L * 1024 * 1024
        private const val MIN_WAKE_MS = 10L
        private const val MAX_PENDING_UI = 100
    }
}
