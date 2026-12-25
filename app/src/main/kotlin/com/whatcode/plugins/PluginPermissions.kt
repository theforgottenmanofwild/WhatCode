package com.whatcode.plugins

import com.whatcode.settings.SettingsBackup

/** Whether a plugin cannot run without a permission ([STRICT]) or still runs when the person switches it off ([SLACK]). */
enum class PermissionMode(val key: String) {
    STRICT("strict"),
    SLACK("slack");

    companion object {
        fun of(key: String?): PermissionMode? = values().firstOrNull { it.key == key }
    }
}

/** How a permission's scope is written in a manifest. */
enum class ScopeKind {
    /** No scope at all. */
    NONE,

    /** One word out of [PermissionDef.choices]; the first is the narrowest and is used when the manifest says nothing. */
    CHOICE,

    /** A list of words (hosts, programs); the manifest must give at least one. */
    LIST,

    /** A list of settings sections, or [PermissionCatalog.APP] for all of them, which is also used when the manifest says nothing. */
    SECTIONS,
}

/**
 * One permission a plugin can ask for. [name] is what a manifest and the `whatcode` API call it. [strongChoices] are
 * the scope choices that deserve the strong warning, and [alwaysStrong] makes every scope strong. [warning] says in
 * plain words what the plugin could do with it, and is shown with the strong treatment.
 */
class PermissionDef(
    val name: String,
    val title: String,
    val kind: ScopeKind = ScopeKind.NONE,
    val choices: List<String> = emptyList(),
    val strongChoices: Set<String> = emptySet(),
    val alwaysStrong: Boolean = false,
    val warning: String? = null,
    private val warnings: Map<String, String> = emptyMap(),
    private val describe: (List<String>) -> String,
) {
    fun isStrong(scope: List<String>): Boolean = alwaysStrong || scope.any { it in strongChoices } || (kind == ScopeKind.LIST && STAR in scope)

    fun warningFor(scope: List<String>): String? {
        if (!isStrong(scope)) return null
        scope.firstNotNullOfOrNull { warnings[it] }?.let { return it }
        return warning
    }

    fun describe(scope: List<String>): String = describe.invoke(scope)

    companion object {
        /** The scope word of a list that stands for everything. */
        const val STAR = "*"
    }
}

/**
 * Every permission there is, with the scopes it takes and the words the review screens show. A manifest can ask only
 * for what is listed here. No Android here (unit tested).
 */
object PermissionCatalog {

    private fun join(scope: List<String>) = scope.joinToString(", ")

    /** The scope word of the settings permissions that stands for every section. */
    const val APP = "app"

    private fun sectionNames(scope: List<String>) = scope.joinToString(", ") { SettingsBackup.section(it)?.label ?: it }

