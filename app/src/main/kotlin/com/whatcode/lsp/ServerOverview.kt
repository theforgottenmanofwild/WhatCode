package com.whatcode.lsp

/**
 * Says which language servers serve the file on screen and what each of them can do, for the card behind **Servers of
 * this file** in the more actions. A phone can have two servers on one file (a language server and a linter, say), and
 * their abilities are put together when the editor asks, so this is the one place that tells them apart: what each says
 * it can do (what it declared when it started), and which of those the person switched off on that server's page.
 *
 * Plain logic like [Problems] and [Breadcrumbs], so it is unit tested without Android.
 */
object ServerOverview {

    /**
     * One server of the file. [can] is what it can do and is switched on, [off] what it can do but is switched off on its
     * page (see [LspServerSettings.Feature]); [can] is null while it has not said what it can do, which is when it is
     * not running.
     */
    class Entry(
        val name: String,
        val phase: LspScheduler.Phase,
        val message: String?,
        val can: List<String>?,
        val off: List<String>,
    )

    /** A thing a server can do: the words for it, the switch on the server's page that governs it, and how to tell from what it declared. */
    private class Ability(val words: String, val feature: LspServerSettings.Feature?, val has: (LspClient.Capabilities) -> Boolean)

    /**
     * In the order of the settings page. Errors and warnings come first: a server pushes them without being asked, so
     * every server of a file has them, and a server that can do nothing else is still doing that.
     */
    private val ABILITIES = listOf(
        Ability("errors and warnings", LspServerSettings.Feature.DIAGNOSTICS) { true },
        Ability("suggestions", LspServerSettings.Feature.COMPLETION) { it.completion },
        Ability("information on a name", LspServerSettings.Feature.HOVER) { it.hover },
        Ability("signatures", LspServerSettings.Feature.SIGNATURE) { it.signatureHelp },
        Ability("quick fixes", LspServerSettings.Feature.CODE_ACTIONS) { it.codeAction },
        Ability("go to definition", LspServerSettings.Feature.NAVIGATION) { it.definition },
        Ability("references", LspServerSettings.Feature.NAVIGATION) { it.references },
        Ability("symbols in the file", LspServerSettings.Feature.NAVIGATION) { it.documentSymbol },
        Ability("symbols in the project", LspServerSettings.Feature.NAVIGATION) { it.workspaceSymbol },
        // Renaming has no switch of its own: it is asked for by a person, never in the background.
        Ability("renaming", null) { it.rename },
        Ability("formatting", LspServerSettings.Feature.FORMATTING) { it.formatting },
        Ability("semantic colors", LspServerSettings.Feature.SEMANTIC_TOKENS) { it.semanticTokens },
        Ability("inlay hints", LspServerSettings.Feature.INLAY_HINTS) { it.inlayHint },
        Ability("code lens", LspServerSettings.Feature.CODE_LENS) { it.codeLens },
        Ability("call and type hierarchy", LspServerSettings.Feature.HIERARCHY) { it.callHierarchy || it.typeHierarchy },
        Ability("smarter expand selection", LspServerSettings.Feature.SELECTION_RANGES) { it.selectionRange },
        Ability("folding blocks", LspServerSettings.Feature.FOLDING) { it.foldingRange },
        Ability("links in the text", LspServerSettings.Feature.LINKS) { it.documentLink },
    )

    /**
     * The entry for one server. [caps] is what it declared, or null when it is not running; [isOn] says whether a switch
     * on the server's page is on (a remote server has none, so all of them are).
     */
    fun entry(
        name: String,
        phase: LspScheduler.Phase,
        message: String?,
        caps: LspClient.Capabilities?,
        isOn: (LspServerSettings.Feature) -> Boolean,
    ): Entry {
        if (caps == null) return Entry(name, phase, message, null, emptyList())
        val has = ABILITIES.filter { it.has(caps) }
        val switchedOff = has.filter { it.feature != null && !isOn(it.feature) }
        // Errors and warnings have a switch like the rest, so a server whose errors are switched off says so.
        return Entry(name, phase, message, has.filter { it !in switchedOff }.map { it.words }, switchedOff.map { it.words })
    }

    /** What a server is doing, in a few words. */
    fun status(entry: Entry): String = when (entry.phase) {
        LspScheduler.Phase.RUNNING -> "running"
        LspScheduler.Phase.STARTING -> "starting"
        LspScheduler.Phase.QUEUED -> "waiting for a free place"
        LspScheduler.Phase.STOPPED -> "stopped"
        LspScheduler.Phase.FAILED -> entry.message?.takeIf { it.isNotBlank() }?.let { "did not start: " + firstLine(it) } ?: "did not start"
    }

    /** The first line of [text], cut at [LIMIT] characters, because a failure can be a page of log. */
    private fun firstLine(text: String): String {
        val line = text.trim().lineSequence().first().trim()
        return if (line.length <= LIMIT) line else line.take(LIMIT - 1).trimEnd() + "\u2026"
    }

    private const val LIMIT = 120

    /**
     * The words of the card: a block for each server, the name and what it is doing, then what it can do, then what it
     * can do but is switched off for. A server that has not said what it can do says so only while it runs.
     */
    fun text(entries: List<Entry>): String {
        if (entries.isEmpty()) return "No language server serves this file."
        return entries.joinToString("\n\n") { e ->
            val lines = ArrayList<String>()
            lines.add(e.name + ": " + status(e))
            val can = e.can
            when {
                can == null -> if (e.phase == LspScheduler.Phase.RUNNING) lines.add("It has not said what it can do yet.")
                can.isEmpty() -> lines.add("Nothing is switched on for it.")
                else -> lines.add("Can: " + can.joinToString(", "))
            }
            if (e.off.isNotEmpty()) lines.add("Switched off on its page: " + e.off.joinToString(", "))
            lines.joinToString("\n")
        }
    }
}
