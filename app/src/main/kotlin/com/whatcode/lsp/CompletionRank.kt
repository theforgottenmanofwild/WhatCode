package com.whatcode.lsp

/**
 * Which suggestions of a language server fit the letters typed so far, and in what order they are listed. No Android
 * here (unit tested).
 */
object CompletionRank {

    /**
     * How well [text] fits the [typed] letters: 0 begins with them just as typed, 1 begins with them in other capitals,
     * 2 holds them as one run, 3 holds them in order with other letters between (`gtc` for `getTextCursor`), and -1
     * does not fit. Only the first two count unless [fuzzy].
     */
    fun rank(text: String, typed: String, fuzzy: Boolean): Int {
        if (typed.isEmpty()) return 0
        if (text.startsWith(typed)) return 0
        if (text.startsWith(typed, ignoreCase = true)) return 1
        if (!fuzzy) return -1
        if (text.contains(typed, ignoreCase = true)) return 2
        var found = 0
        for (c in text) {
            if (found < typed.length && c.equals(typed[found], ignoreCase = true)) found++
        }
        return if (found == typed.length) 3 else -1
    }

    /**
     * The entries that fit [typed], the best fit first. Within one fit the order the server gave is kept, unless the
     * server put a sort key on its entries, which then decides. An entry that would put in what is already typed is
     * left out.
     */
    fun order(entries: List<CompletionEntry>, typed: String, fuzzy: Boolean): List<CompletionEntry> {
        val keyed = entries.any { it.sortText != null }
        val fit = ArrayList<Pair<Int, CompletionEntry>>()
        for (e in entries) {
            if (e.insert == typed) continue
            val r = rank(e.filterText ?: e.label, typed, fuzzy)
            if (r >= 0) fit.add(r to e)
        }
        val sorted = if (keyed) {
            fit.sortedWith(compareBy({ it.first }, { it.second.sortText ?: it.second.label }))
        } else {
            fit.sortedBy { it.first }
        }
        return sorted.map { it.second }
    }
}
