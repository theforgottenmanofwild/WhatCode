package com.whatcode.termuxfiles

import com.whatcode.terminal.FsTrashItem

/** The plain words of the Trash list in the Termux files screen. No Android here (unit tested). */
object TermuxTrash {

    /** Where [item] was deleted from, as a line under its name; the folder it sat in, or nothing when that is not known. */
    fun from(item: FsTrashItem): String {
        val folder = TermuxPaths.parent(item.original) ?: return ""
        return if (item.original.isEmpty()) "" else "from $folder"
    }

    /** The question before [items] are removed for good, or before the whole Trash is emptied. */
    fun emptyQuestion(count: Int): String =
        if (count == 1) "Delete the 1 item in the Trash for good?" else "Delete the $count items in the Trash for good?"

    /** What a restore reports once [count] items are back. */
    fun restored(count: Int): String = if (count == 1) "Put 1 item back" else "Put $count items back"
}
