package com.whatcode.search

/** What a replace and its undo say to the person. No Android here (unit tested). */
object ReplaceMessages {

    /** At most this many files that were left alone are named; the rest are counted. */
    const val MAX_NAMED = 8

    fun count(n: Int, one: String, many: String): String = "$n ${if (n == 1) one else many}"

    fun matches(n: Int): String = count(n, "match", "matches")

    fun files(n: Int): String = count(n, "file", "files")

    fun replaced(result: ApplyResult): String {
        val head = if (result.matches == 0) "Nothing was replaced." else "Replaced ${matches(result.matches)} in ${files(result.files)}."
        val stopped = if (result.stopped) " It was stopped before the end." else ""
        return head + stopped + left(result.skipped)
    }

    fun undone(result: UndoResult): String {
        val head = if (result.restored == 0) "No file needed to be put back." else "Put back ${files(result.restored)}."
        return head + left(result.skipped)
    }

    private fun left(skipped: List<Skip>): String {
        if (skipped.isEmpty()) return ""
        val named = skipped.take(MAX_NAMED).joinToString("") { "\n${it.path}: ${it.reason}" }
        val more = skipped.size - MAX_NAMED
        return "\n\nLeft alone:$named" + if (more > 0) "\nand ${more} more." else ""
    }
}
