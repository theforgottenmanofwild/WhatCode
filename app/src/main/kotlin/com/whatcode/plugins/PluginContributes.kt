package com.whatcode.plugins

import com.whatcode.editor.SyntaxRole
import com.whatcode.editor.snippets.Snippet
import com.whatcode.editor.snippets.SnippetFile
import com.whatcode.lsp.InstallSource
import com.whatcode.lsp.ServerDef
import com.whatcode.lsp.ServerSpec
import com.whatcode.settings.TerminalSettings
import com.whatcode.tasks.ProjectTask
import com.whatcode.tasks.TasksFile
import com.whatcode.ui.ThemeColor

/** A theme a plugin brings: an accent for each of the light and dark themes, colours for kinds of code and colours of the screens. */
class PluginTheme(
    val id: String,
    val name: String,
    val accentLight: Int?,
    val accentDark: Int?,
    val syntaxLight: Map<SyntaxRole, Int>,
    val syntaxDark: Map<SyntaxRole, Int>,
    val colorsLight: Map<ThemeColor, Int> = emptyMap(),
    val colorsDark: Map<ThemeColor, Int> = emptyMap(),
)

/** A language server a plugin names. [command] starts it speaking LSP over stdin and stdout; the first word is the program. */
class PluginServer(
    val id: String,
    val name: String,
    val languages: Set<String>,
    val rootMarkers: List<String>,
    val command: List<String>,
    val description: String,
    val looseFiles: Boolean,
) {
    /** The definition the app's language server code uses. [key] is unique over all plugins. */
    fun toDef(key: String): ServerDef = ServerDef(
        spec = ServerSpec(key, name, languages, rootMarkers, priority = 50, looseFiles = looseFiles),
        binary = command.first(),
        launch = command,
        sources = emptyMap<TerminalSettings.Backend, List<InstallSource>>(),
        description = description,
        defaultEnabled = true,
        external = true,
    )
}

/**
 * What a plugin adds to the app by declaring it in `plugin.json`, under `contributes`: themes, snippets, tasks and
 * language servers. They are data, so they work without the plugin's code running, the install review can show them
 * exactly (a task's command, a server's command line), and each kind needs its permission.
 */
class Contributions(
    val themes: List<PluginTheme> = emptyList(),
    val snippets: List<Snippet> = emptyList(),
    val tasks: List<ProjectTask> = emptyList(),
    val servers: List<PluginServer> = emptyList(),
) {
    val isEmpty: Boolean get() = themes.isEmpty() && snippets.isEmpty() && tasks.isEmpty() && servers.isEmpty()

    companion object {
        val NONE = Contributions()
    }
}

/** Why a `contributes` block cannot be used. */
class ContributesError(message: String) : Exception(message)

/**
 * Reads the `contributes` block of a manifest:
 *
 *     "contributes": {
 *       "themes": [ { "id": "ocean", "name": "Ocean", "accent": { "light": "#176EB5", "dark": "#65B2F7" }, "syntax": { "keyword": "#569CD6" } } ],
 *       "snippets": [ { "prefix": "tl", "name": "Todo line", "body": "// TODO: $1", "lang": "Python" } ],
 *       "tasks": [ { "name": "Lint", "command": "make lint", "run": "background" } ],
 *       "servers": [ { "id": "py", "name": "My Python server", "languages": ["Python"], "command": ["my-ls", "--stdio"] } ]
 *     }
 *
 * It comes from outside the app, so nothing in it is trusted: sizes are capped, colours are plain `#RRGGBB`, and the
 * snippets, tasks and servers go through the same checks as the ones a person writes. No Android here (unit tested).
 */
object ContributesFile {

    const val MAX_THEMES = 50
    const val MAX_SNIPPETS = 200
    const val MAX_SERVERS = 10
    private const val MAX_COMMAND_WORDS = 20
    private const val MAX_COMMAND_WORD = 300
    private const val MAX_MARKERS = 10

    private val ID = Regex("""[A-Za-z0-9][A-Za-z0-9_.-]{0,39}""")
    private val COLOR = Regex("""#[0-9A-Fa-f]{6}""")
    private val WORD = Regex("""[A-Za-z0-9][A-Za-z0-9._+#-]{0,39}""")

    /** The permission each kind needs. */
    const val THEMES = "ui.theme"
    const val SNIPPETS = "config.snippets"
    const val TASKS = "config.tasks"
    const val SERVERS = "config.lsp"

    fun parse(v: Any?, permissions: List<DeclaredPermission>): Contributions {
        if (v == null) return Contributions.NONE
        val m = v as? Map<*, *> ?: throw ContributesError("\"contributes\" must be an object.")
        fun need(kind: String, permission: String) {
            if (permissions.none { it.name == permission }) throw ContributesError("\"contributes.$kind\" needs the \"$permission\" permission.")
        }
        val themes = list(m, "themes").also { if (it.isNotEmpty()) need("themes", THEMES) }.let { themes(it) }
        val snippets = list(m, "snippets").also { if (it.isNotEmpty()) need("snippets", SNIPPETS) }.let { snippets(it) }
        val rawTasks = list(m, "tasks")
        val tasks = if (rawTasks.isEmpty()) emptyList() else {
            need("tasks", TASKS)
            val parsed = TasksFile.fromList(rawTasks)
            parsed.error?.let { throw ContributesError("\"contributes.tasks\": $it") }
            parsed.tasks
        }
        val servers = list(m, "servers").also { if (it.isNotEmpty()) need("servers", SERVERS) }.let { servers(it) }
        return Contributions(themes, snippets, tasks, servers)
    }

