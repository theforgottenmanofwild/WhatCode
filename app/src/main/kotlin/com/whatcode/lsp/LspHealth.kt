package com.whatcode.lsp

/**
 * Why a file has, or has not, a language server working for it, in a few words for the status bar ([label]) and a
 * sentence or two for the card that opens when the bar is tapped ([detail]). Before this, a file whose server was not
 * installed, was switched off or found no project showed nothing at all, so there was nothing to tell that the feature
 * existed. No Android here (unit tested).
 */
class LspHealth(
    val kind: Kind,
    val label: String,
    val detail: String,
    /** The server the person should look at (to install or switch on), or null. */
    val serverId: String? = null,
) {
    enum class Kind {
        /** The language has no server to offer: nothing is said. */
        NONE,

        /** Servers exist for the language but none is installed. */
        SETUP,

        /** Installed, but switched off. */
        OFF,

        /** The terminal that runs servers is off. */
        TERMINAL,

        /** A server is wanted, but the file has no project it starts in. */
        NO_PROJECT,

        STARTING,
        READY,
        FAILED,
    }

    /** How far the servers that serve the file have come, as [LspManager] and [ManagedServers] report it. */
    enum class Stage { IDLE, STARTING, READY, FAILED }

    /** A server of the catalog that serves the language. */
    class Server(
        val id: String,
        val name: String,
        val installed: Boolean,
        val enabled: Boolean,
        val markers: List<String> = emptyList(),
        val defaultEnabled: Boolean = true,
    )

    class Input(
        val language: String,
        /** The `host:port` of a remote server switched on for the language, or null. */
        val remote: String? = null,
        val terminalOn: Boolean = true,
        val servers: List<Server> = emptyList(),
        val stage: Stage = Stage.IDLE,
        val message: String? = null,
        val errors: Int = 0,
        val warnings: Int = 0,
        /** What the server is busy with, such as `Indexing 40%`. */
        val busy: String? = null,
        /** What the server calls itself, for the card. */
        val serverNames: String? = null,
        /** False for a file a server on this phone cannot be given, as it has no path. */
        val hasPath: Boolean = true,
    )

    companion object {
        val NOTHING = LspHealth(Kind.NONE, "", "")

        /** The problem counts as the status bar writes them, such as `✖2 ⚠1`; empty for none. */
        fun counts(errors: Int, warnings: Int): String = listOfNotNull(
            errors.takeIf { it > 0 }?.let { "${Problems.glyph(Diagnostic.ERROR)}$it" },
            warnings.takeIf { it > 0 }?.let { "${Problems.glyph(Diagnostic.WARNING)}$it" },
        ).joinToString(" ")

        fun diagnose(i: Input): LspHealth {
            if (i.remote != null) return running(i, "the server at ${i.remote}")
            if (i.servers.isEmpty()) return NOTHING
            if (!i.hasPath) {
                return LspHealth(
                    Kind.NO_PROJECT, "LSP: no path",
                    "Language servers need a file with a path on this phone. Open it from the app's file explorer, or open its folder.",
                )
            }
            val usable = i.servers.filter { it.installed && it.enabled }
            if (usable.isEmpty()) return notRunnable(i)
            if (!i.terminalOn) {
                return LspHealth(
                    Kind.TERMINAL, "LSP: terminal off",
                    "${usable.first().name} runs in the terminal, which is switched off. Switch the terminal on in Settings, then reopen the file.",
                )
            }
            return when (i.stage) {
                Stage.IDLE -> {
                    val wants = usable.flatMap { it.markers }.distinct()
                    val files = if (wants.isEmpty()) "a folder" else wants.take(3).joinToString(", ")
                    LspHealth(
                        Kind.NO_PROJECT, "LSP: no project",
                        "${usable.first().name} starts inside a project. Open the project's folder, or put $files next to the file. " +
                            "Settings > Tools > Language servers can also start servers for files outside a project.",
                        usable.first().id,
                    )
                }
                else -> running(i, i.serverNames ?: usable.first().name)
            }
        }

        private fun notRunnable(i: Input): LspHealth {
            val missing = i.servers.filter { !it.installed }
            // An installed server that was switched off is the nearer cure than installing another.
            val off = i.servers.firstOrNull { it.installed && it.defaultEnabled }
            if (off == null && missing.isNotEmpty()) {
                val pick = missing.firstOrNull { it.enabled && it.defaultEnabled } ?: missing.first()
                return LspHealth(
                    Kind.SETUP, "LSP: set up",
                    "No language server is installed for ${i.language}. Install ${pick.name} to get errors marked in the text, " +
                        "reasons when you tap them, suggestions, definitions and formatting.",
                    pick.id,
                )
            }
            val pick = off ?: i.servers.first { it.installed }
            return LspHealth(
                Kind.OFF, "LSP: off",
                "${pick.name} is installed but switched off, so ${i.language} files get no errors or suggestions. Switch it on in the language server settings.",
                pick.id,
            )
        }

        private fun running(i: Input, who: String): LspHealth = when (i.stage) {
            Stage.IDLE, Stage.STARTING -> LspHealth(Kind.STARTING, "LSP \u2026", "Starting $who" + (i.message?.let { ": $it" } ?: "."))
            Stage.FAILED -> LspHealth(Kind.FAILED, "LSP \u2716", "$who is not working: ${i.message ?: "it could not be started."}")
            Stage.READY -> {
                val counts = counts(i.errors, i.warnings)
                val parts = listOfNotNull(i.busy, counts.ifEmpty { null })
                val label = if (parts.isEmpty()) "LSP \u2713" else if (i.busy == null) counts else "LSP " + parts.joinToString("  ")
                val summary = if (counts.isEmpty()) "No errors or warnings." else "${i.errors} error${plural(i.errors)} and ${i.warnings} warning${plural(i.warnings)}."
                LspHealth(Kind.READY, label, "$who is working. $summary" + (i.busy?.let { " It is busy: $it." } ?: ""))
            }
        }

        private fun plural(n: Int) = if (n == 1) "" else "s"
    }
}