    val ALL: List<PermissionDef> = listOf(
        PermissionDef(
            "editor.read", "Read open files", ScopeKind.CHOICE, listOf("active", "open"),
            strongChoices = setOf("open"),
            warning = "It can read the text of every file you have open, including any passwords or keys that are in them.",
        ) { s -> if (s.firstOrNull() == "open") "Read the text of every open file" else "Read the text of the file you are editing" },
        PermissionDef(
            "editor.edit", "Change open files", ScopeKind.CHOICE, listOf("active", "open"),
            strongChoices = setOf("open"),
            warning = "It can change the text of any file you have open.",
        ) { s -> if (s.firstOrNull() == "open") "Change the text of any open file" else "Change the text of the file you are editing" },
        PermissionDef(
            "editor.events", "Follow what happens in the editor", ScopeKind.CHOICE, listOf("active", "open"),
            strongChoices = setOf("open"),
            warning = "It is told about every file you open, save, close and change, and sees the text that changed.",
        ) { s ->
            if (s.firstOrNull() == "open") "Be told when any open file is opened, closed, saved or changed, and when the cursor moves"
            else "Be told which file you are editing, when it is opened, closed, saved or changed, see the text that changes, and know where the cursor is"
        },
        PermissionDef(
            "editor.intercept", "Stop or change actions before they happen",
            alwaysStrong = true,
            warning = "It can cancel or change a save or an edit that is about to happen.",
        ) { "Stop or change a save or an edit before it happens" },
        PermissionDef("editor.navigate", "Open files and move around") { "Open files of the open project, go to a line, and save the file you are editing" },
        PermissionDef("editor.decorate", "Mark up open files", ScopeKind.CHOICE, listOf("active", "open")) { s ->
            if (s.firstOrNull() == "open") "Draw highlights, marks beside the line numbers and short notes in any open file"
            else "Draw highlights, marks beside the line numbers and short notes in the file you are editing"
        },
        PermissionDef(
            "editor.complete", "Suggest words and explain names", ScopeKind.LIST,
            warning = "It is told the word you are typing, and the word under your finger or pointer, in every file you edit, including files that hold passwords or keys.",
        ) { s ->
            if (PermissionDef.STAR in s) "Make suggestions and explain names in every kind of file"
            else "Make suggestions and explain names in these kinds of file: ${join(s)}"
        },
        PermissionDef("fs.read", "Read files", ScopeKind.CHOICE, listOf("project")) { "Read the files of the open project" },
        PermissionDef("fs.write", "Change files", ScopeKind.CHOICE, listOf("project")) { "Change, add and delete files of the open project" },
        PermissionDef(
            "terminal.run", "Run commands", ScopeKind.LIST,
            alwaysStrong = true,
            warning = "It can run commands in the terminal environment, which can do whatever you can do there: read, change and delete your files and use the internet. " +
                "A list of programs does not limit that, because programs such as sh, node and python run whatever they are given. " +
                "You are shown the full command before every run and can refuse it.",
            warnings = mapOf(PermissionDef.STAR to "It can run ANY program in the terminal environment, which can do whatever you can do there. You are shown the full command before every run and can refuse it."),
        ) { s -> if (PermissionDef.STAR in s) "Run any command in the terminal environment" else "Run these programs in the terminal environment: ${join(s)}" },
        PermissionDef(
            "net.fetch", "Use the internet", ScopeKind.LIST,
            alwaysStrong = true,
            warning = "It can send things from this device to the internet and read what comes back.",
            warnings = mapOf(PermissionDef.STAR to "It can send things from this device to any site on the internet and read what comes back."),
        ) { s -> if (PermissionDef.STAR in s) "Connect to any site on the internet" else "Connect to these sites: ${join(s)}" },
        PermissionDef(
            "clipboard.read", "Read the clipboard",
            alwaysStrong = true,
            warning = "It can read whatever you last copied, in any app, which may be a password, a key or a private message.",
        ) { "Read the text on the clipboard while WhatCode is in front" },
        PermissionDef("clipboard.write", "Copy text") { "Put text on the clipboard, replacing what is there" },
        PermissionDef("git.read", "Read the Git history") { "Read the status, branches, history and changes of the open project's repository" },
        PermissionDef(
            "git.write", "Commit and push", ScopeKind.CHOICE, listOf("commit", "push"),
            alwaysStrong = true,
            warning = "It can stage files and commit them under your name, and the repository's own hooks may run when it does.",
            warnings = mapOf("push" to "It can commit under your name and PUSH: your code is published to the remote, which cannot be taken back from here."),
        ) { s -> if (s.firstOrNull() == "push") "Stage, commit and push in the open project's repository" else "Stage and commit in the open project's repository" },
        PermissionDef("secrets", "Keep secrets") { "Keep passwords and tokens of its own, encrypted on this device" },
        PermissionDef("notifications.post", "Show notifications") { "Show notifications under the plugin's name" },
        PermissionDef("ui.commands", "Add commands") { "Add commands to the command palette" },
        PermissionDef("ui.panels", "Add panels and screens") { "Add panels and screens that are drawn by the app" },
        PermissionDef(
            "ui.webview", "Show web pages",
            alwaysStrong = true,
            warning = "A page of its own runs web content. WhatCode blocks its network and files, but cannot be certain that a web view stops every way of reaching the internet.",
        ) { "Show a page of its own inside the app, kept apart from the rest of the app" },
        PermissionDef("ui.keys", "Add key row buttons") { "Add buttons to the row of keys above the keyboard" },
        PermissionDef("ui.status", "Add status items") { "Show items in the status bar" },
        PermissionDef("ui.theme", "Change colors") { "Add themes and syntax colors" },
        PermissionDef("settings.read", "Read the app's settings", ScopeKind.SECTIONS) { s ->
            if (APP in s) "Read the settings of the app" else "Read these settings: ${sectionNames(s)}"
        },
        PermissionDef(
            "settings.write", "Change the app's settings", ScopeKind.SECTIONS,
            alwaysStrong = true,
            warning = "It can change these settings. Some settings start programs on this device or change where your code is sent.",
        ) { s -> if (APP in s) "Change any setting of the app" else "Change these settings: ${sectionNames(s)}" },
        PermissionDef("config.snippets", "Add snippets") { "Add and change snippets" },
        PermissionDef(
            "config.tasks", "Add project tasks",
            alwaysStrong = true,
            warning = "A task is a command that runs in the terminal environment when you run it, and you may not read it first.",
        ) { "Add tasks to the Run panel, which run commands in the terminal environment" },
        PermissionDef(
            "config.lsp", "Add language servers",
            alwaysStrong = true,
            warning = "A language server is a program that the app starts on this device whenever a matching file is opened.",
        ) { "Add language server definitions, which start programs on this device" },
        PermissionDef(
            "app.override", "Replace what the app does",
            alwaysStrong = true,
            warning = "It can stop a command of the app, or run something else in its place.",
        ) { "Replace built-in behavior of the app" },
    )

