package com.whatcode.git

import com.whatcode.editor.Highlighter
import com.whatcode.editor.Lang

/** A piece of one line of a diff that gets a syntax colour: [start] until [end], with the highlighter's [marker]. */
class ColorSpan(val start: Int, val end: Int, val marker: Int)

/**
 * The syntax colours of the lines of a hunk. The old lines and the new lines are each read as one text, so that a
 * comment or a string that goes over several lines keeps its colour. No Android here (unit tested).
 */
object DiffColors {
    /** A hunk with more text than this is shown without colours. */
    const val MAX_CHARS = 200_000

    /** The spans of each line, by its index in the hunk. Lines that stayed the same are read as the new text. */
    fun of(hunk: DiffHunk, lang: Lang): Map<Int, List<ColorSpan>> {
        if (hunk.lines.sumOf { it.text.length + 1 } > MAX_CHARS) return emptyMap()
        val out = HashMap<Int, ArrayList<ColorSpan>>()
        side(hunk, lang, out, { !it.added && !it.note }, { it.removed })
        side(hunk, lang, out, { !it.removed && !it.note }, { !it.removed })
        return out
    }

    private fun side(
        hunk: DiffHunk,
        lang: Lang,
        out: HashMap<Int, ArrayList<ColorSpan>>,
        reads: (DiffLine) -> Boolean,
        keeps: (DiffLine) -> Boolean,
    ) {
        val indices = hunk.lines.indices.filter { reads(hunk.lines[it]) }
        if (indices.isEmpty()) return
        val text = StringBuilder()
        val starts = IntArray(indices.size)
        for ((n, i) in indices.withIndex()) {
            starts[n] = text.length
            text.append(hunk.lines[i].text).append('\n')
        }
        val tokens = Highlighter.tokenize(text.toString(), lang)
        for (t in 0 until tokens.size) {
            val from = tokens.data[t * 3]
            val to = tokens.data[t * 3 + 1]
            val marker = tokens.data[t * 3 + 2]
            var n = starts.binarySearch(from)
            if (n < 0) n = -n - 2
            while (n >= 0 && n < indices.size && starts[n] < to) {
                val i = indices[n]
                val line = hunk.lines[i]
                if (keeps(line)) {
                    val s = (from - starts[n]).coerceAtLeast(0)
                    val e = (to - starts[n]).coerceAtMost(line.text.length)
                    if (e > s) out.getOrPut(i) { ArrayList() }.add(ColorSpan(s, e, marker))
                }
                n++
            }
        }
    }
}
