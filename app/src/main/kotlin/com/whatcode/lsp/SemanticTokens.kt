package com.whatcode.lsp

import com.whatcode.editor.SyntaxRole

/** The names a server gave to the numbers its semantic tokens are made of: a token's kind is `types[n]`, its modifiers are bits of `modifiers`. */
class SemanticLegend(val types: List<String>, val modifiers: List<String>)

/** What a server answered to a request for semantic tokens: the numbers as sent (5 for each token) and the id to ask for changes since. */
class SemanticData(val resultId: String?, val data: IntArray)

/** One change in a list of tokens: [deleteCount] numbers at [start] are replaced by [data]. */
class SemanticEdit(val start: Int, val deleteCount: Int, val data: IntArray)

/** The answer to a request for changes: either the whole list again ([full]) or the [edits] to the list that is known. */
class SemanticDelta(val resultId: String?, val full: IntArray?, val edits: List<SemanticEdit>)

/** The colours of a file as one server gives them, with the names its numbers stand for. */
class SemanticResult(val data: IntArray, val legend: SemanticLegend)

/**
 * The stretches to colour, as three lists of the same length: where each [from] begins and [to] ends in the text, and
 * what [code] to colour it with (see [SemanticTokens.codeOf]). Sorted by place, never overlapping.
 */
class SemanticRuns(val from: IntArray, val to: IntArray, val code: IntArray, val size: Int) {
    companion object {
        val NONE = SemanticRuns(IntArray(0), IntArray(0), IntArray(0), 0)
    }
}

/**
 * Semantic highlighting: a language server knows what a name is (a class, a parameter, a constant), which the editor's
 * own highlighter, that only looks at the words, cannot tell. The server sends a list of numbers; this reads it,
 * keeps it up to date from the changes a server sends later, and chooses which of the editor's syntax colours each
 * kind gets. Colours for the things the built-in highlighter already knows well (keywords, strings, numbers, comments)
 * are not taken from the server, so those never change colour when the server's answer arrives. No Android here (unit
 * tested).
 */
object SemanticTokens {

    /** The most tokens that are used from one answer; a server that sends more is read as far as this. */
    const val MAX_TOKENS = 120_000

    /** A token with this bit set in its [codeOf] is for a deprecated name, which is also struck through. */
    const val DEPRECATED_BIT = 0x100

    /** The code for a name that is shown in the editor's ordinary text colour. */
    const val PLAIN = 0

    /** The token kinds and modifiers the editor says it understands, so servers send nothing it cannot use. */
    val TYPES = listOf(
        "namespace", "type", "class", "enum", "interface", "struct", "typeParameter", "parameter", "variable", "property",
        "enumMember", "event", "function", "method", "macro", "keyword", "modifier", "comment", "string", "number", "regexp",
        "operator", "decorator", "label",
    )
    val MODIFIERS = listOf(
        "declaration", "definition", "readonly", "static", "deprecated", "abstract", "async", "modification", "documentation",
        "defaultLibrary",
    )

    // ------------------------------------------------------------------ keeping the list up to date

    /**
     * [old] with [edits] made, or null when an edit does not fit it (the server and the editor no longer agree, and the
     * whole list has to be asked for again). Every edit's place is a place in [old], as the protocol says.
     */
    fun applyEdits(old: IntArray, edits: List<SemanticEdit>): IntArray? {
        val sorted = edits.sortedBy { it.start }
        var length = old.size.toLong()
        var at = 0
        for (e in sorted) {
            if (e.start < at || e.deleteCount < 0 || e.start.toLong() + e.deleteCount > old.size) return null
            length += e.data.size - e.deleteCount
            at = e.start + e.deleteCount
        }
        if (length < 0 || length > MAX_TOKENS * 5L) return null
        val out = IntArray(length.toInt())
        var from = 0
        var to = 0
        for (e in sorted) {
            System.arraycopy(old, from, out, to, e.start - from)
            to += e.start - from
            System.arraycopy(e.data, 0, out, to, e.data.size)
            to += e.data.size
            from = e.start + e.deleteCount
        }
        System.arraycopy(old, from, out, to, old.size - from)
        return out
    }

    // ------------------------------------------------------------------ what a name is coloured with

