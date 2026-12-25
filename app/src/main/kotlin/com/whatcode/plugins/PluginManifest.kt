package com.whatcode.plugins

import com.whatcode.settings.SettingsBackup

import com.whatcode.plugins.api.EditorEvent
import com.whatcode.lsp.Json

/** One permission as a manifest declares it. */
data class DeclaredPermission(
    val def: PermissionDef,
    /** Empty for a permission without a scope; one word for a choice; the words of a list. */
    val scope: List<String>,
    val mode: PermissionMode,
    val reason: String,
    /** The developer asked for the approval on first use that the strong permissions get. */
    val markedRisky: Boolean = false,
) {
    val name: String get() = def.name

    /** The strong warning applies: the permission is in the set that always gets it, or its scope is. */
    val strong: Boolean get() = def.isStrong(scope)

    /** The permission is approved again on its first use: a strong one, or one the developer marked. */
    val risky: Boolean get() = strong || markedRisky

    val description: String get() = def.describe(scope)
}

/** What starts a plugin's code. A plugin that matches none of these is never loaded. */
sealed class Activation {
    abstract val text: String

    object Startup : Activation() {
        override val text: String = "onStartup"
    }

    data class Command(val id: String) : Activation() {
        override val text: String get() = "onCommand:$id"
    }

    data class Language(val id: String) : Activation() {
        override val text: String get() = "onLanguage:$id"
    }

    data class FilePattern(val glob: String) : Activation() {
        override val text: String get() = "onFilePattern:$glob"
    }

    data class Event(val name: String) : Activation() {
        override val text: String get() = "onEvent:$name"
    }
}

/** A command the manifest lists, so that the palette can show it before the plugin's code has started. */
data class PluginCommand(val id: String, val title: String)

enum class SourceKind(val key: String) { RELEASE("release"), BUILD("build") }

/** Where a plugin's files come from when it is installed from a repository. [build] is the command that makes them. */
data class PluginSource(val kind: SourceKind = SourceKind.RELEASE, val build: String? = null)

data class PluginManifest(
    val id: String,
    val name: String,
    val version: String,
    val api: Int,
    val main: String,
    val description: String,
    val author: String,
    val tags: List<String>,
    val activation: List<Activation>,
    val commands: List<PluginCommand>,
    val permissions: List<DeclaredPermission>,
    val autoUpdate: Boolean,
    val source: PluginSource,
    /** Themes, snippets, tasks and language servers that the manifest declares. */
    val contributes: Contributions = Contributions.NONE,
    /** The settings the plugin declares; the app draws a settings page from them. */
    val settings: List<PluginSettingDecl> = emptyList(),
) {
    /** A plugin holding one of these can make a program run, so whoever can write the sync file must not feed it. */
    val runsPrograms: Boolean get() = permission("terminal.run") != null || permission("settings.write") != null

    fun setting(key: String): PluginSettingDecl? = settings.firstOrNull { it.key == key }

    fun permission(name: String): DeclaredPermission? = permissions.firstOrNull { it.name == name }
}

/** A manifest, or why the file cannot be used. */
class ParsedManifest(val manifest: PluginManifest?, val error: String? = null)

/**
 * The `plugin.json` at the root of a plugin:
 *
 *     { "id": "com.example.todo-lens", "name": "Todo Lens", "version": "1.2.0", "api": 1, "main": "main.js",
 *       "activation": ["onCommand:todo.list"], "commands": [ { "id": "todo.list", "title": "List the TODOs" } ],
 *       "permissions": [ { "name": "editor.read", "scope": "open", "mode": "strict", "reason": "Finds TODO comments" } ] }
 *
 * Everything a plugin can use is declared here and read before any of its code runs. The file comes from outside the
 * app, so nothing in it is trusted: sizes are capped, names are checked, an unknown permission is an error (it would
 * otherwise go unseen in the review), and unknown keys of other kinds are left alone so that a later version can add
 * to the format. No Android here (unit tested).
 */
object PluginManifestFile {

    const val NAME = "plugin.json"
    const val MAX_BYTES = 64 * 1024

    /** The newest API this version of the app speaks. */
    const val API = 1

    val EVENTS = EditorEvent.NAMES

    private const val MAX_PERMISSIONS = 40
    private const val MAX_ACTIVATION = 50
    private const val MAX_COMMANDS = 100
    private const val MAX_TAGS = 10
    private const val MAX_SCOPE_WORDS = 20

