package com.whatcode.plugins

/** One permission as the review screen shows it. */
class ReviewLine(val permission: DeclaredPermission) {
    /** The strong warning: what the plugin could do with this permission, or null when it has none. */
    val warning: String? get() = permission.def.warningFor(permission.scope)
    val strong: Boolean get() = permission.strong

    /** The lighter notice of a permission that the developer marked risky without it being a strong one. */
    val riskyNote: String? get() = if (!strong && permission.markedRisky) MARKED_RISKY else null
    val title: String get() = permission.def.title
    val description: String get() = permission.description
    val reason: String get() = permission.reason
    val mode: PermissionMode get() = permission.mode
    val name: String get() = permission.name
}

/**
 * What the person is shown before a plugin is installed or updated, and on the plugin's own page: the permissions that
 * must be allowed, the ones that can be switched off, and the warnings, strong ones first. A plugin that is built on
 * the device from its source also gets "run commands", with the exact command, whether or not it declares it.
 * No Android here (unit tested).
 */
class PluginReview(
    val manifest: PluginManifest,
    val required: List<ReviewLine>,
    val optional: List<ReviewLine>,
    /** The command that is run to build the plugin, or null when nothing is built. */
    val buildCommand: String?,
    /** What the manifest adds by declaring it (themes, snippets, tasks, language servers), with the commands as they are. */
    val adds: List<ContributionLine> = emptyList(),
) {
    val all: List<ReviewLine> get() = required + optional
    val strong: List<ReviewLine> get() = all.filter { it.strong }
    val hasStrong: Boolean get() = strong.isNotEmpty() || buildCommand != null || adds.any { it.strong }

    /** The warning for reading the person's text and using the internet at once, or null. */
    val combined: String?
        get() {
            val names = all.map { it.name }
            val reads = names.any { it in READS_TEXT }
            return if (reads && "net.fetch" in names) READ_AND_SEND else null
        }

    /** The lines of the banner of strong warnings, the combination first. */
    val strongItems: List<String> get() = listOfNotNull(combined) + strong.map { it.title + ": " + it.description }

    /** One line that says what the plugin asks for. */
    fun summary(): String = summaryOf(all.size, strong.size)

    companion object {
        /** The permissions that hand a plugin some of the text of files. */
        private val READS_TEXT = setOf("fs.read", "editor.read", "editor.events", "editor.complete", "git.read")

        /** The sentence for [total] permissions, [strong] of them with a strong warning; a plugin list says it the same way. */
        fun summaryOf(total: Int, strong: Int): String {
            if (total == 0) return "It asks for no permissions."
            val asks = if (total == 1) "It asks for 1 permission" else "It asks for $total permissions"
            return when {
                strong == 0 -> "$asks, none with a strong warning."
                strong == 1 -> "$asks, 1 with a strong warning."
                else -> "$asks, $strong with a strong warning."
            }
        }

        /** [willBuild] is true when installing runs [PluginSource.build] on the device. */
        fun of(manifest: PluginManifest, willBuild: Boolean = false): PluginReview {
            val build = manifest.source.takeIf { willBuild && it.kind == SourceKind.BUILD }?.build
            val declared = manifest.permissions.toMutableList()
            if (build != null && declared.none { it.name == "terminal.run" }) {
                val def = PermissionCatalog.find("terminal.run")!!
                declared += DeclaredPermission(def, listOf(build.substringBefore(' ')), PermissionMode.STRICT, "Builds the plugin from its source")
            }
            val lines = declared.map { ReviewLine(it) }
            // Strong warnings first; the order the developer wrote is kept within each group.
            fun group(mode: PermissionMode) = lines.filter { it.mode == mode }.sortedBy { if (it.permission.strong) 0 else if (it.permission.markedRisky) 1 else 2 }
            return PluginReview(manifest, group(PermissionMode.STRICT), group(PermissionMode.SLACK), build, manifest.contributes.reviewLines())
        }

    }
}

/**
 * One kind of thing a plugin adds by declaring it in `contributes`: a heading and the lines to read, with the commands
 * word for word. [strong] is for what runs a program, which the review shows with the strong warnings.
 */
class ContributionLine(val title: String, val details: List<String>, val strong: Boolean)

