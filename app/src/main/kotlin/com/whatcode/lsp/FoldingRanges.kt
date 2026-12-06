package com.whatcode.lsp

import com.whatcode.editor.FoldRegion
import com.whatcode.editor.FoldRegions

/** A stretch of lines that a language server says can be folded: the line that stays on show, and the line the stretch runs to. */
class FoldSpan(val startLine: Int, val endLine: Int, val kind: String? = null)

/**
 * The blocks a language server gives to code folding (`textDocument/foldingRange`): turns its stretches of lines into the
 * blocks the editor folds, and puts them beside the ones the editor finds itself. Plain logic like [SelectionRanges] and
 * [CodeLenses], so it is unit tested without Android.
 */
object FoldingRanges {

    /** The most stretches read from one answer; a server that sends more than this is read as far as this. */
    const val MAX_READ = 5_000

    /** How long after the typing stops the server is asked again, so that typing asks nothing. */
    const val AFTER_TYPING_MS = 800L

    /** How long after a file opens, or a server becomes ready, the server is asked. */
    const val FIRST_MS = 400L

    /**
     * The blocks of [spans] in [text], in the order of their header lines, one for each header (a server that sends two
     * stretches from one line gets the one that hides the most). As the protocol says, the line a stretch starts on stays on
     * show and the lines after it up to and including its end line are hidden; the servers that matter stop one line before
     * a closing bracket or tag, so that line stays on show too, exactly as it does for a block the editor finds itself. A
     * block hides at least [minLines] lines, as the editor's own do. A stretch that is empty, backwards or past the text
     * is cut at the text, and a block that would end on the unfinished last line of a text stops short of it, because a
     * hidden text always ends with a line break.
     */
    fun regions(spans: List<FoldSpan>, text: CharSequence, minLines: Int): List<FoldRegion> {
        if (spans.isEmpty()) return emptyList()
        val starts = FoldRegions.lineStarts(text)
        val lines = starts.size
        val min = maxOf(minLines, FoldRegions.MIN_LINES_LOWEST)
        val byHeader = HashMap<Int, FoldRegion>()
        for (span in spans.take(MAX_READ)) {
            val first = span.startLine
            if (first < 0 || first >= lines - 1 || span.endLine <= first) continue
            // The last line needs a line break after it to be hidden, so the one that ends the text cannot be.
            val last = minOf(span.endLine, lines - 2)
            if (last - first < min) continue
            val region = FoldRegion(starts[first], starts[first + 1], starts[last + 1])
            val old = byHeader[region.header]
            if (old == null || old.end < region.end) byHeader[region.header] = region
        }
        return byHeader.values.sortedBy { it.header }
    }

    /**
     * The blocks the editor finds ([local]) and the ones a server gave ([server]) as one list in the order of the header
     * lines. Where both have a block under one header, the server's is taken, because it knows what the block is.
     */
    fun merge(local: List<FoldRegion>, server: List<FoldRegion>): List<FoldRegion> {
        if (server.isEmpty()) return local
        if (local.isEmpty()) return server
        val byHeader = HashMap<Int, FoldRegion>(local.size + server.size)
        for (r in local) byHeader[r.header] = r
        for (r in server) byHeader[r.header] = r
        return byHeader.values.sortedBy { it.header }
    }
}
