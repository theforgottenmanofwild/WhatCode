package com.whatcode.palette

/** Which part of the ⋮ menu a command belongs to, by its id; the menu draws a line between the parts. */
object MenuGroups {

    const val FILE = 0
    const val RUN = 1
    const val CODE = 2
    const val VIEW = 3

    private val file = setOf("new", "open", "recent", "folder", "files", "findfile", "save", "saveas", "close")
    private val run = setOf("run", "runchange", "preview", "diffsaved", "diffhead", "change")
    private val view = setOf("readonly", "split", "viewer", "keys", "settings")

    /** Anything not named above comes from the language server or the debugger, and is [CODE]. */
    fun of(id: String): Int = when (id.removePrefix("menu.")) {
        in file -> FILE
        in run -> RUN
        in view -> VIEW
        else -> CODE
    }
}