/** What [Contributions] adds, in words for the review screen; nothing for a plugin that adds nothing. */
fun Contributions.reviewLines(): List<ContributionLine> = buildList {
    if (themes.isNotEmpty()) {
        add(
            ContributionLine(
                "Themes",
                themes.map { t ->
                    val parts = listOfNotNull(
                        if (t.accentLight != null || t.accentDark != null) "an accent colour" else null,
                        if (t.syntaxLight.isNotEmpty() || t.syntaxDark.isNotEmpty()) "colours of code" else null,
                    )
                    "${t.name}: ${parts.joinToString(" and ")}"
                },
                strong = false,
            ),
        )
    }
    if (snippets.isNotEmpty()) {
        val words = snippets.joinToString(", ") { it.prefix }
        add(ContributionLine("Snippets", listOf(if (snippets.size == 1) "1 snippet: $words" else "${snippets.size} snippets: $words"), strong = false))
    }
    if (tasks.isNotEmpty()) {
        add(
            ContributionLine(
                "Tasks, which run commands in the terminal environment when you run them",
                tasks.map { t -> "${t.name}: ${t.command}" + if (t.cwd.isNotEmpty()) " (in ${t.cwd})" else "" },
                strong = true,
            ),
        )
    }
    if (servers.isNotEmpty()) {
        add(
            ContributionLine(
                "Language servers, which start programs on this device when a matching file is opened",
                servers.map { s -> "${s.name} (${s.languages.sorted().joinToString(", ")}): ${s.command.joinToString(" ")}" },
                strong = true,
            ),
        )
    }
}

const val READ_AND_SEND = "It can read your files AND use the internet: together it can send your code and anything in it to the sites it lists."

const val MARKED_RISKY = "The developer of this plugin marked this permission as risky."

/** When the plugin's code starts, in words for the person: one line for each activation event. */
fun PluginManifest.whenItStarts(): List<String> = activation.map { a ->
    when (a) {
        Activation.Startup -> "When WhatCode starts"
        is Activation.Command -> "When the command \"${commands.firstOrNull { it.id == a.id }?.title ?: a.id}\" is run"
        is Activation.Language -> "When a ${a.id} file is opened"
        is Activation.FilePattern -> "When a file that matches ${a.glob} is opened"
        is Activation.Event -> when (a.name) {
            "file.opened" -> "When a file is opened"
            "file.closed" -> "When a file is closed"
            "file.saved" -> "When a file is saved"
            "text.changed" -> "When the text of a file changes"
            "cursor.moved" -> "When the cursor moves"
            else -> "When the selection changes"
        }
    }
}

/** Why a use of a permission was not let through. */
enum class DenyReason { PLUGIN_OFF, NOT_DECLARED, SWITCHED_OFF }

/** What the `whatcode` API does when a plugin uses a permission. */
sealed class Gate {
    object Allowed : Gate()

    /** Allowed once the person has approved it: the first use of a risky permission. */
    class NeedsApproval(val permission: DeclaredPermission) : Gate()

    class Denied(val reason: DenyReason, val permission: String) : Gate() {
        val message: String
            get() = when (reason) {
                DenyReason.PLUGIN_OFF -> "The plugin is switched off."
                DenyReason.NOT_DECLARED -> "The plugin did not ask for the permission \"$permission\" in its plugin.json."
                DenyReason.SWITCHED_OFF -> "The permission \"$permission\" is switched off for this plugin."
            }
    }
}

/**
 * The one place that decides whether a plugin may use a permission. A permission the manifest does not list is never
 * allowed; a strict one is allowed while the plugin is on; a slack one also needs its switch on; a risky one needs the
 * person's approval on its first use. No Android here (unit tested).
 */
object PermissionGate {

    fun check(plugin: InstalledPlugin, permission: String): Gate {
        val declared = plugin.manifest.permission(permission) ?: return Gate.Denied(DenyReason.NOT_DECLARED, permission)
        if (!plugin.state.enabled) return Gate.Denied(DenyReason.PLUGIN_OFF, permission)
        if (!granted(plugin, declared)) return Gate.Denied(DenyReason.SWITCHED_OFF, permission)
        if (declared.risky && permission !in plugin.state.firstUse) return Gate.NeedsApproval(declared)
        return Gate.Allowed
    }

    /** Whether the permission is in force, whether or not it still has to be approved on first use. */
    fun granted(plugin: InstalledPlugin, declared: DeclaredPermission): Boolean =
        declared.mode == PermissionMode.STRICT || declared.name !in plugin.state.slackOff
}
