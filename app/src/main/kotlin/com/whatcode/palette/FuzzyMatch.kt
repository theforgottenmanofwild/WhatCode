package com.whatcode.palette

/**
 * Fuzzy matching of a typed query against a title. Every word of the query has to be found, its letters in order but
 * not side by side ("gtl" finds "Go to line"); letters at the start of a word and letters side by side count for
 * more. No Android here (unit tested).
 */
object FuzzyMatch {

    private const val LETTER = 1
    private const val WORD_START = 8
    private const val NEXT_TO = 5
    private const val NONE = Int.MIN_VALUE / 2

    /** How well [query] fits [title] (more is better), or null when it does not fit at all. */
    fun score(query: String, title: String): Int? {
        val text = title.lowercase()
        var total = 0
        for (word in query.lowercase().split(' ')) {
            if (word.isEmpty()) continue
            total += word(word, text) ?: return null
        }
        return total
    }

    /** The best score of [word] in [text]: for each letter, the best way to have matched it at each place. */
    private fun word(word: String, text: String): Int? {
        var before = IntArray(text.length) { NONE }
        for (i in word.indices) {
            val now = IntArray(text.length) { NONE }
            var earlier = NONE // the best for the letters so far that ended at least one place before the last
            for (j in text.indices) {
                if (j >= 2) earlier = maxOf(earlier, before[j - 2])
                if (text[j] != word[i]) continue
                val gain = LETTER + if (j == 0 || !text[j - 1].isLetterOrDigit()) WORD_START else 0
                val from = when {
                    i == 0 -> 0
                    j == 0 -> NONE
                    else -> maxOf(earlier, if (before[j - 1] == NONE) NONE else before[j - 1] + NEXT_TO)
                }
                if (from != NONE) now[j] = from + gain
            }
            before = now
        }
        return before.maxOrNull()?.takeIf { it != NONE }
    }
}