    /**
     * The colour for a name of [type] with [modifiers]: a code that is `PLAIN`, or one more than the number of the
     * [SyntaxRole] to use, with [DEPRECATED_BIT] when the name is deprecated. Returns -1 for a kind that is left to the
     * editor's own highlighter.
     */
    fun codeOf(type: String, modifiers: Set<String>): Int {
        val deprecated = if ("deprecated" in modifiers) DEPRECATED_BIT else 0
        val role: SyntaxRole? = when (type) {
            "namespace", "type", "class", "enum", "interface", "struct", "typeParameter" -> SyntaxRole.TYPE
            "function", "method", "macro", "decorator" -> SyntaxRole.FUNCTION
            "property", "member", "event" -> SyntaxRole.PROPERTY
            "enumMember" -> SyntaxRole.CONSTANT
            // What a variable is called does not make it special, unless it cannot change.
            "variable" -> if ("readonly" in modifiers) SyntaxRole.CONSTANT else null
            "parameter" -> null
            // Keywords, strings, numbers, comments and operators, and anything the editor does not know, keep the colour
            // the built-in highlighter gave them.
            else -> return -1
        }
        return (if (role == null) PLAIN else role.ordinal + 1) or deprecated
    }

    /** The role of a [codeOf] code, or null for ordinary text. */
    fun roleOf(code: Int): SyntaxRole? {
        val n = (code and DEPRECATED_BIT.inv())
        return if (n <= 0) null else SyntaxRole.values().getOrNull(n - 1)
    }

    // ------------------------------------------------------------------ reading the numbers

    /** The names of the modifier bits that are set in [bits]. */
    private fun modifierNames(legend: SemanticLegend, bits: Int): Set<String> {
        if (bits == 0) return emptySet()
        val out = HashSet<String>()
        for (i in legend.modifiers.indices) if (i < 31 && bits and (1 shl i) != 0) out.add(legend.modifiers[i])
        return out
    }

    /**
     * The stretches of [text] to colour for the tokens in [data] (5 numbers each: lines down from the one before, characters
     * along from the one before or from the line's start, length, kind, modifiers). Tokens that do not fit the text (a
     * line that is not there, a length of nothing) are left out, a token is cut at the end of its line, and tokens that
     * would overlap the one before are dropped, so a server that is a little wrong never makes a wrong colour.
     */
    fun runs(data: IntArray, legend: SemanticLegend, text: CharSequence): SemanticRuns {
        val count = minOf(data.size / 5, MAX_TOKENS)
        if (count == 0) return SemanticRuns.NONE
        val starts = Lsp.lineStarts(text)
        val from = IntArray(count)
        val to = IntArray(count)
        val code = IntArray(count)
        val cache = HashMap<Long, Int>()
        var n = 0
        var line = 0
        var character = 0
        var last = 0
        for (i in 0 until count) {
            val b = i * 5
            val down = data[b]
            val along = data[b + 1]
            val length = data[b + 2]
            if (down < 0 || along < 0) break // the numbers are damaged: what came before is still good
            line += down
            character = if (down == 0) character + along else along
            if (line >= starts.size) break
            if (length <= 0) continue
            val typeIndex = data[b + 3]
            val bits = data[b + 4]
            val key = (typeIndex.toLong() shl 32) or (bits.toLong() and 0xFFFFFFFFL)
            val chosen = cache.getOrPut(key) {
                val type = legend.types.getOrNull(typeIndex) ?: return@getOrPut -1
                codeOf(type, modifierNames(legend, bits))
            }
            if (chosen < 0) continue
            val lineStart = starts[line]
            var lineEnd = lineStart
            while (lineEnd < text.length && text[lineEnd] != '\n' && text[lineEnd] != '\r') lineEnd++
            val start = lineStart + character
            if (character < 0 || start >= lineEnd || start < last) continue
            val end = minOf(start.toLong() + length, lineEnd.toLong()).toInt()
            from[n] = start
            to[n] = end
            code[n] = chosen
            last = end
            n++
        }
        return if (n == count) SemanticRuns(from, to, code, n) else SemanticRuns(from.copyOf(n), to.copyOf(n), code.copyOf(n), n)
    }

    // ------------------------------------------------------------------ when to ask, and for how much

    /** How a file is asked about. */
    enum class Plan { NONE, FULL, RANGE }

    /** Files longer than this are asked about in parts (the lines on the screen and around), when the server can. */
    const val RANGE_ABOVE = 60_000

    /**
     * What to ask a server for a text of [length] characters: nothing when it is longer than [limit] or the server
     * cannot colour; the lines on the screen when it is long and the server can answer for a range; else all of it.
     */
    fun plan(length: Int, limit: Int, full: Boolean, range: Boolean): Plan = when {
        length > limit || (!full && !range) -> Plan.NONE
        range && (length > RANGE_ABOVE || !full) -> Plan.RANGE
        full -> Plan.FULL
        else -> Plan.NONE
    }
}
