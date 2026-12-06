package com.whatcode.lsp

/**
 * One problem as a stretch of the editor's text: from [start] to [end] (never empty), how bad it is, and what to say
 * about it. [diagnostic] is what the server sent, kept to be handed back when it is asked for a fix.
 */
class ProblemMark(
    val start: Int,
    val end: Int,
    val severity: Int,
    val message: String,
    val source: String?,
    val code: String? = null,
    val diagnostic: Diagnostic? = null,
) {
    /** The words that tell what kind it is and what it says, such as `Error: missing semicolon (kotlin)`. */
    val title: String get() = Problems.name(severity) + ": " + message.trim() + (source?.let { " ($it)" } ?: "")

    /** Who says it, with the server's own name for it: `ts(2322)`, `eslint`, or nothing. */
    val origin: String get() = Problems.origin(source, code)

    /** The same stretch somewhere else, after the text changed. */
    fun moved(by: Int): ProblemMark = ProblemMark(start + by, end + by, severity, message, source, code, diagnostic)

    /** The server says the name is deprecated (tag 2). */
    val deprecated: Boolean get() = diagnostic?.tags?.contains(2) == true

    /** The server says the code is not used (tag 1). */
    val unnecessary: Boolean get() = diagnostic?.tags?.contains(1) == true
}

/** How many problems of each kind there are. */
class Tally(val errors: Int, val warnings: Int, val infos: Int, val hints: Int) {
    val all: Int get() = errors + warnings + infos + hints
}

/**
 * What the editor does with the problems a server reports: they are turned into stretches of the text, moved along as
 * the text is typed in, and looked up by place. No Android here (unit tested).
 */
object Problems {

    /** The most that are kept; when a server sends more, the worst are. */
    const val MAX = 1000

    /** Who says a problem, with the server's own name for it: `ts(2322)`, `eslint`, or nothing. */
    fun origin(source: String?, code: String?): String = when {
        source != null && code != null -> "$source($code)"
        source != null -> source
        code != null -> code
        else -> ""
    }

    /** One problem of a file as the list of problems shows it; [line] and [character] count from 0. */
    class Listed(val uri: String, val line: Int, val character: Int, val severity: Int, val message: String, val origin: String)

    /**
     * The problems of every file in [byFile] except [skip] (the one on screen, whose marks are more exact as they move
     * with the typing), as a list: by file, then the worst first, then by place. Only those of [worst] or worse.
     */
    fun otherFiles(byFile: Map<String, List<Diagnostic>>, skip: String?, worst: Int): List<Listed> {
        val out = ArrayList<Listed>()
        for ((uri, list) in byFile) {
            if (uri == skip) continue
            for (d in list) {
                if (d.severity <= worst) out.add(Listed(uri, d.startLine, d.startChar, d.severity, d.message, origin(d.source, d.code)))
            }
        }
        out.sortWith(compareBy<Listed>({ it.uri }, { it.severity }, { it.line }, { it.character }))
        return out
    }

    /** The words of the menu entry for the list of problems: `Problems (2 errors, 1 warning)`, and the files when there are several. */
    fun summary(errors: Int, warnings: Int, files: Int): String {
        val e = if (errors == 1) "1 error" else "$errors errors"
        val w = if (warnings == 1) "1 warning" else "$warnings warnings"
        return "Problems ($e, $w" + (if (files > 1) ", $files files" else "") + ")"
    }

    fun name(severity: Int): String = when (severity) {
        Diagnostic.ERROR -> "Error"
        Diagnostic.WARNING -> "Warning"
        Diagnostic.INFO -> "Info"
        else -> "Hint"
    }

    /** One character that stands for a severity in a list or a status bar. */
    fun glyph(severity: Int): String = when (severity) {
        Diagnostic.ERROR -> "\u2716"
        Diagnostic.WARNING -> "\u26A0"
        Diagnostic.INFO -> "\u2139"
        else -> "\u00B7"
    }

    private fun isWordChar(c: Char) = c == '_' || c.isLetterOrDigit()

    /** The colour (ARGB) that a problem of [severity] is drawn in, in the text and in the popup. */
    fun color(severity: Int): Int = when (severity) {
        Diagnostic.ERROR -> 0xFFE5534B.toInt()
        Diagnostic.WARNING -> 0xFFD9A441.toInt()
        Diagnostic.INFO -> 0xFF4C9BE8.toInt()
        else -> 0xFF8A8F98.toInt()
    }