    private val byName: Map<String, PermissionDef> = ALL.associateBy { it.name }

    fun find(name: String): PermissionDef? = byName[name]

    /** The scope words a manifest gave, or the narrowest default, when there is something to default to. */
    fun defaultScope(def: PermissionDef): List<String>? = when (def.kind) {
        ScopeKind.NONE -> emptyList()
        ScopeKind.CHOICE -> listOf(def.choices.first())
        ScopeKind.LIST -> null
        ScopeKind.SECTIONS -> listOf(APP)
    }

    /**
     * Whether a permission declared with [declared] covers a use that asks for [requested]: a wider editor or file scope
     * covers the narrower one, a host matches itself and the subdomains of a "*.host", a program matches by name, and
     * "*" covers everything in a list.
     */
    fun covers(def: PermissionDef, declared: List<String>, requested: String): Boolean = when (def.kind) {
        ScopeKind.NONE -> true
        ScopeKind.SECTIONS -> APP in declared || requested in declared
        ScopeKind.CHOICE -> {
            val have = declared.firstOrNull()?.let { def.choices.indexOf(it) } ?: -1
            val want = def.choices.indexOf(requested)
            have >= 0 && want >= 0 && want <= have
        }
        ScopeKind.LIST -> when (def.name) {
            "net.fetch" -> declared.any { hostMatches(it, requested.lowercase()) }
            else -> declared.any { it == PermissionDef.STAR || it == requested }
        }
    }

    private fun hostMatches(pattern: String, host: String): Boolean = when {
        pattern == PermissionDef.STAR -> true
        pattern.startsWith("*.") -> host.length > pattern.length - 1 && host.endsWith(pattern.substring(1))
        else -> pattern == host
    }

    /** A host as a manifest writes it: lower case letters, digits, dots and hyphens, or "*." in front, or just "*". */
    fun validHost(host: String): Boolean {
        if (host == PermissionDef.STAR) return true
        val name = host.removePrefix("*.")
        if (name.isEmpty() || name.length > 253) return false
        return name.split('.').all { label -> label.length in 1..63 && label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' } && !label.startsWith('-') && !label.endsWith('-') }
    }

    /** A kind of file as a manifest writes it: its language name in lower case, such as `python` or `c++`, or "*". */
    fun validLanguage(language: String): Boolean =
        language == PermissionDef.STAR || (language.length in 1..30 && language.all { it in 'a'..'z' || it in '0'..'9' || it in "._+#- " } && !language.startsWith('-'))

    /** The scope word that stands for every program; a call must name a real one. */
    const val STAR_PROGRAM = PermissionDef.STAR

    /** A program as a manifest writes it: its name only, with no folder. */
    fun validProgram(program: String): Boolean =
        program == PermissionDef.STAR || (program.length in 1..40 && program.all { it.isLetterOrDigit() || it in "._+-" } && !program.startsWith('-'))
}
