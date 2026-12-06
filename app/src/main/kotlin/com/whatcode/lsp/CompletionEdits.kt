package com.whatcode.lsp

/**
 * What choosing a suggestion changes in the text: the letters typed so far are replaced by what the suggestion puts in,
 * and the suggestion may ask for changes elsewhere (the line of an import). No Android here (unit tested).
 */
object CompletionEdits {

    /** [spans] are the stretches to replace, in the text as it is now and in text order, none touching another; [cursor] is where the cursor goes. */
    class Plan(val spans: List<Triple<Int, Int, String>>, val cursor: Int)

    /**
     * The changes for putting [insert] in place of [from] until [cursor] of [text], together with [extras] (given as a
     * server gives them, by line and character in the text as it is now). An extra that touches the typed letters is
     * left out, because it would undo the choice. The cursor goes [inner] characters into [insert], or to its end.
     */
    fun plan(text: String, from: Int, cursor: Int, insert: String, extras: List<RangeEdit>, inner: Int? = null): Plan {
        val main = Triple(from, cursor, insert)
        val others = Lsp.resolve(text, extras).filter { (a, b, _) -> a > cursor || b < from }
        val spans = (others + main).sortedWith(compareBy({ it.first }, { it.second }))
        var at = from + (inner?.coerceIn(0, insert.length) ?: insert.length)
        for ((a, b, with) in others) if (b <= from) at += with.length - (b - a)
        return Plan(spans, at)
    }

    /**
     * Where the stretch a suggestion replaces begins: where the server says ([line] and [character]) when that is on
     * the cursor's line and not after the cursor, otherwise [word], the start of the typed word (-1 when there is none).
     */
    fun start(text: CharSequence, cursor: Int, word: Int, line: Int, character: Int): Int {
        if (line < 0 || character < 0 || cursor < 0 || cursor > text.length) return word
        var lineStart = cursor
        while (lineStart > 0 && text[lineStart - 1] != '\n') lineStart--
        var number = 0
        for (i in 0 until lineStart) if (text[i] == '\n') number++
        val at = lineStart + character
        return if (number == line && at <= cursor) at else word
    }

    /**
     * The changes [extras] ask for, for a text in which [from] until [cursor] has already been replaced by [insert]
     * ([extras] still speak of the text as it was before): their places are moved along with the replacement. One that
     * touches the replaced stretch is left out.
     */
    fun afterwards(before: String, from: Int, cursor: Int, insert: String, extras: List<RangeEdit>): List<Triple<Int, Int, String>> {
        val delta = insert.length - (cursor - from)
        val out = ArrayList<Triple<Int, Int, String>>()
        for ((a, b, with) in Lsp.resolve(before, extras)) {
            when {
                b <= from -> out.add(Triple(a, b, with))
                a >= cursor -> out.add(Triple(a + delta, b + delta, with))
            }
        }
        return out
    }
}
