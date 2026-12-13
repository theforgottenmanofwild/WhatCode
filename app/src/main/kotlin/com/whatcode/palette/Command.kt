package com.whatcode.palette

/**
 * One thing the person can do, as the command palette lists it. [id] stays the same from run to run: it is what the
 * list of recent commands remembers. [needsEditor] says that it acts on the editor, whose screen is shown first.
 */
class Command(
    val id: String,
    val title: String,
    val shortcut: String? = null,
    val needsEditor: Boolean = false,
    val run: () -> Unit,
)

/**
 * Where each area of the app puts its actions. A source is asked each time the palette opens, so it lists only what
 * applies just then. Registering again under the same name replaces the earlier source. No Android here (unit tested).
 */
class CommandRegistry {

    private val sources = LinkedHashMap<String, () -> List<Command>>()

    fun register(owner: String, source: () -> List<Command>) {
        sources[owner] = source
    }

    /** Every command there is now. A source that fails is left out and told to [onError]; the first of an id wins. */
    fun commands(onError: (String, Exception) -> Unit = { _, _ -> }): List<Command> = sources.flatMap { (owner, source) ->
        try {
            source()
        } catch (e: Exception) {
            onError(owner, e)
            emptyList()
        }
    }.distinctBy { it.id }
}
