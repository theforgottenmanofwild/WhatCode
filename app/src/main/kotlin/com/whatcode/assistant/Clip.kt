package com.whatcode.assistant

/** Cutting text down to what may be sent. No Android here (unit tested). */
object Clip {

    /** [text] after the cut; [dropped] is how many characters were left out at its end. */
    class Clipped(val text: String, val dropped: Int)

    /** A diff after the cut: [left] are the files that were left out whole, [dropped] the characters cut off the end of one that was cut. */
    class DiffClip(val text: String, val left: List<String>, val dropped: Int)

    private const val HEADER = "diff --git "

    /** The start of [text], at most [max] characters, ending at the end of a line when that loses less than half of it. */
    fun head(text: String, max: Int): Clipped {
        if (text.length <= max) return Clipped(text, 0)
        var end = max.coerceAtLeast(0)
        if (end > 0 && text[end - 1].isHighSurrogate()) end--
        val lineEnd = if (end == 0) -1 else text.lastIndexOf('\n', end - 1)
        val cut = if (lineEnd >= end / 2) lineEnd else end
        return Clipped(text.substring(0, cut), text.length - cut)
    }

    /**
     * The files of [diff] that fit in [max] characters, the smallest first so that one huge file (a lock file) does not
     * take the room of all the others; they are kept in their own order. When not even the smallest fits, the start of
     * the first file is kept.
     */
    fun diff(diff: String, max: Int): DiffClip {
        if (diff.length <= max) return DiffClip(diff, emptyList(), 0)
        val starts = ArrayList<Int>()
        if (diff.startsWith(HEADER)) starts.add(0)
        var at = diff.indexOf("\n$HEADER")
        while (at >= 0) {
            starts.add(at + 1)
            at = diff.indexOf("\n$HEADER", at + 1)
        }
        if (starts.isEmpty()) return head(diff, max).let { DiffClip(it.text, emptyList(), it.dropped) }
        val sections = starts.mapIndexed { i, s -> diff.substring(s, starts.getOrElse(i + 1) { diff.length }) }
        val keep = HashSet<Int>()
        var total = 0
        for (i in sections.indices.sortedBy { sections[it].length }) {
            if (total + sections[i].length > max) break
            keep.add(i)
            total += sections[i].length
        }
        if (keep.isEmpty()) {
            val first = head(sections[0], max)
            return DiffClip(first.text, sections.indices.drop(1).map { nameOf(sections[it]) }, first.dropped)
        }
        val text = sections.filterIndexed { i, _ -> i in keep }.joinToString("")
        return DiffClip(text, sections.indices.filter { it !in keep }.map { nameOf(sections[it]) }, 0)
    }

    /** The file a section of a diff is about. */
    private fun nameOf(section: String): String {
        val header = section.substringBefore('\n').removePrefix(HEADER)
        return header.substringAfterLast(" b/", header)
    }
}
