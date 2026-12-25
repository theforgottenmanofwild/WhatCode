package com.whatcode.files

/**
 * How the remembered tabs are brought back. Files that the phone can read at once are reopened first; files in
 * Termux or on a server are read afterwards, one at a time, as they may be slow or fail. No Android here (unit tested).
 */
object SessionPlan {

    /** The remembered entries split in two, each with the index of the one that was showing (-1 when it is in the other part). */
    class Split(
        val direct: List<SessionStore.Entry>,
        val directActive: Int,
        val later: List<SessionStore.Entry>,
        val laterActive: Int,
    )

    fun split(entries: List<SessionStore.Entry>, active: Int): Split {
        val direct = ArrayList<SessionStore.Entry>()
        val later = ArrayList<SessionStore.Entry>()
        var directActive = -1
        var laterActive = -1
        entries.forEachIndexed { i, e ->
            if (FolderAddress.parse(e.uri) != null) {
                if (i == active) laterActive = later.size
                later.add(e)
            } else {
                if (i == active) directActive = direct.size
                direct.add(e)
            }
        }
        return Split(direct, directActive, later, laterActive)
    }

    /** What to remember: the tabs showing now, then the ones still waiting to be read, so a quick exit does not forget them. */
    fun toSave(shown: List<SessionStore.Entry>, waiting: List<SessionStore.Entry>): List<SessionStore.Entry> {
        val seen = shown.mapTo(HashSet()) { it.uri }
        return shown + waiting.filter { it.uri !in seen }
    }

    /** True when every file that failed did so because the app may no longer open it: trying again cannot help. */
    fun accessLost(errors: List<Throwable>): Boolean = errors.isNotEmpty() && errors.all { it is SecurityException }

    /** The words for files that could not be reopened. */
    fun failureWords(failed: List<Pair<String, String>>): String =
        "Couldn't reopen: " + failed.joinToString(", ") { (name, why) -> "$name ($why)" }
}
