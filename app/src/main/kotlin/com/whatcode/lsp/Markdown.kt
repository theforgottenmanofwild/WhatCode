package com.whatcode.lsp

/**
 * A small reader for the Markdown that language servers put in their hover answers and documentation: code blocks,
 * headings, bold, italic, `code`, links, bullets and quotes. It gives plain text and the stretches of it that are
 * styled, so a view can draw them with spans. Anything it does not know is left as it was written. No Android here
 * (unit tested).
 */
object Markdown {

    enum class Kind { BOLD, ITALIC, CODE, HEADING, LINK, BLOCK, QUOTE }

    /** The stretch from [start] to [end] of the text is of [kind]; a link's address is in [arg]. */
    class Span(val start: Int, val end: Int, val kind: Kind, val arg: String? = null)

    class Doc(val text: String, val spans: List<Span>) {
        val isEmpty: Boolean get() = text.isEmpty()
    }

    private val tag = Regex("</?[a-zA-Z][^<>]*>")
    private val heading = Regex("^\\s{0,3}(#{1,6})\\s+(.*?)\\s*#*\\s*$")
    private val bullet = Regex("^(\\s*)[-*+]\\s+(.*)$")
    private val rule = Regex("^\\s{0,3}([-*_])(\\s*\\1){2,}\\s*$")
    private const val ESCAPABLE = "\\`*_{}[]()#+-.!<>|~"

    /** [source] as plain text with its styled stretches. */
    fun parse(source: String): Doc {
        val out = StringBuilder()
        val spans = ArrayList<Span>()
        var fence: String? = null
        var blockStart = -1

        fun breakBeforeBlock() {
            if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append(if (out.endsWith("\n")) "\n" else "\n\n")
        }

        fun closeBlock() {
            if (blockStart >= 0 && out.length > blockStart) {
                val end = if (out.endsWith("\n")) out.length - 1 else out.length
                if (end > blockStart) spans.add(Span(blockStart, end, Kind.BLOCK))
            }
            blockStart = -1
            fence = null
        }

        for (raw in source.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            val trimmed = raw.trimStart()
            val open = fence
            if (open != null) {
                if (trimmed.startsWith(open)) {
                    closeBlock()
                    out.append('\n')
                } else {
                    out.append(raw).append('\n')
                }
                continue
            }
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                breakBeforeBlock()
                fence = trimmed.take(3)
                blockStart = out.length
                continue
            }
            val line = clean(raw)
            if (line.isBlank()) {
                if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append('\n')
                continue
            }
            if (rule.matches(line)) {
                if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append(if (out.endsWith("\n")) "\n" else "\n\n")
                continue
            }
            val h = heading.matchEntire(line)
            if (h != null) {
                val a = out.length
                inline(h.groupValues[2], out, spans)
                spans.add(Span(a, out.length, Kind.HEADING))
                out.append('\n')
                continue
            }
            val b = bullet.matchEntire(line)
            if (b != null) {
                out.append(b.groupValues[1]).append("\u2022 ")
                inline(b.groupValues[2], out, spans)
                out.append('\n')
                continue
            }
            if (line.trimStart().startsWith(">")) {
                val a = out.length
                inline(line.trimStart().removePrefix(">").trimStart(), out, spans)
                spans.add(Span(a, out.length, Kind.QUOTE))
                out.append('\n')
                continue
            }
            inline(line, out, spans)
            out.append('\n')
        }
        if (fence != null) closeBlock()

        // No white space at either end; the stretches move with the text and are cut where it ends.
        var lead = 0
        while (lead < out.length && out[lead].isWhitespace()) lead++
        var end = out.length
        while (end > lead && out[end - 1].isWhitespace()) end--
        val text = out.substring(lead, end)
        val kept = spans.mapNotNull { s ->
            val a = (s.start - lead).coerceIn(0, text.length)
            val z = (s.end - lead).coerceIn(0, text.length)
            if (z > a) Span(a, z, s.kind, s.arg) else null
        }
        return Doc(text, kept)
    }

    /** A line without the HTML some servers put in their Markdown. */
    private fun clean(line: String): String = line
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(tag, "")
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&amp;", "&")

    /** Writes [s] to [out] with its inline styles taken out of the text and put in [spans]. */
    private fun inline(s: String, out: StringBuilder, spans: MutableList<Span>) {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && i + 1 < s.length && s[i + 1] in ESCAPABLE -> {
                    out.append(s[i + 1])
                    i += 2
                }
                c == '`' -> {
                    var ticks = 1
                    while (i + ticks < s.length && s[i + ticks] == '`') ticks++
                    val mark = "`".repeat(ticks)
                    val close = s.indexOf(mark, i + ticks)
                    if (close < 0) {
                        out.append(mark)
                        i += ticks
                    } else {
                        val body = s.substring(i + ticks, close).trim()
                        val a = out.length
                        out.append(body)
                        if (body.isNotEmpty()) spans.add(Span(a, out.length, Kind.CODE))
                        i = close + ticks
                    }
                }
                (c == '*' || c == '_') && i + 1 < s.length && s[i + 1] == c -> {
                    val close = s.indexOf("$c$c", i + 2)
                    if (close > i + 2 && !(c == '_' && i > 0 && s[i - 1].isLetterOrDigit())) {
                        val a = out.length
                        inline(s.substring(i + 2, close), out, spans)
                        spans.add(Span(a, out.length, Kind.BOLD))
                        i = close + 2
                    } else {
                        out.append(c).append(c)
                        i += 2
                    }
                }
                c == '*' || c == '_' -> {
                    val close = closeOf(s, i, c)
                    if (close > 0) {
                        val a = out.length
                        inline(s.substring(i + 1, close), out, spans)
                        spans.add(Span(a, out.length, Kind.ITALIC))
                        i = close + 1
                    } else {
                        out.append(c)
                        i++
                    }
                }
                c == '[' -> {
                    val mid = s.indexOf("](", i + 1)
                    val close = if (mid > 0) s.indexOf(')', mid + 2) else -1
                    if (mid > i + 1 && close > mid) {
                        val a = out.length
                        inline(s.substring(i + 1, mid), out, spans)
                        spans.add(Span(a, out.length, Kind.LINK, s.substring(mid + 2, close).trim().substringBefore(' ')))
                        i = close + 1
                    } else {
                        out.append(c)
                        i++
                    }
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
    }

    /** Where the single [mark] that closes the one at [at] is, or -1 when it is not an emphasis at all (a word with an underscore, a lone star). */
    private fun closeOf(s: String, at: Int, mark: Char): Int {
        if (at + 1 >= s.length || s[at + 1].isWhitespace()) return -1
        if (mark == '_' && at > 0 && s[at - 1].isLetterOrDigit()) return -1
        var j = at + 1
        while (j < s.length) {
            if (s[j] == '\\') {
                j += 2
                continue
            }
            if (s[j] == mark && !s[j - 1].isWhitespace() && (j + 1 >= s.length || s[j + 1] != mark)) {
                if (mark == '_' && j + 1 < s.length && s[j + 1].isLetterOrDigit()) {
                    j++
                    continue
                }
                return j
            }
            j++
        }
        return -1
    }
}
