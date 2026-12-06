package com.whatcode.lsp

/**
 * One inlay hint a server sent: a small note the editor draws beside the code, such as `: string` after a variable or
 * `port:` before an argument. [label] is all of its words, [kind] is 1 for a type and 2 for a parameter name (0 for
 * anything else), [place] is where the first part of the label leads (a parameter's declaration, a type's definition),
 * and [edits] are the changes that would write the hint into the text. [raw] is the object as it was sent, which a
 * request to fill in the rest has to hand back (see [LspClient.resolveInlayHint]).
 */
class InlayHint(
    val line: Int,
    val character: Int,
    val label: String,
    val kind: Int,
    val tooltip: String?,
    val place: Location?,
    val edits: List<RangeEdit>,
    val raw: Map<String, Any?>? = null,
) {
    /** The client that sent it, so the same server is asked again. */
    @Volatile var owner: LspClient? = null
}

/** A hint with its place in the text as it is now; [offset] moves along as the text is typed in. */
class PlacedHint(var offset: Int, val hint: InlayHint)

/** What is drawn for one hint at the end of its line: its [text], and the hint itself. A chip that stands for several hidden for lack of room lists them in [rest]. */
class InlayChip(val text: String, val placed: PlacedHint, val rest: List<PlacedHint> = emptyList())

/**
 * Inlay hints: when to ask, how a hint is kept in the right place while the text is typed in, and what is written at
 * the end of a line for the hints on it. The editor draws the hints after the end of their line rather than between
 * the letters, so the cursor, the selection and every offset in the text stay exactly as they are. To still say what
 * each hint belongs to, a type is written with the name before it (`conn: Connection`) and a parameter name with the
 * start of the argument after it (`port: 8080`). No Android here (unit tested).
 */
object InlayHints {

    /** A hint of a type (`: string`). */
    const val TYPE = 1

    /** A hint of a parameter's name (`port:`). */
    const val PARAMETER = 2

    /** The most hints that are used from one answer. */
    const val MAX_HINTS = 3000

    /** The most characters a chip shows; a longer type is cut with `…` (the whole of it is in the card a tap opens). */
    const val CHIP_MAX = 36

    /** Characters of an argument shown after the name of its parameter. */
    private const val ARGUMENT_MAX = 14

    /** Files up to this many characters are asked about whole; longer ones a screenful at a time. */
    const val WHOLE_BELOW = 30_000

    /** How a file is asked about. */
    enum class Plan { NONE, FULL, RANGE }

    /** What to ask for a text of [length] characters: nothing when it is longer than [limit], the lines on screen when it is long, else all of it. */
    fun plan(length: Int, limit: Int): Plan = when {
        length > limit -> Plan.NONE
        length > WHOLE_BELOW -> Plan.RANGE
        else -> Plan.FULL
    }

    // ------------------------------------------------------------------ places

    /**
     * [hints] as places in [text], in text order. Two hints with the same words at the same place (two servers, or a
     * server that says it twice) are one. A hint on a line that is not there is left out.
     */
    fun place(text: CharSequence, hints: List<InlayHint>): List<PlacedHint> {
        if (hints.isEmpty()) return emptyList()
        val starts = Lsp.lineStarts(text)
        val out = ArrayList<PlacedHint>(minOf(hints.size, MAX_HINTS))
        for (h in hints) {
            if (out.size >= MAX_HINTS) break
            if (h.line < 0 || h.line >= starts.size) continue
            out.add(PlacedHint(Lsp.offsetIn(text, starts, h.line, h.character), h))
        }
        out.sortBy { it.offset }
        val seen = HashSet<Pair<Int, String>>()
        return out.filter { seen.add(it.offset to it.hint.label) }
    }

    /**
     * The hints after the text changed: [removed] characters at [at] were replaced by [added]. A hint after the change
     * moves with the text and one before it stays; one inside what was replaced goes, because the server will say
     * again what belongs there. The offsets are changed in place; the same list comes back when nothing was dropped.
     */
    fun shift(hints: List<PlacedHint>, at: Int, removed: Int, added: Int): List<PlacedHint> {
        if (hints.isEmpty()) return hints
        val cutEnd = at + removed
        val delta = added - removed
        val inside = hints.any { it.offset > at && it.offset < cutEnd }
        val kept = if (inside) hints.filter { it.offset <= at || it.offset >= cutEnd } else hints
        if (delta != 0) for (h in kept) if (h.offset > at && h.offset >= cutEnd) h.offset += delta
        return kept
    }