    private fun list(m: Map<*, *>, key: String): List<*> = when (val v = m[key]) {
        null -> emptyList<Any?>()
        is List<*> -> v
        else -> throw ContributesError("\"contributes.$key\" must be a list.")
    }

    private fun text(m: Map<*, *>, key: String, where: String, max: Int, required: Boolean = true): String {
        val v = m[key] ?: if (required) throw ContributesError("$where: \"$key\" is missing.") else return ""
        val s = (v as? String)?.trim() ?: throw ContributesError("$where: \"$key\" must be text.")
        if (required && s.isEmpty()) throw ContributesError("$where: \"$key\" is empty.")
        if (s.length > max) throw ContributesError("$where: \"$key\" is longer than $max characters.")
        return s
    }

    /** A line of text that is shown to the person: no control characters or marks that turn text round. */
    private fun plain(s: String, where: String, key: String): String {
        if (s.any { it < ' ' || it == '\u007F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' || it == '\u200E' || it == '\u200F' }) {
            throw ContributesError("$where: \"$key\" has a line break or a control character.")
        }
        return s
    }

    private fun color(v: Any?, where: String): Int {
        val s = v as? String ?: throw ContributesError("$where: a colour is text like #176EB5.")
        if (!COLOR.matches(s)) throw ContributesError("$where: \"${s.take(20)}\" is not a colour like #176EB5.")
        return (0xFF000000L or s.substring(1).toLong(16)).toInt()
    }

    // ------------------------------------------------------------------ themes

    internal fun themes(list: List<*>, path: String = "contributes.themes"): List<PluginTheme> {
        if (list.size > MAX_THEMES) throw ContributesError("\"$path\" has more than $MAX_THEMES entries.")
        val out = list.mapIndexed { i, item ->
            val where = "$path[$i]"
            val t = item as? Map<*, *> ?: throw ContributesError("$where: it must be an object.")
            val id = text(t, "id", where, 40)
            if (!ID.matches(id)) throw ContributesError("$where: \"id\" must be a short name of letters, digits and . _ -")
            val name = plain(text(t, "name", where, 40), where, "name")
            var light: Int? = null
            var dark: Int? = null
            when (val a = t["accent"]) {
                null -> Unit
                is String -> {
                    light = color(a, "$where.accent")
                    dark = light
                }
                is Map<*, *> -> {
                    if (a.keys.any { it != "light" && it != "dark" }) throw ContributesError("$where.accent: it has \"light\" and \"dark\" colours.")
                    a["light"]?.let { light = color(it, "$where.accent.light") }
                    a["dark"]?.let { dark = color(it, "$where.accent.dark") }
                }
                else -> throw ContributesError("$where.accent: it is a colour, or an object with \"light\" and \"dark\".")
            }
            var syntaxLight = emptyMap<SyntaxRole, Int>()
            var syntaxDark = emptyMap<SyntaxRole, Int>()
            when (val s = t["syntax"]) {
                null -> Unit
                is Map<*, *> -> {
                    val split = s.isNotEmpty() && s.keys.all { it == "light" || it == "dark" }
                    if (split) {
                        syntaxLight = roles(s["light"], "$where.syntax.light")
                        syntaxDark = roles(s["dark"], "$where.syntax.dark")
                    } else {
                        syntaxLight = roles(s, "$where.syntax")
                        syntaxDark = syntaxLight
                    }
                }
                else -> throw ContributesError("$where.syntax: it is an object of colours by kind of code.")
            }
            var colorsLight = emptyMap<ThemeColor, Int>()
            var colorsDark = emptyMap<ThemeColor, Int>()
            when (val c = t["colors"]) {
                null -> Unit
                is Map<*, *> -> {
                    if (c.isNotEmpty() && c.keys.all { it == "light" || it == "dark" }) {
                        colorsLight = screenColors(c["light"], "$where.colors.light")
                        colorsDark = screenColors(c["dark"], "$where.colors.dark")
                    } else {
                        // One set cannot fit both: a background of the light theme is no background of the dark one.
                        throw ContributesError("$where.colors: give them under \"light\" and \"dark\".")
                    }
                }
                else -> throw ContributesError("$where.colors: it is an object with \"light\" and \"dark\".")
            }
            if (light == null && dark == null && syntaxLight.isEmpty() && syntaxDark.isEmpty() && colorsLight.isEmpty() && colorsDark.isEmpty()) {
                throw ContributesError("$where: it has no accent and no syntax colours, and no screen colours.")
            }
            PluginTheme(id, name, light, dark, syntaxLight, syntaxDark, colorsLight, colorsDark)
        }
        out.groupBy { it.id }.entries.firstOrNull { it.value.size > 1 }?.let { throw ContributesError("Two themes are called \"${it.key}\".") }
        return out
    }

