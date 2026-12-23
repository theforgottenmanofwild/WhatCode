package com.whatcode.explorer.logic

/** Why the explorer has nothing to list, and what its one button offers to do about it. */
enum class ExplorerEmpty(val title: String, val detail: String, val action: String?) {
    NEEDS_ACCESS("Some files can't be shown", "WhatCode needs access to all files to show this folder.", "Allow access"),
    UNREADABLE("This folder can't be read", "The phone does not let the app open it.", null),
    UNREADABLE_ARCHIVE("This archive can't be read", "It may be damaged, or of a kind that isn't supported.", null),
    EMPTY("This folder is empty", "Make a file to start.", "New file"),
    EMPTY_ARCHIVE("Nothing here", "This part of the archive is empty.", null),
    HIDDEN_ONLY("Only hidden files here", "Their names start with a dot.", "Show hidden files");

    companion object {
        /**
         * What to show for a folder of [total] entries, null when it could not be read, of which [shown] are listed.
         * [needsAccess] is true when the access to all files is off and this folder is one that needs it: Android may
         * then list such a folder as empty. Returns null when there is something to list.
         */
        fun of(total: Int?, shown: Int, inArchive: Boolean, needsAccess: Boolean): ExplorerEmpty? = when {
            shown > 0 -> null
            total != null && total > 0 -> HIDDEN_ONLY
            inArchive -> if (total == null) UNREADABLE_ARCHIVE else EMPTY_ARCHIVE
            needsAccess -> NEEDS_ACCESS
            total == null -> UNREADABLE
            else -> EMPTY
        }
    }
}
