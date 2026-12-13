package com.whatcode.search

import java.util.regex.Matcher
import java.util.regex.Pattern

/** The replacement text cannot be used (for example `$3` when the pattern has two groups). The message can be shown as it is. */
class ReplacementException(message: String) : IllegalArgumentException(message)

/**
 * What one line looks like before and after a replace, for the preview. [before] and [after] are short pieces of the
 * line around the first match, with the match (and what replaces it) marked; [count] is how many matches the line has.
 */
class LineChange(val line: Int, val before: SearchMatch, val after: SearchMatch, val count: Int)

/** A text with its matches replaced: [lines] lines changed, [matches] matches replaced. */
class Replaced(val text: String, val lines: Int, val matches: Int)

/**
 * Replacing the matches of Search in files. It works line by line in exactly the way [SearchLogic.findLines] finds
 * them (lines are cut at \n, a \r before it is not part of the line, empty matches do not count), so the lines that were
 * listed are the lines that change, and everything outside the matches, line endings included, is left untouched.
 * No Android here (unit tested).
 */
object ReplaceLogic {

    /**
     * What to give [Matcher.appendReplacement]. A search for plain text replaces with the text as it is; with a regular
     * expression `$1` (or `${name}`) is a group and `\` makes the next character plain.
     */
    fun template(replacement: String, regex: Boolean): String = if (regex) replacement else Matcher.quoteReplacement(replacement)

    private class OneLine(val text: String, val matches: Int, val firstCol: Int, val firstLen: Int, val firstNewLen: Int)

    /** [line] with every non-empty match replaced, or null when there is none. Throws [ReplacementException]. */
    private fun replaceLine(line: String, pattern: Pattern, template: String, stop: () -> Boolean): OneLine? {
        val m = pattern.matcher(StoppableText(line, stop))
        var out: StringBuffer? = null
        var count = 0
        var firstCol = 0
        var firstLen = 0
        var firstNewLen = 0
        while (m.find()) {
            if (m.end() == m.start()) continue
            if (out == null) out = StringBuffer(line.length + 16)
            val before = out.length
            try {
                m.appendReplacement(out, template)
            } catch (e: IllegalArgumentException) {
                throw ReplacementException("The replacement is not valid: ${e.message ?: "a bad \$ or \\"}")
            } catch (e: IndexOutOfBoundsException) {
                throw ReplacementException("The replacement is not valid: ${e.message ?: "a group that does not exist"}")
            }
            if (count == 0) {
                firstCol = m.start()
                firstLen = m.end() - m.start()
                firstNewLen = out.length - before - m.start() // the text before the match was copied first
            }
            count++
        }
        if (out == null) return null
        m.appendTail(out)
        return OneLine(out.toString(), count, firstCol, firstLen, firstNewLen.coerceAtLeast(0))
    }

    /**
     * The lines that would change, one [LineChange] per line, at most [limit] of them. Only the lines whose number is
     * in [only] are looked at when it is given. [stop] is asked as the text is read (see [SearchLogic.findLines]).
     */
    fun changes(
        text: String,
        pattern: Pattern,
        template: String,
        limit: Int,
        only: Set<Int>? = null,
        stop: () -> Boolean = { false },
    ): List<LineChange> {
        val out = ArrayList<LineChange>()
        eachLine(text, stop) { lineNo, line, _ ->
            if (out.size >= limit) return@eachLine false
            if (only == null || lineNo in only) {
                replaceLine(line, pattern, template, stop)?.let {
                    val before = SearchLogic.snippet(lineNo, line, it.firstCol, it.firstLen)
                    val after = SearchLogic.snippet(lineNo, it.text, it.firstCol, it.firstNewLen)
                    out.add(LineChange(lineNo, before, after, it.matches))
                }
            }
            true
        }
        return out
    }

    /** [text] with the matches replaced in the lines of [only] (every line when null). Throws [ReplacementException]. */
    fun replaceIn(
        text: String,
        pattern: Pattern,
        template: String,
        only: Set<Int>? = null,
        stop: () -> Boolean = { false },
    ): Replaced {
        val out = StringBuilder(text.length + 64)
        var lines = 0
        var matches = 0
        var copied = 0
        eachLine(text, stop) { lineNo, line, start ->
            if (only == null || lineNo in only) {
                replaceLine(line, pattern, template, stop)?.let {
                    out.append(text, copied, start).append(it.text)
                    copied = start + line.length
                    lines++
                    matches += it.matches
                }
            }
            true
        }
        out.append(text, copied, text.length)
        return Replaced(out.toString(), lines, matches)
    }

    /**
     * Calls [each] with the number (from 1), the text (without \n and a \r before it) and the start offset of every line
     * of [text], until it says false. A text that ends with \n has an empty last line, as in findLines.
     */
    private inline fun eachLine(text: String, stop: () -> Boolean, each: (Int, String, Int) -> Boolean) {
        var lineNo = 0
        var start = 0
        while (start <= text.length) {
            if (stop()) throw java.util.concurrent.CancellationException()
            var end = text.indexOf('\n', start)
            if (end < 0) end = text.length
            lineNo++
            var lineEnd = end
            if (lineEnd > start && text[lineEnd - 1] == '\r') lineEnd--
            if (!each(lineNo, text.substring(start, lineEnd), start)) return
            if (end >= text.length) return
            start = end + 1
        }
    }
}