    // ------------------------------------------------------------------ words

    /** The offset where the line holding [offset] ends (before its line break). */
    fun lineEnd(text: CharSequence, offset: Int): Int {
        var i = offset.coerceIn(0, text.length)
        while (i < text.length && text[i] != '\n' && text[i] != '\r') i++
        return i
    }

    /** The offset where the line holding [offset] begins. */
    fun lineStart(text: CharSequence, offset: Int): Int {
        var i = offset.coerceIn(0, text.length)
        while (i > 0 && text[i - 1] != '\n' && text[i - 1] != '\r') i--
        return i
    }

    private fun isName(c: Char) = c == '_' || c == '$' || c.isLetterOrDigit()

    /** The name that ends at [offset], or "". */
    private fun nameBefore(text: CharSequence, offset: Int): String {
        var a = offset.coerceIn(0, text.length)
        val end = a
        while (a > 0 && isName(text[a - 1])) a--
        return text.subSequence(a, end).toString()
    }

    /** The start of the argument that begins at [offset]: a string, or whatever runs to the next comma or closing bracket, cut short. */
    internal fun argumentAfter(text: CharSequence, offset: Int): String {
        var i = offset.coerceIn(0, text.length)
        while (i < text.length && (text[i] == ' ' || text[i] == '\t')) i++
        val start = i
        if (i < text.length && (text[i] == '"' || text[i] == '\'' || text[i] == '`')) {
            val quote = text[i++]
            while (i < text.length && i - start < ARGUMENT_MAX && text[i] != quote && text[i] != '\n' && text[i] != '\r') i++
            if (i < text.length && text[i] == quote) i++
        } else {
            var depth = 0
            while (i < text.length && i - start < ARGUMENT_MAX) {
                val c = text[i]
                if (c == '\n' || c == '\r') break
                if (c == '(' || c == '[' || c == '{') depth++
                if (c == ')' || c == ']' || c == '}') {
                    if (depth == 0) break
                    depth--
                }
                if (c == ',' && depth == 0) break
                i++
            }
        }
        return text.subSequence(start, i).toString().trim()
    }

    /** [s] on one line, with runs of white space made one space. */
    private fun oneLine(s: String): String = s.replace(Regex("\\s+"), " ").trim()

    /** [s] cut to [max] characters with `…`. */
    fun cut(s: String, max: Int = CHIP_MAX): String = if (s.length <= max) s else s.substring(0, max - 1).trimEnd() + "\u2026"

    /**
     * What is written at the end of the line for [hint] at [offset] of [text]. A type gets the name it belongs to before
     * it (`n: string`); a return type, which follows no name, is written `\u2192 string`; a parameter name gets the start
     * of the argument after it (`port: 8080`).
     */
    fun chipText(text: CharSequence, offset: Int, hint: InlayHint): String {
        val label = oneLine(hint.label)
        val words = when (hint.kind) {
            PARAMETER -> {
                val argument = argumentAfter(text, offset)
                if (argument.isEmpty()) label else "$label $argument"
            }
            TYPE -> {
                val name = nameBefore(text, offset)
                when {
                    name.isNotEmpty() && label.startsWith(":") -> name + label
                    name.isNotEmpty() -> "$name $label"
                    label.startsWith(":") -> "\u2192 " + label.removePrefix(":").trimStart()
                    else -> label
                }
            }
            else -> {
                val name = nameBefore(text, offset)
                if (name.isNotEmpty() && !label.startsWith(":")) "$name $label" else name + label
            }
        }
        return cut(words)
    }

    /**
     * The chips for the hints [group] of one line, in text order. A chip that says the same as the one before is left
     * out, because a server that sends the same hint twice would be read twice.
     */
    fun chips(text: CharSequence, group: List<PlacedHint>): List<InlayChip> {
        val out = ArrayList<InlayChip>(group.size)
        var last: String? = null
        for (p in group) {
            val t = chipText(text, p.offset, p.hint)
            if (t.isEmpty() || t == last) continue
            last = t
            out.add(InlayChip(t, p))
        }
        return out
    }

    /** The index of the first hint at or after [offset] in [hints], which are in text order. */
    fun firstAtOrAfter(hints: List<PlacedHint>, offset: Int): Int {
        var lo = 0
        var hi = hints.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (hints[mid].offset < offset) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** What kind of card a tap on a hint opens: its heading. */
    fun heading(hint: InlayHint): String = when (hint.kind) {
        TYPE -> "Type"
        PARAMETER -> "Parameter name"
        else -> "Hint"
    }
}
