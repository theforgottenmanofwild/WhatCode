package com.whatcode.lsp

import com.whatcode.editor.SelectionExpander

/**
 * The steps a language server gives to the "expand selection" key (`textDocument/selectionRange`): turns the stretches of
 * its answer into offsets in the text on screen and keeps the ones that make sense. Plain logic like [Problems] and
 * [CodeLenses], so it is unit tested without Android.
 */
object SelectionRanges {

    /** The most levels read from one answer; a server that nests deeper than this is read as far as this. */
    const val MAX_LEVELS = 64

    /** A file longer than this gets no steps from a server, so the key stays quick (and the server is not asked) in a huge file. */
    const val MAX_CHARS = 1_000_000

    /** How long the cursor rests before the server is asked, so that moving it about asks nothing. */
    const val REST_MS = 350L

    /**
     * The stretches of [chain] (smallest first, as [Lsp.selectionChain] reads them) as offsets in [text]. An empty stretch
     * is left out, and so is one that does not enclose the one before it or says the same as it, because the expander only
     * ever grows. A place past the end of its line is put at the end of the line, as everywhere else.
     */
    fun ranges(chain: List<TextSpan>, text: CharSequence): List<SelectionExpander.Range> {
        if (chain.isEmpty()) return emptyList()
        val starts = Lsp.lineStarts(text)
        val out = ArrayList<SelectionExpander.Range>()
        for (span in chain) {
            val a = Lsp.offsetIn(text, starts, span.startLine, span.startChar)
            val b = Lsp.offsetIn(text, starts, span.endLine, span.endChar)
            if (b <= a) continue
            val last = out.lastOrNull()
            if (last != null && (a > last.start || b < last.end || (a == last.start && b == last.end))) continue
            out.add(SelectionExpander.Range(a, b))
            if (out.size >= MAX_LEVELS) break
        }
        return out
    }
}
