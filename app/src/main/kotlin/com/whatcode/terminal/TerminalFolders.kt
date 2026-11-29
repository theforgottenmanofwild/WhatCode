package com.whatcode.terminal

import com.whatcode.settings.TerminalSettings

/** Which folder a new tab starts in. No Android here. */
object TerminalFolders {
    /** "" means home: the server starts there when it is given no folder, or one it cannot open. */
    fun pick(choice: TerminalSettings.NewTab, current: String?, project: String?): String = when (choice) {
        TerminalSettings.NewTab.CURRENT -> current.orEmpty()
        TerminalSettings.NewTab.PROJECT -> project ?: current.orEmpty()
        TerminalSettings.NewTab.HOME -> ""
    }

    /** The path behind a document id of the phone's own storage ("primary:a/b" or "1A2B-3C4D:a"), or null. */
    fun fromDocumentId(id: String): String? {
        val colon = id.indexOf(':')
        if (colon <= 0) return null
        val volume = id.substring(0, colon)
        val rest = id.substring(colon + 1)
        val root = when {
            volume == "primary" -> "/storage/emulated/0"
            volume.matches(Regex("[0-9A-F]{4}-[0-9A-F]{4}")) -> "/storage/$volume"
            else -> return null
        }
        return if (rest.isEmpty()) root else "$root/$rest"
    }
}