    /**
     * The problems of [list] as stretches of [text], in the order they come in the text. A problem that names no
     * stretch is put on the word at its place, or on the one character there when it is not on a word. A stretch that
     * runs past the end of the text is cut there. Only those of [worst] or worse are kept (4 keeps all, 1 only errors).
     */
    fun marks(text: CharSequence, list: List<Diagnostic>, worst: Int = Diagnostic.HINT): List<ProblemMark> {
        if (list.isEmpty() || text.isEmpty()) return emptyList()
        val wanted = list.filter { it.severity <= worst }
        if (wanted.isEmpty()) return emptyList()
        val use = if (wanted.size > MAX) wanted.sortedBy { it.severity }.take(MAX) else wanted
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
            out.add(ProblemMark(a, b, d.severity, d.message, d.source, d.code, d))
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
                m.start >= cutEnd -> out.add(if (delta == 0) m else m.moved(delta))
            }
        }
        return out
    }

    /** The problems that [offset] is in or right at the end of, the worst first. */
    fun at(marks: List<ProblemMark>, offset: Int): List<ProblemMark> =
        marks.filter { offset >= it.start && offset <= it.end }.sortedBy { it.severity }

    /** The problems that cover [offset] itself (a tap on the wavy line), the worst first; unlike [at] the end does not count. */
    fun under(marks: List<ProblemMark>, offset: Int): List<ProblemMark> =
        marks.filter { offset >= it.start && offset < it.end }.sortedBy { it.severity }

    /**
     * Like [under], for a finger: when nothing covers [offset], a stretch within [slack] characters of it counts, so a
     * tap just beside a one-letter problem still finds it. The closest comes first; ties go to the worse problem.
     */
    fun near(marks: List<ProblemMark>, offset: Int, slack: Int = 1): List<ProblemMark> {
        val exact = under(marks, offset)
        if (exact.isNotEmpty() || slack <= 0) return exact
        return marks.filter { offset >= it.start - slack && offset <= it.end - 1 + slack }
            .sortedWith(compareBy({ distance(it, offset) }, { it.severity }))
    }

    private fun distance(m: ProblemMark, offset: Int): Int = when {
        offset < m.start -> m.start - offset
        offset >= m.end -> offset - (m.end - 1)
        else -> 0
    }

    /** How many errors and how many warnings there are. */
    fun counts(marks: List<ProblemMark>): Pair<Int, Int> =
        marks.count { it.severity == Diagnostic.ERROR } to marks.count { it.severity == Diagnostic.WARNING }

    /** How many problems of each kind there are. */
    fun tally(marks: List<ProblemMark>): Tally = Tally(
        marks.count { it.severity == Diagnostic.ERROR }, marks.count { it.severity == Diagnostic.WARNING },
        marks.count { it.severity == Diagnostic.INFO }, marks.count { it.severity == Diagnostic.HINT },
    )

    /**
     * Where to go for the next problem after [offset] (or the one before it when [backwards]), going round from the
     * last to the first. Only problems of [worst] or worse count. Null when there are none.
     */
    fun neighbour(marks: List<ProblemMark>, offset: Int, backwards: Boolean, worst: Int = Diagnostic.WARNING): ProblemMark? {
        val fit = marks.filter { it.severity <= worst }
        if (fit.isEmpty()) return null
        return if (backwards) fit.lastOrNull { it.start < offset } ?: fit.last() else fit.firstOrNull { it.start > offset } ?: fit.first()
    }

    /** The line and the character (both from 0) where each of [marks] starts, found in one pass over the text. */
    fun positions(text: CharSequence, marks: List<ProblemMark>): List<Pair<Int, Int>> {
        val starts = Lsp.lineStarts(text)
        return marks.map { m ->
            val line = Lsp.lineOf(starts, m.start)
            line to (m.start - starts[line])
        }
    }

    /** The first line of [message] with its white space made single, cut to [max] characters with `…`; for a place with little room. */
    fun oneLine(message: String, max: Int): String {
        val line = message.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }?.replace(Regex("\\s+"), " ") ?: return ""
        return if (line.length <= max) line else line.take(max - 1).trimEnd() + "\u2026"
    }
}