    private val ID = Regex("""[a-z][a-z0-9]*(\.[a-z0-9][a-z0-9-]*)+""")
    private val VERSION = Regex("""\d{1,9}\.\d{1,9}\.\d{1,9}(-[0-9A-Za-z.-]{1,30})?""")
    private val COMMAND_ID = Regex("""[A-Za-z0-9][A-Za-z0-9._-]{0,63}""")
    private val WORD = Regex("""[A-Za-z0-9][A-Za-z0-9._+#-]{0,39}""")

    private class Bad(message: String) : Exception(message)

    /** Whether [id] is a plugin id: it is also the name of the plugin's folder, so it can hold nothing else. */
    fun validId(id: String): Boolean = id.length <= 80 && ID.matches(id)

    fun parse(text: String): ParsedManifest = try {
        if (text.length > MAX_BYTES) throw Bad("It is longer than ${MAX_BYTES / 1024} KB.")
        val root = try {
            Json.parse(text.removePrefix("\uFEFF"))
        } catch (e: Json.ParseException) {
            throw Bad("It is not valid JSON: ${e.message}")
        }
        val m = root as? Map<*, *> ?: throw Bad("It must be a JSON object.")
        ParsedManifest(build(m))
    } catch (e: Bad) {
        ParsedManifest(null, e.message)
    }

    private fun build(m: Map<*, *>): PluginManifest {
        val id = string(m, "id", 80, required = true)
        if (!validId(id)) throw Bad("\"id\" must be lower case words joined by dots, like com.example.todo-lens.")
        val name = string(m, "name", 60, required = true)
        val version = string(m, "version", 40, required = true)
        if (!VERSION.matches(version)) throw Bad("\"version\" must look like 1.2.0.")
        val api = (m["api"] as? Long) ?: throw Bad("\"api\" is missing. This version of WhatCode speaks api $API.")
        if (api < 1) throw Bad("\"api\" must be 1 or more.")
        if (api > API) throw Bad("This plugin needs api $api, and this version of WhatCode speaks api $API. Update WhatCode first.")
        val main = path(string(m, "main", 200, required = true), "main")
        if (!main.endsWith(".js") && !main.endsWith(".mjs")) throw Bad("\"main\" must be a .js file.")

        val permissions = permissions(m["permissions"])
        val commands = commands(m["commands"])
        val activation = activation(m["activation"], commands, permissions)
        if (commands.isNotEmpty() && permissions.none { it.name == "ui.commands" }) {
            throw Bad("It lists commands, so it needs the \"ui.commands\" permission.")
        }
        val autoUpdate = when (val v = m["autoUpdate"]) {
            null -> true
            is Boolean -> v
            else -> throw Bad("\"autoUpdate\" is true or false.")
        }
        return PluginManifest(
            id = id,
            name = name,
            version = version,
            api = api.toInt(),
            main = main,
            description = string(m, "description", 500, required = false),
            author = string(m, "author", 80, required = false),
            tags = tags(m["tags"]),
            activation = activation,
            commands = commands,
            permissions = permissions,
            autoUpdate = autoUpdate,
            source = source(m["source"]),
            contributes = try {
                ContributesFile.parse(m["contributes"], permissions)
            } catch (e: ContributesError) {
                throw Bad(e.message ?: "\"contributes\" cannot be used.")
            },
            settings = try {
                PluginSettingsFile.parse(m["settings"])
            } catch (e: PluginSettingsError) {
                throw Bad(e.message ?: "\"settings\" cannot be used.")
            },
        )
    }

    private fun string(m: Map<*, *>, key: String, max: Int, required: Boolean): String {
        val v = m[key] ?: if (required) throw Bad("\"$key\" is missing.") else return ""
        val s = (v as? String)?.trim() ?: throw Bad("\"$key\" must be text.")
        if (required && s.isEmpty()) throw Bad("\"$key\" is empty.")
        return text(s, key, max)
    }

    /** Text that is shown to the person: no line breaks or control characters, and none that turn the text round. */
    private fun text(s: String, what: String, max: Int): String {
        if (s.length > max) throw Bad("\"$what\" is longer than $max characters.")
        if (s.any { it < ' ' || it == '\u007F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' || it == '\u200E' || it == '\u200F' }) {
            throw Bad("\"$what\" has a line break or a control character.")
        }
        return s
    }

