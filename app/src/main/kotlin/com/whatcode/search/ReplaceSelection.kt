package com.whatcode.search

/**
 * Which lines of which files of a replace preview are ticked. Every line starts ticked. No Android here (unit tested).
 */
class ReplaceSelection {

    /** The matches on each line of each file, and the lines of each that are ticked. */
    private val all = LinkedHashMap<String, Map<Int, Int>>()
    private val on = HashMap<String, HashSet<Int>>()

    /** Adds a file with the number of matches on each of its lines. */
    fun add(id: String, matchesByLine: Map<Int, Int>) {
        all[id] = matchesByLine
        on[id] = HashSet(matchesByLine.keys)
    }

    fun set(id: String, line: Int, ticked: Boolean) {
        if (all[id]?.containsKey(line) != true) return
        if (ticked) on[id]?.add(line) else on[id]?.remove(line)
    }

    fun setFile(id: String, ticked: Boolean) {
        val lines = all[id] ?: return
        if (ticked) on[id]?.addAll(lines.keys) else on[id]?.clear()
    }

    fun isOn(id: String, line: Int): Boolean = on[id]?.contains(line) == true

    /** True when at least one line of the file is ticked. */
    fun anyOn(id: String): Boolean = !on[id].isNullOrEmpty()

    /** The ticked lines of a file. */
    fun lines(id: String): Set<Int> = on[id]?.toSet() ?: emptySet()

    /** The files with a ticked line. */
    val files: Int get() = on.values.count { it.isNotEmpty() }

    /** The matches on the ticked lines. */
    val matches: Int get() = on.entries.sumOf { (id, lines) -> lines.sumOf { all[id]?.get(it) ?: 0 } }
}
