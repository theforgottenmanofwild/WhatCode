package com.whatcode.lsp

/**
 * One link a language server found in a file (`textDocument/documentLink`): the stretch of text it is on, and where it
 * leads. [target] is an address, or null when the server only says where it leads once it is asked for the one tapped
 * (see [LspClient.resolveDocumentLink]); [raw] is the object as it was sent, which that request has to hand back.
 * [tooltip] is a few words the server gives with it, such as "Follow link".
 */
class DocLink(
    val startLine: Int,
    val startChar: Int,
    val endLine: Int,
    val endChar: Int,
    val target: String?,
    val tooltip: String? = null,
    val raw: Map<String, Any?>? = null,
) {
    /** The client that sent it, so the same server is asked where it leads. */
    @Volatile var owner: LspClient? = null
}

/** A link with its place in the text as it is now: from [start] up to, not including, [end]. */
class PlacedLink(val start: Int, val end: Int, val link: DocLink) {
    fun moved(by: Int) = PlacedLink(start + by, end + by, link)
}

/**
 * The links a language server finds in the text (an `import` path, a `src` or `href`, an address in a comment): turns
 * the places the server gives into offsets in the text on screen, keeps them where they belong while the text is typed
 * in, finds the one under a tap, and says what a link leads to. Plain logic like [CodeLenses] and [FoldingRanges], so
 * it is unit tested without Android.
 */
object DocumentLinks {

    /** The most links read from one answer; a server that sends more than this is read as far as this. */
    const val MAX_READ = 2_000

    /** A link longer than this many characters is left out: it is a mistake of the server, and would cover the screen. */
    const val MAX_SPAN = 2_000

    /** How long after the typing stops the server is asked again, so that typing asks nothing. */
    const val AFTER_TYPING_MS = 900L

    /** How long after a file opens, or a server becomes ready, the server is asked. */
    const val FIRST_MS = 450L

    /** A file longer than this many characters gets no links: asking about all of a big file costs time and battery. */
    const val MAX_CHARS = 200_000

    /**
     * The links of [links] in [text], in text order. A link that is empty, backwards or too long is left out, and of two
     * that overlap the first is kept (a tap has to mean one thing). Places past the end of a line or of the text are put
     * at its end, as the protocol says.
     */
    fun place(links: List<DocLink>, text: CharSequence): List<PlacedLink> {
        if (links.isEmpty() || text.isEmpty()) return emptyList()
        val starts = Lsp.lineStarts(text)
        val placed = ArrayList<PlacedLink>(minOf(links.size, MAX_READ))
        for (l in links.take(MAX_READ)) {
            val a = Lsp.offsetIn(text, starts, l.startLine, l.startChar)
            val b = Lsp.offsetIn(text, starts, l.endLine, l.endChar)
            if (b <= a || b - a > MAX_SPAN) continue
            placed.add(PlacedLink(a, b, l))
        }
        placed.sortBy { it.start }
        val out = ArrayList<PlacedLink>(placed.size)
        var last = -1
        for (p in placed) {
            if (p.start < last) continue
            out.add(p)
            last = p.end
        }
        return out
    }

    /**
     * The links after the text changed: [removed] characters at [at] became [added]. A link after the change moves with
     * the text, one before it stays, and one the change touches goes, because the server will say again what is there.
     * Typing right after the last letter of a link, or right before the first, does not touch it.
     */
    fun shift(links: List<PlacedLink>, at: Int, removed: Int, added: Int): List<PlacedLink> {
        if (links.isEmpty()) return links
        val cutEnd = at + removed
        val delta = added - removed
        val out = ArrayList<PlacedLink>(links.size)
        for (p in links) {
            when {
                p.end <= at -> out.add(p)
                p.start >= cutEnd -> out.add(if (delta == 0) p else p.moved(delta))
            }
        }
        return out
    }

    /**
     * The link that covers [offset] (the place of a tap), or null. Only text that is on the link counts, so a tap just
     * beside it still puts the cursor there as it always does.
     */
    fun at(links: List<PlacedLink>, offset: Int): PlacedLink? {
        if (links.isEmpty()) return null
        var lo = 0
        var hi = links.size - 1
        // The links are in text order and do not overlap: find the last one that starts at or before the tap.
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (links[mid].start <= offset) lo = mid else hi = mid - 1
        }
        return links[lo].takeIf { offset >= it.start && offset < it.end }
    }

    // ------------------------------------------------------------------ where a link leads

    /** What a link leads to, as far as the app can follow it. */
    sealed class Target {
        /** A file to open, with the place in it (line and character, from 0) when the address says one. */
        class File(val uri: String, val line: Int, val character: Int) : Target()

        /** A page, or a mail address, for the browser or another app to open. */
        class Web(val url: String) : Target()

        /** Anything else (a `command:` address, say): it can be copied, not opened. */
        class Other(val text: String) : Target()

        /** The server has not said where it leads. */
        object None : Target()
    }

    /** Where [link] leads. */
    fun targetOf(link: DocLink): Target {
        val target = link.target?.trim().orEmpty()
        if (target.isEmpty()) return Target.None
        if (target.startsWith("file://")) {
            val hash = target.indexOf('#')
            val place = if (hash >= 0) placeIn(target.substring(hash + 1)) else null
            val uri = (if (hash >= 0) target.substring(0, hash) else target).substringBefore('?')
            return Target.File(uri, place?.first ?: 0, place?.second ?: 0)
        }
        val lower = target.lowercase()
        // The scheme is written in small letters, as the system looks for an app by it.
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:")) {
            val scheme = target.substringBefore(':')
            return Target.Web(scheme.lowercase() + target.substring(scheme.length))
        }
        return Target.Other(target)
    }

    /**
     * The line and character (from 0) that the part of an address after `#` names: `L12`, `L12,5`, `L12:5`, `L12C5`, `12` or
     * `12,5`, where the numbers count from 1, as editors write them. Null for anything else.
     */
    fun placeIn(fragment: String): Pair<Int, Int>? {
        val m = PLACE.matchEntire(fragment.trim()) ?: return null
        val line = m.groupValues[1].toIntOrNull() ?: return null
        val column = m.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull()
        return maxOf(0, line - 1) to maxOf(0, (column ?: 1) - 1)
    }

    private val PLACE = Regex("L?(\\d{1,9})(?:(?:[,:]C?|C)(\\d{1,9}))?", RegexOption.IGNORE_CASE)

    /** The words for the heading of the card of [target]. */
    fun heading(target: Target): String = when (target) {
        is Target.File -> "File"
        is Target.Web -> "Web link"
        is Target.Other -> "Link"
        Target.None -> "Link"
    }

    /**
     * What the card shows of where a link leads: the path of a file (with its line when the address has one), or the
     * address itself. [unknown] says what to show when the server has not said.
     */
    fun shown(target: Target, unknown: String): String = when (target) {
        is Target.File -> (Lsp.pathOf(target.uri) ?: target.uri) + if (target.line > 0 || target.character > 0) ":${target.line + 1}" else ""
        is Target.Web -> target.url
        is Target.Other -> target.text
        Target.None -> unknown
    }

    /** What is copied for [target]: the path of a file, or the address; the empty text when there is none. */
    fun copied(target: Target): String = when (target) {
        is Target.File -> Lsp.pathOf(target.uri) ?: target.uri
        is Target.Web -> target.url
        is Target.Other -> target.text
        Target.None -> ""
    }

    /** True when a tap on the link can go somewhere: a file or a page. */
    fun opens(target: Target): Boolean = target is Target.File || target is Target.Web
}