    /** A path inside the plugin, written with slashes, with no way out of it. */
    private fun path(value: String, what: String): String {
        val p = value.removePrefix("./")
        if (p.isEmpty() || p.startsWith("/") || p.contains('\\') || p.contains('\u0000') || p.split('/').any { it.isEmpty() || it == "." || it == ".." }) {
            throw Bad("\"$what\" must be a path inside the plugin.")
        }
        return p
    }

    private fun tags(v: Any?): List<String> {
        if (v == null) return emptyList()
        val list = v as? List<*> ?: throw Bad("\"tags\" must be a list.")
        if (list.size > MAX_TAGS) throw Bad("\"tags\" has more than $MAX_TAGS entries.")
        return list.map { t ->
            val s = (t as? String)?.trim()?.lowercase() ?: throw Bad("Every tag must be text.")
            if (!WORD.matches(s)) throw Bad("The tag \"$s\" is not understood.")
            s
        }.distinct()
    }

    private fun commands(v: Any?): List<PluginCommand> {
        if (v == null) return emptyList()
        val list = v as? List<*> ?: throw Bad("\"commands\" must be a list.")
        if (list.size > MAX_COMMANDS) throw Bad("\"commands\" has more than $MAX_COMMANDS entries.")
        val commands = list.mapIndexed { i, item ->
            val c = item as? Map<*, *> ?: throw Bad("Command ${i + 1} is not an object.")
            val id = string(c, "id", 64, required = true)
            if (!COMMAND_ID.matches(id)) throw Bad("The command id \"$id\" is not understood.")
            PluginCommand(id, string(c, "title", 80, required = true))
        }
        commands.groupBy { it.id }.entries.firstOrNull { it.value.size > 1 }?.let { throw Bad("Two commands are called \"${it.key}\".") }
        return commands
    }

    private fun activation(v: Any?, commands: List<PluginCommand>, permissions: List<DeclaredPermission>): List<Activation> {
        val list = v as? List<*> ?: throw Bad("\"activation\" must list when the plugin starts, for example [\"onStartup\"].")
        if (list.isEmpty()) throw Bad("\"activation\" is empty, so the plugin would never start.")
        if (list.size > MAX_ACTIVATION) throw Bad("\"activation\" has more than $MAX_ACTIVATION entries.")
        val events = list.map { item ->
            val s = (item as? String)?.trim() ?: throw Bad("Every entry of \"activation\" must be text.")
            text(s, "activation", 120)
            val kind = s.substringBefore(':')
            val arg = s.substringAfter(':', "")
            when {
                s == "onStartup" -> Activation.Startup
                kind == "onCommand" && arg.isNotEmpty() -> {
                    if (commands.none { it.id == arg }) throw Bad("\"$s\" names a command that \"commands\" does not list.")
                    Activation.Command(arg)
                }
                kind == "onLanguage" && WORD.matches(arg) -> Activation.Language(arg.lowercase())
                kind == "onFilePattern" && arg.isNotEmpty() && arg.length <= 100 && !arg.startsWith("/") && !arg.contains("..") -> Activation.FilePattern(arg)
                kind == "onEvent" && arg in EVENTS -> {
                    if (permissions.none { it.name == "editor.events" }) throw Bad("\"$s\" needs the \"editor.events\" permission.")
                    Activation.Event(arg)
                }
                kind == "onEvent" -> throw Bad("There is no event \"$arg\". The events are ${EVENTS.joinToString(", ")}.")
                else -> throw Bad("\"$s\" is not an activation event. Use onStartup, onCommand:<id>, onLanguage:<id>, onFilePattern:<glob> or onEvent:<name>.")
            }
        }
        return events.distinct()
    }

    private fun permissions(v: Any?): List<DeclaredPermission> {
        if (v == null) return emptyList()
        val list = v as? List<*> ?: throw Bad("\"permissions\" must be a list.")
        if (list.size > MAX_PERMISSIONS) throw Bad("\"permissions\" has more than $MAX_PERMISSIONS entries.")
        val declared = list.mapIndexed { i, item -> permission(item, i + 1) }
        declared.groupBy { it.name }.entries.firstOrNull { it.value.size > 1 }?.let { throw Bad("The permission \"${it.key}\" is listed twice.") }
        return declared
    }

