package com.whatcode.palette

import com.whatcode.adaptive.HardwareShortcuts

/**
 * One thing the person can do, as the command palette lists it. [id] stays the same from run to run: it is what the
 * list of recent commands remembers. [needsEditor] says that it acts on the editor, whose screen is shown first.
 */
class Command(
    val id: String,
    val title: String,
    val shortcut: String? = null,
    val needsEditor: Boolean = false,
    /** A short word for the area it belongs to, shown beside it in the palette. */
    val category: String? = null,
    val run: () -> Unit,
) {
    /** The same command with the keys [labelOf] gives for its id written beside it, unless it already shows some. */
    fun labelled(labelOf: (String) -> String?): Command {
        if (shortcut != null) return this
        val label = labelOf(id) ?: return this
        return Command(id, title, label, needsEditor, category, run)
    }
}

/**
 * Where each area of the app puts its actions. A source is asked each time the palette opens, so it lists only what
 * applies just then. Registering again under the same name replaces the earlier source. The keys of a hardware
 * keyboard ([HardwareShortcuts]) are written beside the commands that have them. No Android here (unit tested).
 */
class CommandRegistry {

    private val sources = LinkedHashMap<String, () -> List<Command>>()

    /**
     * Stands between a command and what it does, for the plugins that step into commands: it is given the command and
     * the way to run it as it is. Null runs every command at once. The commands that lead to the settings never go
     * through it, so that a plugin cannot keep the person away from switching it off.
     */
    var before: ((Command, () -> Unit) -> Unit)? = null

    /** [command] with [before] in front of it. */
    fun guarded(command: Command): Command {
        if (command.id == "menu.settings" || command.id.startsWith("settings.")) return command
        return Command(command.id, command.title, command.shortcut, command.needsEditor, command.category) {
            before?.invoke(command, command.run) ?: command.run()
        }
    }

    fun register(owner: String, source: () -> List<Command>) {
        sources[owner] = source
    }

    /** Takes away every source whose name starts with [prefix], for an area whose parts come and go. */
    fun unregister(prefix: String) {
        sources.keys.removeAll { it.startsWith(prefix) }
    }

    /** Every command there is now. A source that fails is left out and told to [onError]; the first of an id wins. */
    fun commands(onError: (String, Exception) -> Unit = { _, _ -> }): List<Command> = sources.flatMap { (owner, source) ->
        try {
            source()
        } catch (e: Exception) {
            onError(owner, e)
            emptyList()
        }
    }.distinctBy { it.id }.map { guarded(it.labelled(HardwareShortcuts::labelFor)) }
}
