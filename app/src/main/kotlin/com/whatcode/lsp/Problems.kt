package com.whatcode.lsp

/** One problem as a stretch of the editor's text: from [start] to [end] (never empty), how bad it is, and what to say about it. */
class ProblemMark(val start: Int, val end: Int, val severity: Int, val message: String, val source: String?) {
    /** The words that tell what kind it is and what it says, such as `Error: missing semicolon (kotlin)`. */
    val title: String get() = Problems.name(severity) + ": " + message.trim() + (source?.let { " ($it)" } ?: "")
}

/**
 * What the editor does with the problems a server reports: they are turned into stretches of the text, moved along as
 * the text is typed in, and looked up by place. No Android here (unit tested).
 */
object Problems {

    /** The most that are kept; when a server sends more, the worst are. */
    const val MAX = 1000

    fun name(severity: Int): String = when (severity) {
        Diagnostic.ERROR -> "Error"
        Diagnostic.WARNING -> "Warning"
        Diagnostic.INFO -> "Info"
        else -> "Hint"
    }

    private fun isWordChar(c: Char) = c == '_' || c.isLetterOrDigit()

    /**
     * The problems of [list] as stretches of [text], in the order they come in the text. A problem that names no
     * stretch is put on the word at its place, or on the one character there when it is not on a word. A stretch that
     * runs past the end of the text is cut there.
     */
    fun marks(text: CharSequence, list: List<Diagnostic>): List<ProblemMark> {
        if (list.isEmpty() || text.isEmpty()) return emptyList()
        val use = if (list.size > MAX) list.sortedBy { it.severity }.take(MAX) else list
        val starts = Lsp.lineStarts(text)
        val out = ArrayList<ProblemMark>(use.size)
        for (d in use) {
            var a = Lsp.offsetIn(text, starts, d.startLine, d.startChar)
            var b = Lsp.offsetIn(text, starts, d.endLine, d.endChar)
            if (b < a) b = a
            if (b == a) {
                if (a < text.length && isWordChar(text[a])) {
                    while (a > 0 && isWordChar(text[a - 1])) a--
                    b = a
                    while (b < text.length && isWordChar(text[b])) b++
                } else if (a < text.length && text[a] != '\n' && text[a] != '\r') {
                    b = a + 1
                } else if (a > 0) {
                    a -= 1
                } else {
                    continue
                }
            }
            out.add(ProblemMark(a, b, d.severity, d.message, d.source))
        }
        out.sortWith(compareBy({ it.start }, { it.severity }))
        return out
    }

    /**
     * [marks] after the text changed: [removed] characters at [at] were replaced by [added]. A stretch after the change
     * moves with the text; one before it stays; one that the change touches goes, because the server will say again
     * what is wrong with it.
     */
    fun shift(marks: List<ProblemMark>, at: Int, removed: Int, added: Int): List<ProblemMark> {
        if (marks.isEmpty()) return marks
        val cutEnd = at + removed
        val delta = added - removed
        val out = ArrayList<ProblemMark>(marks.size)
        for (m in marks) {
            when {
                m.end <= at -> out.add(m)
                m.start >= cutEnd -> out.add(if (delta == 0) m else ProblemMark(m.start + delta, m.end + delta, m.severity, m.message, m.source))
            }
        }
        return out
    }

    /** The problems that [offset] is in or right at the end of, the worst first. */
    fun at(marks: List<ProblemMark>, offset: Int): List<ProblemMark> =
        marks.filter { offset >= it.start && offset <= it.end }.sortedBy { it.severity }

    /** How many errors and how many warnings there are. */
    fun counts(marks: List<ProblemMark>): Pair<Int, Int> =
        marks.count { it.severity == Diagnostic.ERROR } to marks.count { it.severity == Diagnostic.WARNING }

    /** The line and the character (both from 0) where each of [marks] starts, found in one pass over the text. */
    fun positions(text: CharSequence, marks: List<ProblemMark>): List<Pair<Int, Int>> {
        val starts = Lsp.lineStarts(text)
        return marks.map { m ->
            val line = Lsp.lineOf(starts, m.start)
            line to (m.start - starts[line])
        }
    }
}
