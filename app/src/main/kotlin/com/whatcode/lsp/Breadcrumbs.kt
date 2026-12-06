package com.whatcode.lsp

import com.whatcode.editor.Outline

/** One entry of a file's outline, in offsets of the text: what it is called, what it is, the stretch it covers and where its name starts. */
class Crumb(val name: String, val kind: Int, val from: Int, val to: Int, val nameAt: Int) {
    /** The same entry [delta] characters further on. */
    fun moved(delta: Int) = Crumb(name, kind, from + delta, to + delta, nameAt + delta)
}

/**
 * The outline of a file as a tree worked out from the stretches its entries cover: the entry that holds an offset, what
 * holds that entry, and what its neighbours are. The entries are in the order of where they start and, for those that
 * start together, the bigger first, so an entry always comes after the one that holds it. The nesting is found here and
 * not taken from the answer, so a tree of symbols and a flat list of them (both are what servers send) work out the same.
 */
class ScopeTree(val crumbs: List<Crumb>) {

    /** For each entry the place of the entry that holds it, or -1 when it is at the top. */
    val parents: IntArray by lazy {
        val out = IntArray(crumbs.size)
        val open = IntArray(crumbs.size)
        var depth = 0
        for ((i, c) in crumbs.withIndex()) {
            // What does not reach as far as this entry's end does not hold it (and what ends before it starts cannot).
            while (depth > 0 && crumbs[open[depth - 1]].to < c.to) depth--
            out[i] = if (depth == 0) -1 else open[depth - 1]
            open[depth++] = i
        }
        out
    }

    val isEmpty: Boolean get() = crumbs.isEmpty()

    /** The smallest entry that holds [offset] (an offset right at the end of an entry is in it), or -1 when none does. */
    fun innermost(offset: Int): Int {
        if (crumbs.isEmpty()) return -1
        // The last entry that starts at or before the offset; one that holds the offset is it or before it.
        var lo = 0
        var hi = crumbs.size - 1
        var last = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (crumbs[mid].from <= offset) {
                last = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        var i = last
        while (i >= 0) {
            if (crumbs[i].to >= offset) return i
            i--
        }
        return -1
    }

    /** The places of the entries that hold [offset], the outermost first; empty when none does. */
    fun chain(offset: Int): List<Int> {
        var i = innermost(offset)
        if (i < 0) return emptyList()
        val out = ArrayList<Int>()
        while (i >= 0) {
            out.add(i)
            i = parents[i]
        }
        out.reverse()
        return out
    }

    /** The places of the entries right inside the entry [parent] (-1 for the top of the file), in order. */
    fun children(parent: Int): List<Int> {
        val p = parents
        val out = ArrayList<Int>()
        for (i in p.indices) if (p[i] == parent) out.add(i)
        return out
    }
}

/**
 * The path to the cursor, from the outline a language server gives (`textDocument/documentSymbol`): `Foo › run` in the
 * status bar and a list of it to tap, each name leading to the others at its level. Plain logic like [FoldingRanges], so
 * it is unit tested without Android.
 */
object Breadcrumbs {

    /** The most entries read from one answer. */
    const val MAX_READ = 5_000

    /** A text with more characters than this gets no path, as with the outline the editor finds itself. */
    const val MAX_CHARS = 200_000

    /** How long after the typing stops the server is asked again. */
    const val AFTER_TYPING_MS = 900L

    /** How long after a file opens, or a server becomes ready, the server is asked. */
    const val FIRST_MS = 500L

    /** The longest the path is in the status bar, in characters. */
    const val LABEL_MAX = 40

    /** The longest a name is in a list, in characters. */
    private const val NAME_MAX = 80

    private val WHITE = Regex("\\s+")

    // The kinds of the protocol that are small things inside a function (its variables), which break up a path more than they tell.
    private val DATA_KINDS = setOf(13, 14, 15, 16, 17, 18, 19, 20, 21, 26)
    private val FUNCTION_KINDS = setOf(6, 9, 12)

    /** A name on one line: every run of white space (a name from a test title may hold line breaks) is one space. */
    private fun oneLine(name: String) = name.replace(WHITE, " ").trim()

    /**
     * The tree of [symbols] in [text]. An entry that has no name is left out. So is a variable, a constant or another
     * plain value that sits inside a function or method and holds nothing of its own, such as the `count` of a function
     * body, because a path through every local is noise; one that holds other entries (a function kept in a constant) stays.
     */
    fun tree(symbols: List<ScopeSymbol>, text: CharSequence): ScopeTree {
        if (symbols.isEmpty()) return ScopeTree(emptyList())
        val starts = Lsp.lineStarts(text)
        val all = ArrayList<Crumb>(symbols.size)
        for (s in symbols) {
            val name = oneLine(s.name)
            if (name.isEmpty()) continue
            val from = Lsp.offsetIn(text, starts, s.startLine, s.startCharacter)
            val to = maxOf(from, Lsp.offsetIn(text, starts, s.endLine, s.endCharacter))
            val at = Lsp.offsetIn(text, starts, s.nameLine, s.nameCharacter).coerceIn(from, to)
            all.add(Crumb(name, s.kind, from, to, at))
        }
        // The bigger stretch first where two start at one place; a stable sort keeps the server's order for equal ones.
        val sorted = ArrayList(all.sortedWith(compareBy<Crumb> { it.from }.thenByDescending { it.to }))
        val parents = ScopeTree(sorted).parents
        val holdsSomething = BooleanArray(sorted.size)
        for (i in sorted.indices) if (parents[i] >= 0) holdsSomething[parents[i]] = true
        val kept = ArrayList<Crumb>(sorted.size)
        for ((i, c) in sorted.withIndex()) {
            val inside = parents[i]
            val local = c.kind in DATA_KINDS && !holdsSomething[i] && inside >= 0 && sorted[inside].kind in FUNCTION_KINDS
            if (!local) kept.add(c)
        }
        return ScopeTree(kept)
    }

    /**
     * [tree] after [removed] characters at [at] were replaced by [added]: an entry after the change moves with it, one
     * before it stays, one that holds the change keeps its start and grows or shrinks by as much (so the path does not
     * jump while a new answer is awaited), and one the change cuts across is left out. As with the folded blocks.
     */
    fun shifted(tree: ScopeTree, at: Int, removed: Int, added: Int): ScopeTree {
        if (tree.isEmpty) return tree
        val end = at + removed
        val delta = added - removed
        val out = ArrayList<Crumb>(tree.crumbs.size)
        for (c in tree.crumbs) {
            when {
                end <= c.from -> out.add(c.moved(delta))
                at >= c.to -> out.add(c)
                at >= c.from && end <= c.to -> out.add(Crumb(c.name, c.kind, c.from, c.to + delta, if (c.nameAt >= end) c.nameAt + delta else c.nameAt))
            }
        }
        return ScopeTree(out)
    }

    /** The names of the entries at [places] of [tree], for the path. */
    fun names(tree: ScopeTree, places: List<Int>): List<String> = places.map { tree.crumbs[it].name }

    /** The path as the status bar writes it, such as `Foo › run`: see [Outline.labelOf]. */
    fun label(names: List<String>, max: Int = LABEL_MAX): String = Outline.labelOf(names, max)

    /** A name as a list shows it: on one line and cut short when it is very long. */
    fun shown(name: String): String {
        val one = oneLine(name)
        return if (one.length > NAME_MAX) one.substring(0, NAME_MAX - 1) + "\u2026" else one
    }
}
