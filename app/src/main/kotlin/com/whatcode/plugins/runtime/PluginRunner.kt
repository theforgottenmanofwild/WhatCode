package com.whatcode.plugins.runtime

import com.whatcode.plugins.Activation
import com.whatcode.plugins.InstalledPlugin
import com.whatcode.plugins.PermissionCatalog
import com.whatcode.plugins.PermissionGate
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.api.EditorEvent
import com.whatcode.plugins.api.EditorSurface
import com.whatcode.plugins.api.NetTransport
import com.whatcode.plugins.api.PluginDecorations
import com.whatcode.plugins.api.PluginApp
import com.whatcode.plugins.dev.PluginDev
import com.whatcode.plugins.ui.PluginSurfaces
import com.whatcode.plugins.web.HttpsNet
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** A command of a plugin, as the command palette lists it. */
class PluginCommandEntry(val plugin: String, val pluginName: String, val command: String, val title: String)

/**
 * All the plugins: it starts each one when something in its activation list happens, and keeps the running ones in step
 * with what the person chose. A plugin that matches nothing is never loaded. Call it from one thread (the screen's).
 * No Android here (unit tested).
 */
class PluginRunner(
    private val store: PluginStore,
    private val prelude: () -> String,
    private val factory: JsEngineFactory,
    private val app: PluginApp,
    private val logs: PluginLogs,
    private val changed: () -> Unit = {},
    private val graceMs: Long = 1_000,
    private val clock: HookClock,
    hookDeadlineMs: Long = HookChain.DEADLINE_MS,
    providerDeadlineMs: Long = ProviderChain.DEADLINE_MS,
    /** What the plugins put on screen; the screen's glue reads and listens to it. */
    val surfaces: PluginSurfaces = PluginSurfaces(),
    /** Told the installed plugins each time they are read again, so what they add by declaring it can be put in force. */
    private val synced: (List<InstalledPlugin>) -> Unit = {},
    private val net: NetTransport = HttpsNet,
    private val netThreads: Executor = PluginHost.defaultNetThreads,
    /** What the plugins draw on the open files; the screen's glue reads and listens to it. */
    val decorations: PluginDecorations = PluginDecorations(),
    /** The highest limits and the stack size, read as each plugin starts. */
    private val caps: () -> PluginCaps = { PluginCaps() },
) {
    private val chain = HookChain(clock, logs, hookDeadlineMs)
    private val providers = ProviderChain(clock, logs, providerDeadlineMs)
    private val hosts = LinkedHashMap<String, PluginHost>()
    private var installed: List<InstalledPlugin> = emptyList()
    private var started = false
    private var file: Pair<String, String>? = null

    private val watchdog = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "plugin-watchdog").apply { isDaemon = true }
    }

    /** The app is up: plugins that start with it start now. */
    fun appStarted() {
        started = true
        sync()
    }

    /** A file came on screen. Telling the same one twice does nothing. */
    fun fileShown(path: String, language: String) {
        val now = path to language
        if (now == file) return
        file = now
        installed.filter { it.state.enabled && it.manifest.id !in hosts && ActivationMatch.file(it.manifest, path, language) }
            .forEach { start(it) }
    }

    /** True when some enabled plugin may be told what happens in the editor. */
    var listens = false
        private set

    /**
     * Something happened in the editor: hands it to the plugins that hold the permission for it, starting those that
     * wait for an event of this name.
     */
    fun editorEvent(event: EditorEvent) {
        if (!started) return
        for (plugin in installed) {
            if (!plugin.state.enabled) continue
            val permission = plugin.manifest.permission("editor.events") ?: continue
            if (!PermissionGate.granted(plugin, permission)) continue
            if (!event.active && !PermissionCatalog.covers(permission.def, permission.scope, "open")) continue
            val host = hosts[plugin.manifest.id]
                ?: if (Activation.Event(event.name) in plugin.manifest.activation) start(plugin) else continue
            host.offer(event)
        }
    }

    /** The running plugins that step into [hook], in the order they are asked. */
    private fun participants(hook: Hook): List<HookParticipant> = installed.mapNotNull { p ->
        val host = hosts[p.manifest.id] ?: return@mapNotNull null
        val permission = p.manifest.permission(hook.permission) ?: return@mapNotNull null
        if (!host.hooked(hook) || !p.state.enabled || !PermissionGate.granted(p, permission)) return@mapNotNull null
        HookParticipant(p) { h, event, reply -> host.hook(h, event, reply) }
    }

    /** False when nothing has to be asked, so that the action can happen at once, as it does without plugins. */
    fun hooked(hook: Hook): Boolean = participants(hook).isNotEmpty()

    /**
     * Asks the plugins before an action. [done] is told on this thread, at once when nothing steps in. A plugin that
     * has not answered its first-use question yet, or has not started, is not asked.
     */
    fun intercept(subject: HookSubject, surface: EditorSurface?, done: (HookOutcome) -> Unit) {
        // A first-use answer is kept by the store, so what may be read and changed is taken from it as it is now.
        val now = participants(subject.hook).map { who -> HookParticipant(store.get(who.id) ?: who.plugin, who.ask) }
        val own = (subject as? HookSubject.Run)?.command
        chain.run(now.filterNot { who -> who.plugin.manifest.commands.any { own == "plugin.${who.id}.${it.id}" } }, subject, surface, done)
    }

    /**
     * Asks the plugins that make suggestions or explain names ([hook] is [Hook.COMPLETE] or [Hook.HOVER]) about a file
     * of [language], all at once. Only plugins whose permission lists that language, or "*", are asked. [event] builds
     * what each is told, given whether it may read the file being edited. [done] is told on this thread.
     */
    fun provide(hook: Hook, language: String, event: (reads: Boolean) -> Map<String, Any?>, done: (List<ProviderAnswer>) -> Unit) {
        val now = participants(hook).map { who -> HookParticipant(store.get(who.id) ?: who.plugin, who.ask) }.filter { who ->
            val declared = who.plugin.manifest.permission(hook.permission)
            declared != null && PermissionCatalog.covers(declared.def, declared.scope, language.lowercase()) &&
                (!declared.risky || hook.permission in who.plugin.state.firstUse)
        }
        providers.ask(now, hook, { who -> event(who.reaches("editor.read", true)) }, done)
    }

    /** True when some running plugin may be asked [hook] about a file of [language]; false means asking would answer nothing. */
    fun provides(hook: Hook, language: String): Boolean = participants(hook).any { who ->
        val declared = who.plugin.manifest.permission(hook.permission)
        declared != null && PermissionCatalog.covers(declared.def, declared.scope, language.lowercase())
    }

    /** Reads the installed plugins again: after an install, a removal, a switch or a new limit. */
    fun sync() {
        installed = HookOrder.sort(store.list())
        synced(installed)
        listens = installed.any { p ->
            val permission = p.manifest.permission("editor.events")
            p.state.enabled && permission != null && PermissionGate.granted(p, permission)
        }
        val byId = installed.associateBy { it.manifest.id }
        for ((id, host) in hosts.entries.toList()) {
            val now = byId[id]
            if (now == null || !now.state.enabled || now.manifest.version != host.version || now.state.revision != host.revision || now.state.limits != host.choices) {
                host.close()
                hosts.remove(id)
            } else {
                host.update(now)
            }
        }
        if (!started) return
        for (plugin in installed) {
            if (!plugin.state.enabled || plugin.manifest.id in hosts) continue
            val shown = file
            if (ActivationMatch.startup(plugin.manifest) || (shown != null && ActivationMatch.file(plugin.manifest, shown.first, shown.second))) {
                start(plugin)
            }
        }
    }

    /** What the palette lists: what a running plugin registered, and what would start a plugin that is not loaded. */
    fun commands(plugin: String): List<PluginCommandEntry> {
        val p = installed.firstOrNull { it.manifest.id == plugin } ?: return emptyList()
        val permission = p.manifest.permission("ui.commands") ?: return emptyList()
        if (!p.state.enabled || !PermissionGate.granted(p, permission)) return emptyList()
        val host = hosts[plugin]
        return p.manifest.commands
            .filter { c -> if (host == null) ActivationMatch.command(p.manifest, c.id) else c.id in host.registered }
            .map { PluginCommandEntry(plugin, p.manifest.name, it.id, it.title) }
    }

    fun installedIds(): List<String> = installed.map { it.manifest.id }

    fun run(plugin: String, command: String) {
        val host = hosts[plugin] ?: run {
            val p = installed.firstOrNull { it.manifest.id == plugin && it.state.enabled } ?: return
            if (!ActivationMatch.command(p.manifest, command)) return
            start(p)
        }
        host.runCommand(command)
    }

    /** The settings of [plugin] were changed outside it; a running one is told. */
    fun configChanged(plugin: String) {
        hosts[plugin]?.configChanged()
    }

    /** The plugins that declare settings, with their names, for the commands that open their settings pages. */
    fun settingsPage(plugin: String): String? = installed.firstOrNull { it.manifest.id == plugin && it.manifest.settings.isNotEmpty() }?.manifest?.name

    /** The person did something with a piece of a plugin's screen; see [PluginHost.action]. */
    fun action(plugin: String, kind: String, source: String, action: String, item: String?, values: Map<String, Any>) {
        hosts[plugin]?.action(kind, source, action, item, values)
    }

    /** The page of a plugin's screen sent a message. */
    fun pageMessage(plugin: String, screen: String, data: Any?) {
        hosts[plugin]?.pageMessage(screen, data)
    }

    fun status(plugin: String): PluginHost.Status? = hosts[plugin]?.status

    fun stopReason(plugin: String): String? = hosts[plugin]?.stopReason

    /**
     * The files of [plugin] were put in place again, as developer mode does while the version stays the same. A plugin
     * that was loaded (running, or stopped for going over a limit) starts afresh from the new files at once; one that was
     * not loaded stays so until what starts it happens, as it would after an update.
     */
    fun reloaded(plugin: String) {
        val was = hosts.containsKey(plugin)
        sync()
        if (was && plugin !in hosts) installed.firstOrNull { it.manifest.id == plugin && it.state.enabled }?.let { start(it) }
    }

    /** The developer plugins whose folder holds the file at [path], which has just been saved. */
    fun devTargets(path: String): List<String> = PluginDev.affected(installed, path)

    /** Forgets that a plugin was stopped. One that starts with the app starts at once. */
    fun restart(plugin: String) {
        hosts.remove(plugin)?.close()
        sync()
    }

    /** Waits for every plugin to finish what it was given; for tests. */
    fun await() = hosts.values.toList().forEach { it.await() }

    fun close() {
        hosts.values.forEach { it.close() }
        hosts.clear()
        watchdog.shutdownNow()
    }

    private fun start(plugin: InstalledPlugin): PluginHost {
        val id = plugin.manifest.id
        val host = PluginHost(
            plugin, prelude(), factory, app, logs, watchdog,
            caps = caps(),
            approve = { store.approveFirstUse(id, it) },
            changed = changed,
            graceMs = graceMs,
            surfaces = surfaces,
            decorations = decorations,
            net = net,
            netThreads = netThreads,
            data = store.data(id),
        )
        hosts[id] = host
        host.start()
        return host
    }
}