    private fun permission(item: Any?, number: Int): DeclaredPermission {
        val p = item as? Map<*, *> ?: throw Bad("Permission $number is not an object.")
        val name = (p["name"] as? String)?.trim().orEmpty()
        if (name.isEmpty()) throw Bad("Permission $number has no \"name\".")
        val def = PermissionCatalog.find(name) ?: throw Bad("There is no permission called \"$name\".")
        val mode = PermissionMode.of(p["mode"] as? String)
            ?: throw Bad("\"$name\" needs a \"mode\", \"strict\" or \"slack\".")
        val reason = string(p, "reason", 200, required = true)
        val risky = when (val r = p["risky"]) {
            null -> false
            is Boolean -> r
            else -> throw Bad("\"$name\": \"risky\" is true or false.")
        }
        return DeclaredPermission(def, scope(def, p["scope"]), mode, reason, risky)
    }

    private fun scope(def: PermissionDef, v: Any?): List<String> = when (def.kind) {
        ScopeKind.NONE -> {
            if (v != null) throw Bad("\"${def.name}\" does not take a scope.")
            emptyList()
        }
        ScopeKind.CHOICE -> {
            if (v == null) PermissionCatalog.defaultScope(def)!!
            else {
                val s = v as? String ?: throw Bad("The scope of \"${def.name}\" is one of ${def.choices.joinToString(", ")}.")
                if (s !in def.choices) throw Bad("The scope of \"${def.name}\" is one of ${def.choices.joinToString(", ")}, not \"${text(s, "scope", 40)}\".")
                listOf(s)
            }
        }
        ScopeKind.SECTIONS -> {
            val words = when (v) {
                null -> PermissionCatalog.defaultScope(def)!!
                is String -> listOf(v)
                is List<*> -> v.map { it as? String ?: throw Bad("Every scope entry of \"${def.name}\" must be text.") }
                else -> throw Bad("The scope of \"${def.name}\" is \"app\" or a list of settings sections.")
            }
            if (words.isEmpty()) throw Bad("The scope of \"${def.name}\" is empty.")
            words.firstOrNull { it != PermissionCatalog.APP && SettingsBackup.section(it) == null }
                ?.let { throw Bad("\"${text(it, "scope", 80)}\" is not a settings section.") }
            if (PermissionCatalog.APP in words) listOf(PermissionCatalog.APP) else words.distinct()
        }
        ScopeKind.LIST -> {
            val words = when (v) {
                is String -> listOf(v)
                is List<*> -> v.map { it as? String ?: throw Bad("Every scope entry of \"${def.name}\" must be text.") }
                else -> throw Bad("\"${def.name}\" needs a scope: ${scopeNoun(def, plural = true)}.")
            }.map { it.trim() }
            if (words.isEmpty()) throw Bad("The scope of \"${def.name}\" is empty.")
            if (words.size > MAX_SCOPE_WORDS) throw Bad("The scope of \"${def.name}\" has more than $MAX_SCOPE_WORDS entries.")
            for (w in words) {
                val ok = when (def.name) {
                    "net.fetch" -> PermissionCatalog.validHost(w)
                    "editor.complete" -> PermissionCatalog.validLanguage(w)
                    else -> PermissionCatalog.validProgram(w)
                }
                if (!ok) throw Bad("\"${text(w, "scope", 80)}\" is not ${scopeNoun(def, plural = false)}.")
            }
            words.distinct()
        }
    }

    private fun scopeNoun(def: PermissionDef, plural: Boolean): String = when (def.name) {
        "net.fetch" -> if (plural) "a list of hosts" else "a host name like api.github.com or *.example.com"
        "editor.complete" -> if (plural) "a list of languages, or \"*\"" else "a language name like python"
        else -> if (plural) "a list of programs, or \"*\"" else "a program name"
    }

    private fun source(v: Any?): PluginSource {
        if (v == null) return PluginSource()
        val s = v as? Map<*, *> ?: throw Bad("\"source\" must be an object.")
        val kind = when (val k = s["kind"] ?: "release") {
            "release" -> SourceKind.RELEASE
            "build" -> SourceKind.BUILD
            else -> throw Bad("\"source.kind\" is \"release\" or \"build\", not \"${(k as? String)?.let { text(it, "kind", 40) } ?: "?"}\".")
        }
        if (kind == SourceKind.RELEASE) return PluginSource(kind)
        val build = (s["build"] as? String)?.trim().orEmpty()
        if (build.isEmpty()) throw Bad("A plugin that is built from source needs \"source.build\", the command that builds it.")
        return PluginSource(kind, text(build, "source.build", 500))
    }
}
