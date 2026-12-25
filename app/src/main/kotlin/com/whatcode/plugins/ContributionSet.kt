package com.whatcode.plugins

import com.whatcode.editor.snippets.Snippet
import com.whatcode.lsp.ServerDef
import com.whatcode.tasks.ProjectTask
import com.whatcode.ui.AccentColor
import com.whatcode.ui.PluginAccent
import com.whatcode.ui.ThemeSyntax

/** A theme of a plugin that is in force: its accent, with the colours of code that go with it. */
class ThemeEntry(val plugin: String, val pluginName: String, val theme: PluginTheme, val accent: PluginAccent, val syntax: ThemeSyntax)

/** A task of a plugin. [task] is named `Name (Plugin)`, so that it cannot be taken for one of the project's. [approved] is false until the person allows it on first use. */
class TaskEntry(val plugin: String, val pluginName: String, val task: ProjectTask, val approved: Boolean)

/** A language server of a plugin. It is not started until [approved]. */
class ServerEntry(val plugin: String, val pluginName: String, val key: String, val server: PluginServer, val approved: Boolean) {
    fun def(): ServerDef = server.toDef(key)
}

/** A risky permission that a plugin's data needs the person to allow before it takes effect, with what it is for. */
class PendingApproval(val plugin: String, val pluginName: String, val permission: DeclaredPermission, val what: String)

/**
 * What the installed plugins add by declaring it in `contributes`, as it stands now: themes, snippets, tasks and
 * language servers that are in force. Each kind needs its permission: the plugin must be on, a slack permission must be
 * switched on, and a risky one (tasks and servers always are) must have been allowed on first use. A task is listed
 * before that, so that it can be asked about when it is run; a server waits in [servers] with `approved` false, and
 * is not started.
 */
class ContributionSet(
    val themes: List<ThemeEntry> = emptyList(),
    val snippets: List<Snippet> = emptyList(),
    val tasks: List<TaskEntry> = emptyList(),
    val servers: List<ServerEntry> = emptyList(),
    val pending: List<PendingApproval> = emptyList(),
) {
    /** The servers the app may start. */
    fun approvedServers(): List<ServerEntry> = servers.filter { it.approved }

    /** The servers for [language] that wait for the person's approval. */
    fun pendingServersFor(language: String): List<ServerEntry> = servers.filter { !it.approved && language in it.server.languages }

    /** A text that differs whenever anything in the set differs, so that a screen is only told about a real change. */
    fun fingerprint(): String = buildString {
        themes.forEach { append("T|${it.accent.key}|${it.accent.light}|${it.accent.dark}|${it.syntax.light}|${it.syntax.dark}|${it.theme.colorsLight}|${it.theme.colorsDark}\n") }
        snippets.forEach { append("S|${it.prefix}|${it.name}|${it.lang}|${it.body}\n") }
        tasks.forEach { append("K|${it.plugin}|${it.task}|${it.approved}\n") }
        servers.forEach { append("L|${it.key}|${it.server.command}|${it.server.languages.sorted()}|${it.approved}\n") }
        pending.forEach { append("P|${it.plugin}|${it.permission.name}\n") }
    }

    /** The themes by the key their accent is saved under. */
    fun themeByKey(key: String): ThemeEntry? = themes.firstOrNull { it.accent.key == key }

    companion object {
        val EMPTY = ContributionSet()
    }
}

/** The theme as the app uses it, saved under [key]; a theme with no accent of its own has the blue one. */
fun PluginTheme.toAccent(key: String): PluginAccent = PluginAccent.of(
    key, name, accentLight ?: accentDark ?: AccentColor.BLUE.light, accentDark ?: accentLight ?: AccentColor.BLUE.dark,
    colorsLight, colorsDark,
)

/** Works out the [ContributionSet] of the installed plugins. No Android here (unit tested). */
object ContributionSets {

    /** The key a plugin's server has in the catalog of servers: letters, digits, `_` and `-` only, so it is safe in a job name. */
    fun serverKey(plugin: String, server: String): String = "plugin-" + plugin.replace('.', '_') + "-" + server.replace('.', '_')

    fun build(plugins: List<InstalledPlugin>): ContributionSet {
        val themes = ArrayList<ThemeEntry>()
        val snippets = ArrayList<Snippet>()
        val tasks = ArrayList<TaskEntry>()
        val servers = ArrayList<ServerEntry>()
        val pending = ArrayList<PendingApproval>()
        val taskNames = HashSet<String>()
        val serverKeys = HashSet<String>()

        for (p in plugins) {
            val c = p.manifest.contributes
            if (c.isEmpty || !p.state.enabled) continue
            val id = p.manifest.id
            val name = p.manifest.name

            /** True when the permission is in force; a permission that waits for approval is noted in [pending]. [listed] kinds are kept while it waits. */
            fun inForce(permission: String, what: String, hasAny: Boolean, listed: Boolean): Boolean? {
                if (!hasAny) return null
                return when (val gate = PermissionGate.check(p, permission)) {
                    Gate.Allowed -> true
                    is Gate.NeedsApproval -> {
                        pending.add(PendingApproval(id, name, gate.permission, what))
                        if (listed) false else null
                    }
                    is Gate.Denied -> null
                }
            }

            if (inForce(ContributesFile.THEMES, "Themes", c.themes.isNotEmpty(), listed = false) == true) {
                for (t in c.themes) {
                    val accent = t.toAccent(PluginAccent.keyOf(id, t.id))
                    themes.add(ThemeEntry(id, name, t, accent, ThemeSyntax(t.syntaxLight, t.syntaxDark)))
                }
            }
            if (inForce(ContributesFile.SNIPPETS, "Snippets", c.snippets.isNotEmpty(), listed = false) == true) snippets.addAll(c.snippets)
            inForce(ContributesFile.TASKS, "Tasks", c.tasks.isNotEmpty(), listed = true)?.let { approved ->
                for (t in c.tasks) {
                    val shown = "${t.name} ($name)"
                    if (taskNames.add(shown)) tasks.add(TaskEntry(id, name, t.copy(name = shown), approved))
                }
            }
            inForce(ContributesFile.SERVERS, "Language servers", c.servers.isNotEmpty(), listed = true)?.let { approved ->
                for (s in c.servers) {
                    val key = serverKey(id, s.id)
                    if (serverKeys.add(key)) servers.add(ServerEntry(id, name, key, s, approved))
                }
            }
        }
        return ContributionSet(themes, snippets, tasks, servers, pending)
    }
}
