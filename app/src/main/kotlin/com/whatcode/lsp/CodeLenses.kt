package com.whatcode.lsp

/**
 * One code lens a server sent: a small line of words that belongs to a place in the text, such as `3 references` or
 * `Run test`. [line] and [character] begin the range it belongs to (the lens is written at the end of that line).
 * [command] says what the words are and what a tap does; a server may send a lens without one and fill it in later
 * (see [LspClient.resolveCodeLens]), and [raw] is the object as it was sent, which that request has to hand back. A lens
 * that is [stale] shows the words of an earlier answer until the new one is filled in, and cannot be tapped meanwhile.
 */
class CodeLens(
    val line: Int,
    val character: Int,
    val endLine: Int,
    val endChar: Int,
    val command: LspCommand?,
    val raw: Map<String, Any?>? = null,
    val stale: Boolean = false,
) {
    /** The client that sent it, so the same server is asked to fill it in and to run its command. */
    @Volatile var owner: LspClient? = null
}

/** A lens with its place in the text as it is now; [offset] moves along as the text is typed in. */
class PlacedLens(var offset: Int, var lens: CodeLens) {
    /** True when filling it in was tried and gave nothing, so it is not tried again for this answer. */
    var tried = false
}

/** What is drawn for one lens at the end of its line: its [text], and the lens itself. A chip that stands for several hidden for lack of room lists them in [rest]. */
class LensChip(val text: String, val placed: PlacedLens, val rest: List<PlacedLens> = emptyList())

/**
 * Code lens: how a lens is kept in the right place while the text is typed in, which are asked to be filled in, what is
 * written for each at the end of its line and what a tap on it does. Like the inlay hints, the lenses are drawn after
 * the end of the line rather than put in the text, so the text, the cursor, the selection and every offset stay as they
 * are. No Android here (unit tested).
 */
object CodeLenses {

    /** The command a server gives to a lens that lists places, such as `3 references` or `2 implementations`; the editor shows them itself. */
    const val SHOW_REFERENCES = "editor.action.showReferences"

    /**
     * The names under which servers give a lens that lists places. They all hand the places over as the third argument
     * (after the file and the position), the way the command of VS Code does, so one reading serves them all.
     */
    private val LISTING_COMMANDS = setOf(SHOW_REFERENCES, "editor.action.peekLocations", "rust-analyzer.showReferences")

    /** The most lenses that are filled in by one request to the server. */
    const val BATCH = 20

    /** The most lenses that are used from one answer. */
    const val MAX_LENSES = 2000

    /** The most characters a chip shows; a longer title is cut with `…`. */
    const val CHIP_MAX = 32

    /** The most lenses that are filled in for the lines on screen at one time. */
    const val SCREENFUL = 60

    /** What a tap on a lens does. */
    sealed class Action {
        /** Shows the [places] in a list. */
        class ShowReferences(val places: List<Location>) : Action()

        /** Asks the server that sent the lens to run [command]. */
        class Run(val command: LspCommand) : Action()

        /** There is nothing to do. */
        object None : Action()
    }

    /** What a tap on a lens with [command] does. */
    fun actionOf(command: LspCommand): Action = when {
        command.command in LISTING_COMMANDS -> Action.ShowReferences(Lsp.locations(command.arguments.getOrNull(2)))
        command.command.isBlank() -> Action.None
        else -> Action.Run(command)
    }

    /** True for a lens that lists places (references and implementations), false for one that runs something (`Run test`). */
    fun isReference(command: LspCommand?): Boolean = command != null && command.command in LISTING_COMMANDS

    /** True when a file of [length] characters gets code lens at all, with the longest that does being [max]. */
    fun allowed(length: Int, max: Int): Boolean = length in 1..max

    // ------------------------------------------------------------------ places

    /**
     * [lenses] as places in [text], in text order. Two lenses with the same words at the same place (two servers, or a
     * server that says it twice) are one. A lens on a line that is not there is left out.
     */
    fun place(text: CharSequence, lenses: List<CodeLens>): List<PlacedLens> {
        if (lenses.isEmpty()) return emptyList()
        val starts = Lsp.lineStarts(text)
        val out = ArrayList<PlacedLens>(minOf(lenses.size, MAX_LENSES))
        for (l in lenses) {
            if (out.size >= MAX_LENSES) break
            if (l.line < 0 || l.line >= starts.size) continue
            out.add(PlacedLens(Lsp.offsetIn(text, starts, l.line, l.character), l))
        }
        out.sortBy { it.offset }
        val seen = HashSet<Pair<Int, String>>()
        return out.filter { seen.add(it.offset to (it.lens.command?.title.orEmpty())) }
    }

