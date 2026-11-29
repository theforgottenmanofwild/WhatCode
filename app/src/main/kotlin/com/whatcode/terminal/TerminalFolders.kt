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

    /**
     * The path behind a folder's or file's document id, or null when the id does not name one. Understood: the phone's
     * own storage ("primary:a/b", "1A2B-3C4D:a", "home:a" for the Documents folder), the Downloads list ("raw:/path"),
     * and providers whose ids are the path itself, such as Termux ("/data/data/com.termux/files/home/a").
     */
    fun fromDocumentId(id: String): String? {
        if (id.startsWith("/")) return clean(id)
        val colon = id.indexOf(':')
        if (colon <= 0) return null
        val volume = id.substring(0, colon)
        val rest = id.substring(colon + 1).trim('/')
        val root = when {
            volume == "primary" -> "/storage/emulated/0"
            volume == "home" -> "/storage/emulated/0/Documents"
            volume == "raw" -> return if (rest.isEmpty()) null else clean("/$rest")
            volume.matches(VOLUME) -> "/storage/${volume.uppercase()}"
            else -> return null
        }
        return if (rest.isEmpty()) root else "$root/$rest"
    }

    private val VOLUME = Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}")

    /** [path] without a trailing slash (except for `/` itself) and without `.` or `..` steps, which an id never needs. */
    private fun clean(path: String): String? {
        val parts = path.split('/').filter { it.isNotEmpty() }
        if (parts.any { it == "." || it == ".." }) return null
        return "/" + parts.joinToString("/")
    }
}
