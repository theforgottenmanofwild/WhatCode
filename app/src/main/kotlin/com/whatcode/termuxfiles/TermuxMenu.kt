package com.whatcode.termuxfiles

import com.whatcode.explorer.logic.RowMenu

/** The plain rules of the selection and the row menu in the Termux files screen. No Android here (unit tested). */
object TermuxMenu {

    /** The row-menu actions that mean something in Termux's files; the others (Share, Open with, APK ...) belong to the phone's own storage. */
    val SUPPORTED: Set<RowMenu.Action> = setOf(
        RowMenu.Action.RENAME,
        RowMenu.Action.COPY,
        RowMenu.Action.MOVE,
        RowMenu.Action.DELETE,
        RowMenu.Action.TRASH,
        RowMenu.Action.PROPERTIES,
        RowMenu.Action.COPY_PATH,
        RowMenu.Action.OPEN_IN_EDITOR,
    )

    /**
     * The actions to show for [count] things of which [folders] are folders, in the order and with the actions hidden
     * that [items] (Settings > Tools > File explorer > Row menu) says, so the menu matches the normal file explorer.
     */
    fun actionsFor(items: List<RowMenu.Item>, count: Int, folders: Int): List<RowMenu.Action> =
        RowMenu.actionsFor(items, count, folders).filter { it in SUPPORTED }

    /** [selected] with [path] picked, or dropped if it was picked already; the order of picking is kept. */
    fun toggled(selected: Set<String>, path: String): Set<String> =
        LinkedHashSet(selected).also { if (!it.remove(path)) it.add(path) }

    /** What is still picked after the folder was listed again: the same picks while it is the same folder, else none. */
    fun kept(selected: Set<String>, sameFolder: Boolean, listed: Set<String>): Set<String> =
        if (!sameFolder) emptySet() else selected.filterTo(LinkedHashSet()) { it in listed }

    /** The words for a number of things: its name for one, else a count. */
    fun things(paths: List<String>): String =
        if (paths.size == 1) paths[0].substringAfterLast('/') else "${paths.size} items"
}