    /**
     * The lenses after the text changed: [removed] characters at [at] were replaced by [added]. A lens after the change
     * moves with the text and one before it stays; one inside what was replaced goes, because the server will say again
     * what belongs there. The offsets are changed in place; the same list comes back when nothing was dropped.
     */
    fun shift(lenses: List<PlacedLens>, at: Int, removed: Int, added: Int): List<PlacedLens> {
        if (lenses.isEmpty()) return lenses
        val cutEnd = at + removed
        val delta = added - removed
        val inside = lenses.any { it.offset > at && it.offset < cutEnd }
        val kept = if (inside) lenses.filter { it.offset <= at || it.offset >= cutEnd } else lenses
        if (delta != 0) for (l in kept) if (l.offset > at && l.offset >= cutEnd) l.offset += delta
        return kept
    }

    /**
     * The lenses of a new answer, where one the server has not filled in yet takes the words of the lens that was at the
     * same place before ([old]), marked stale, so the words do not disappear and come back at every answer. A lens that
     * is filled in already, or has nothing before it, is as it came.
     */
    fun carryOver(old: List<PlacedLens>, fresh: List<PlacedLens>): List<PlacedLens> {
        if (old.isEmpty() || fresh.isEmpty()) return fresh
        val before = HashMap<Int, LspCommand>()
        for (p in old) p.lens.command?.let { before.putIfAbsent(p.offset, it) }
        return fresh.map { p ->
            val l = p.lens
            val shown = if (l.command == null) before[p.offset] else null
            if (shown == null) {
                p
            } else {
                val carried = CodeLens(l.line, l.character, l.endLine, l.endChar, shown, l.raw, stale = true)
                carried.owner = l.owner
                PlacedLens(p.offset, carried)
            }
        }
    }

    /** The index of the first lens at or after [offset] in [lenses], which are in text order. */
    fun firstAtOrAfter(lenses: List<PlacedLens>, offset: Int): Int {
        var lo = 0
        var hi = lenses.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (lenses[mid].offset < offset) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /**
     * The next lenses to ask the server to fill in: those between [from] and [to] that are empty or stale and were not
     * tried, at most [limit], in text order.
     */
    fun toResolve(lenses: List<PlacedLens>, from: Int, to: Int, limit: Int = SCREENFUL): List<PlacedLens> {
        val out = ArrayList<PlacedLens>()
        var i = firstAtOrAfter(lenses, from)
        while (i < lenses.size && lenses[i].offset <= to && out.size < limit) {
            val p = lenses[i++]
            if (!p.tried && p.lens.raw != null && (p.lens.command == null || p.lens.stale)) out.add(p)
        }
        return out
    }

    // ------------------------------------------------------------------ words

    /** [s] on one line, with runs of white space made one space. */
    private fun oneLine(s: String): String = s.replace(Regex("\\s+"), " ").trim()

    /** [s] cut to [max] characters with `…`. */
    fun cut(s: String, max: Int = CHIP_MAX): String = if (s.length <= max) s else s.substring(0, max - 1).trimEnd() + "\u2026"

    /** What is written for [lens]: its title on one line, cut; empty for a lens that is not filled in. */
    fun title(lens: CodeLens): String = cut(oneLine(lens.command?.title.orEmpty()))

    /**
     * The chips for the lenses [group] of one line, in text order. A lens that is not filled in has none, nor has one
     * whose command [allow] refuses (the choice of which lenses to show can only be made once the words are known), and
     * a chip that says the same as the one before is left out.
     */
    fun chips(group: List<PlacedLens>, allow: (LspCommand?) -> Boolean = { true }): List<LensChip> {
        val out = ArrayList<LensChip>(group.size)
        var last: String? = null
        for (p in group) {
            if (!allow(p.lens.command)) continue
            val t = title(p.lens)
            if (t.isEmpty() || t == last) continue
            last = t
            out.add(LensChip(t, p))
        }
        return out
    }
}
