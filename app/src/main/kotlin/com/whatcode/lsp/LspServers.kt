package com.whatcode.lsp

/**
 * What the app knows about one language server it can start itself: which languages it serves and which files in a
 * project say the server is wanted there (go.mod, package.json, tailwind.config.* and so on). No Android here (unit tested).
 */
class ServerSpec(
    val id: String,
    val name: String,
    /** The editor's language names this server is used for. */
    val languages: Set<String>,
    /** A server with markers looks for a project that has one of them; with none it starts in the open folder. */
    val rootMarkers: List<String> = emptyList(),
    /** Lower comes first when several servers answer the same question. */
    val priority: Int = 0,
    /** The server is of use for a file in no project too, and then starts in the open folder or the file's own. */
    val looseFiles: Boolean = false,
)

/**
 * Finds the project root of a file for a server: the nearest folder above the file that holds one of the server's
 * markers. [listDir] gives the names in a folder, or null when it cannot be read.
 */
class LspRoots(private val listDir: (String) -> Set<String>?, private val openFolder: () -> String?) {

    constructor(listDir: (String) -> Set<String>?, workspace: String?) : this(listDir, { workspace })

    /** The root for the file at [path], or null when the server has markers and none is found. */
    fun rootFor(path: String, markers: List<String>): String? {
        val workspace = openFolder()?.trimEnd('/')?.ifEmpty { null }
        // The open folder is the project of a file inside it; a file from elsewhere has its own folder.
        if (markers.isEmpty()) return workspace?.takeIf { path.startsWith("$it/") } ?: parent(path)
        var dir = parent(path)
        var guard = 0
        while (guard++ < MAX_DEPTH) {
            val names = listDir(dir)
            if (names != null && markers.any { m -> names.any { matches(m, it) } }) return dir
            if (dir == workspace || dir.isEmpty() || dir == "/") return null
            val up = parent(dir)
            if (up == dir) return null
            dir = up
        }
        return null
    }

    companion object {
        private const val MAX_DEPTH = 64

        fun parent(path: String): String {
            val t = path.trimEnd('/')
            val i = t.lastIndexOf('/')
            return when {
                i < 0 -> ""
                i == 0 -> "/"
                else -> t.substring(0, i)
            }
        }

        /** A name against a marker: the marker may hold one `*` that stands for any text. */
        fun matches(marker: String, name: String): Boolean {
            val star = marker.indexOf('*')
            if (star < 0) return marker == name
            val head = marker.substring(0, star)
            val tail = marker.substring(star + 1)
            return name.length >= head.length + tail.length && name.startsWith(head) && name.endsWith(tail)
        }
    }
}

/** How answers of several servers for one file are put together. */
object LspMerge {

    /** The first non-empty answer, in the order of the servers (hover, signature help, formatting). */
    fun <T> firstNonEmpty(answers: List<T?>): T? = answers.firstOrNull { it != null && !(it is Collection<*> && it.isEmpty()) }

    /** Every answer, once: the lists are joined in the order of the servers, and an item already seen (by [key]) is left out. */
    fun <T, K> union(lists: List<List<T>>, key: (T) -> K): List<T> {
        val seen = HashSet<K>()
        val out = ArrayList<T>()
        for (list in lists) for (item in list) if (seen.add(key(item))) out.add(item)
        return out
    }
}
