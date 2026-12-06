package com.whatcode.lsp

/**
 * Which lines of a list fit what was typed in its filter box, for the long lists a server gives (symbols, references,
 * problems). No Android here (unit tested).
 */
object ListFilter {

    /**
     * The places of [labels] that fit [query], the best fit first and, within one fit, in the order given. The query is
     * split into words and every word has to fit: at the start of the first line, anywhere in it, as letters in order
     * (`gtc` for `getTextCursor`), or anywhere in the other lines. A blank query keeps every line.
     */
    fun filter(labels: List<String>, query: String): List<Int> {
        val words = query.trim().split(WHITE).filter { it.isNotEmpty() }
        if (words.isEmpty()) return labels.indices.toList()
        val fit = ArrayList<Pair<Int, Int>>()
        for ((i, label) in labels.withIndex()) {
            val first = label.lineSequence().firstOrNull().orEmpty().trim()
            var total = 0
            var all = true
            for (w in words) {
                var r = CompletionRank.rank(first, w, fuzzy = true)
                if (r < 0 && label.contains(w, ignoreCase = true)) r = 2
                if (r < 0) {
                    all = false
                    break
                }
                total += r
            }
            if (all) fit.add(total to i)
        }
        return fit.sortedWith(compareBy({ it.first }, { it.second })).map { it.second }
    }

    private val WHITE = Regex("\\s+")
}
