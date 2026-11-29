package com.whatcode.git

import com.whatcode.editor.TextEdit

enum class MarkKind { ADDED, MODIFIED, DELETED }

/**
 * One changed place of a file compared with the last commit. Lines are counted from 0. [start] and [count] are lines of
 * the text as it is now (a deletion has none: [start] is the line that follows what was removed), [baseStart] and
 * [baseCount] the lines of the committed text. [from] and [to] are the places in the current text where the first and
 * the last of the lines begin, so the editor can draw them without counting lines again.
 */
class GitMark(
    val kind: MarkKind,
    val start: Int,
    val count: Int,
    val baseStart: Int,
    val baseCount: Int,
    val from: Int,
    val to: Int,
)

/** Finds what differs between the committed text and the one in the editor, for the gutter. No Android here. */
object GitMarkers {
    /** The most single-line additions and removals that are worked out one by one; past it the whole span is one change. */
    const val MAX_EDITS = 2000

    fun compute(base: String, current: String, maxEdits: Int = MAX_EDITS): List<GitMark> {
        val a = lines(base)
        val b = lines(current)
        var head = 0
        while (head < a.size && head < b.size && a[head] == b[head]) head++
        var tail = 0
        while (tail < a.size - head && tail < b.size - head && a[a.size - 1 - tail] == b[b.size - 1 - tail]) tail++
        val midA = a.subList(head, a.size - tail)
        val midB = b.subList(head, b.size - tail)
        if (midA.isEmpty() && midB.isEmpty()) return emptyList()

        val changes = changes(midA, midB, maxEdits)
        // Where every line of the current text begins.
        val starts = IntArray(b.size)
        var at = 0
        var n = 0
        while (n < b.size) {
            starts[n++] = at
            val next = current.indexOf('\n', at)
            if (next < 0) break
            at = next + 1
        }
        return changes.map { c ->
            val aStart = c[0] + head
            val aCount = c[1]
            val bStart = c[2] + head
            val bCount = c[3]
            val kind = if (aCount == 0) MarkKind.ADDED else if (bCount == 0) MarkKind.DELETED else MarkKind.MODIFIED
            val first = starts[bStart.coerceAtMost(b.size - 1)]
            val last = if (bCount == 0) first else starts[(bStart + bCount - 1).coerceAtMost(b.size - 1)]
            GitMark(kind, bStart, bCount, aStart, aCount, first, last)
        }
    }

    /** The mark that covers line [line] of the current text, or null. [lineCount] is the number of lines it has. */
    fun at(marks: List<GitMark>, line: Int, lineCount: Int): GitMark? = marks.firstOrNull { m ->
        if (m.count == 0) line == m.start.coerceAtMost(lineCount - 1) else line >= m.start && line < m.start + m.count
    }

    /** The committed lines a mark replaced. */
    fun baseLines(base: String, mark: GitMark): List<String> = lines(base).subList(mark.baseStart, mark.baseStart + mark.baseCount)

    /** The edit that puts the committed lines back in place of [mark], keeping the line endings the text uses. */
    fun revert(base: String, current: String, mark: GitMark): TextEdit {
        val now = current.split('\n')
        // A text of one line has no ending to go by, so the committed one decides.
        val windows = current.contains("\r\n") || ('\n' !in current && base.contains("\r\n"))
        val head = ArrayList(now.subList(0, mark.start.coerceAtMost(now.size)))
        val tail = now.subList((mark.start + mark.count).coerceAtMost(now.size), now.size)
        val old = baseLines(base, mark)
        val back = old.mapIndexed { i, l -> if (windows && (i < old.size - 1 || tail.isNotEmpty())) l + "\r" else l }
        // A line that was the last one and now has lines after it needs its ending.
        if (windows && back.isNotEmpty() && head.isNotEmpty() && !head.last().endsWith("\r")) head[head.size - 1] = head.last() + "\r"
        val result = (head + back + tail).joinToString("\n")
        var p = 0
        while (p < current.length && p < result.length && current[p] == result[p]) p++
        var s = 0
        while (s < current.length - p && s < result.length - p && current[current.length - 1 - s] == result[result.length - 1 - s]) s++
        return TextEdit(p, current.length - s, result.substring(p, result.length - s), p)
    }

    /** The lines of a text without their endings; a text that ends with a newline has an empty last line. */
    private fun lines(text: String): List<String> = text.split('\n').map { it.removeSuffix("\r") }

    /** The changed spans between two lists, each as `[aStart, aCount, bStart, bCount]`, found with Myers' algorithm. */
    private fun changes(a: List<String>, b: List<String>, maxEdits: Int): List<IntArray> {
        val n = a.size
        val m = b.size
        val whole = listOf(intArrayOf(0, n, 0, m))
        if (n == 0 || m == 0) return whole
        val max = minOf(n + m, maxEdits)
        val offset = max + 1
        val v = IntArray(2 * max + 3)
        // What the furthest reaching paths looked like before each round, to walk back along the one that arrives.
        val trace = ArrayList<IntArray>()
        var found = -1
        var d = 0
        while (d <= max && found < 0) {
            trace.add(v.copyOfRange(offset - d - 1, offset + d + 2))
            var k = -d
            while (k <= d) {
                var x = if (k == -d || (k != d && v[offset + k - 1] < v[offset + k + 1])) v[offset + k + 1] else v[offset + k - 1] + 1
                var y = x - k
                while (x < n && y < m && a[x] == b[y]) {
                    x++
                    y++
                }
                v[offset + k] = x
                if (x >= n && y >= m) {
                    found = d
                    break
                }
                k += 2
            }
            d++
        }
        if (found < 0) return whole

        val removed = BooleanArray(n)
        val added = BooleanArray(m)
        var x = n
        var y = m
        for (round in found downTo 1) {
            val s = trace[round]
            fun get(k: Int) = s[k + round + 1]
            val k = x - y
            val prevK = if (k == -round || (k != round && get(k - 1) < get(k + 1))) k + 1 else k - 1
            val prevX = get(prevK)
            val prevY = prevX - prevK
            if (prevK == k + 1) added[prevY] = true else removed[prevX] = true
            x = prevX
            y = prevY
        }

        val out = ArrayList<IntArray>()
        var i = 0
        var j = 0
        while (i < n || j < m) {
            if ((i < n && removed[i]) || (j < m && added[j])) {
                val i0 = i
                val j0 = j
                while ((i < n && removed[i]) || (j < m && added[j])) {
                    if (i < n && removed[i]) i++ else j++
                }
                out.add(intArrayOf(i0, i - i0, j0, j - j0))
            } else {
                i++
                j++
            }
        }
        return out
    }
}