    private fun screenColors(v: Any?, where: String): Map<ThemeColor, Int> {
        if (v == null) return emptyMap()
        val m = v as? Map<*, *> ?: throw ContributesError("$where: it is an object of colours by name.")
        val out = LinkedHashMap<ThemeColor, Int>()
        for ((k, c) in m) {
            val role = ThemeColor.from(k as? String ?: "") ?: throw ContributesError("$where: there is no colour called \"${(k as? String)?.take(30)}\". They are ${ThemeColor.values().joinToString(", ") { it.key }}.")
            out[role] = color(c, "$where.${role.key}")
        }
        return out
    }

    private fun roles(v: Any?, where: String): Map<SyntaxRole, Int> {
        if (v == null) return emptyMap()
        val m = v as? Map<*, *> ?: throw ContributesError("$where: it is an object of colours by kind of code.")
        val out = LinkedHashMap<SyntaxRole, Int>()
        for ((k, c) in m) {
            val role = SyntaxRole.from(k as? String ?: "") ?: throw ContributesError("$where: there is no kind of code called \"${(k as? String)?.take(30)}\". They are ${SyntaxRole.values().joinToString(", ") { it.key }}.")
            out[role] = color(c, "$where.${role.key}")
        }
        return out
    }

    // ------------------------------------------------------------------ snippets

    private fun snippets(list: List<*>): List<Snippet> {
        if (list.size > MAX_SNIPPETS) throw ContributesError("\"contributes.snippets\" has more than $MAX_SNIPPETS entries.")
        val out = ArrayList<Snippet>()
        list.forEachIndexed { i, item ->
            val where = "contributes.snippets[$i]"
            val s = item as? Map<*, *> ?: throw ContributesError("$where: it must be an object.")
            val prefix = text(s, "prefix", where, 40)
            val name = text(s, "name", where, 80, required = false).ifEmpty { prefix }
            val body = (s["body"] as? String) ?: throw ContributesError("$where: \"body\" must be text.")
            val lang = (s["lang"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            SnippetFile.problem(prefix, name, body, lang, out)?.let { throw ContributesError("$where: $it") }
            out.add(Snippet(prefix, name, body, lang))
        }
        return out
    }

    // ------------------------------------------------------------------ servers

    private fun servers(list: List<*>): List<PluginServer> {
        if (list.size > MAX_SERVERS) throw ContributesError("\"contributes.servers\" has more than $MAX_SERVERS entries.")
        val out = list.mapIndexed { i, item ->
            val where = "contributes.servers[$i]"
            val s = item as? Map<*, *> ?: throw ContributesError("$where: it must be an object.")
            val id = text(s, "id", where, 40)
            if (!ID.matches(id)) throw ContributesError("$where: \"id\" must be a short name of letters, digits and . _ -")
            val name = plain(text(s, "name", where, 60), where, "name")
            val languages = strings(s["languages"], "$where.languages", 20, required = true).toSet()
            val markers = strings(s["rootMarkers"], "$where.rootMarkers", MAX_MARKERS, required = false)
            for (m in markers) if (m.length > 80 || m.contains('/') || m.contains('\\') || m == ".." || m.any { it < ' ' }) throw ContributesError("$where.rootMarkers: \"${m.take(30)}\" must be a file name.")
            val command = strings(s["command"], "$where.command", MAX_COMMAND_WORDS, required = true)
            for (w in command) if (w.length > MAX_COMMAND_WORD || w.any { it < ' ' && it != '\t' }) throw ContributesError("$where.command: a word is too long or has a control character.")
            if (!PermissionCatalog.validProgram(command.first()) || command.first() == "*") {
                throw ContributesError("$where.command: the first word must be the name of a program, with no folder.")
            }
            val looseFiles = when (val l = s["looseFiles"]) {
                null -> false
                is Boolean -> l
                else -> throw ContributesError("$where.looseFiles: it is true or false.")
            }
            PluginServer(id, name, languages, markers, command, plain(text(s, "description", where, 200, required = false), where, "description"), looseFiles)
        }
        out.groupBy { it.id }.entries.firstOrNull { it.value.size > 1 }?.let { throw ContributesError("Two servers are called \"${it.key}\".") }
        return out
    }

    private fun strings(v: Any?, where: String, max: Int, required: Boolean): List<String> {
        if (v == null) {
            if (required) throw ContributesError("$where: it is missing.")
            return emptyList()
        }
        val list = v as? List<*> ?: throw ContributesError("$where: it must be a list of text.")
        if (list.isEmpty() && required) throw ContributesError("$where: it is empty.")
        if (list.size > max) throw ContributesError("$where: it has more than $max entries.")
        return list.map { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } ?: throw ContributesError("$where: every entry must be text.") }
    }
}
