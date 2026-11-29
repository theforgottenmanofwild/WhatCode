package com.whatcode.git

/** One line of a hunk. [mark] is ' ' (context), '+' (added), '-' (removed) or '\\' (the "No newline at end of file" note). */
class DiffLine(val mark: Char, val text: String, val oldNo: Int, val newNo: Int) {
    val added: Boolean get() = mark == '+'
    val removed: Boolean get() = mark == '-'
    val changed: Boolean get() = mark == '+' || mark == '-'
    val note: Boolean get() = mark == '\\'
}

/** One `@@` block: where it sits in the old and the new file, and its lines. */
class DiffHunk(
    val oldStart: Int,
    val oldCount: Int,
    val newStart: Int,
    val newCount: Int,
    /** What follows the second `@@`: git's guess at the function the hunk is in. */
    val section: String,
    val lines: List<DiffLine>,
) {
    val header: String get() = "@@ -${range(oldStart, oldCount)} +${range(newStart, newCount)} @@" + if (section.isEmpty()) "" else " $section"
    val addedCount: Int get() = lines.count { it.added }
    val removedCount: Int get() = lines.count { it.removed }

    private fun range(start: Int, count: Int) = if (count == 1) "$start" else "$start,$count"
}

/** The diff of one file. */
class DiffFile(
    val oldPath: String?,
    val newPath: String?,
    /** Every line before the first hunk (`diff --git`, `index`, `---`, `+++`...), as git printed them. */
    val header: List<String>,
    val hunks: List<DiffHunk>,
    val binary: Boolean,
    val isNew: Boolean,
    val isDeleted: Boolean,
    val isRename: Boolean,
) {
    /** The name to show: where the file is now, or where it was when it is gone. */
    val path: String get() = newPath ?: oldPath ?: ""
    val added: Int get() = hunks.sumOf { it.addedCount }
    val removed: Int get() = hunks.sumOf { it.removedCount }
}

/** Reads and builds unified diffs. No Android here (unit tested). */
object GitDiff {
    private val HUNK = Regex("""^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@ ?(.*)$""")

    // ------------------------------------------------------------------ reading

    /** Every file in the output of `git diff` or `git show`. */
    fun parse(text: String): List<DiffFile> {
        val files = ArrayList<DiffFile>()
        val lines = text.split('\n')
        var i = 0
        while (i < lines.size) {
            if (!lines[i].startsWith("diff --git ") && !lines[i].startsWith("diff --cc ") && !lines[i].startsWith("diff --combined ")) {
                i++
                continue
            }
            val header = arrayListOf(lines[i])
            val first = lines[i]
            i++
            var oldPath: String? = null
            var newPath: String? = null
            var renameFrom: String? = null
            var renameTo: String? = null
            var isNew = false
            var isDeleted = false
            var binary = false
            while (i < lines.size && !lines[i].startsWith("@@") && !lines[i].startsWith("diff --")) {
                val l = lines[i]
                when {
                    l.startsWith("--- ") -> oldPath = side(l.substring(4))
                    l.startsWith("+++ ") -> newPath = side(l.substring(4))
                    l.startsWith("rename from ") -> renameFrom = unquote(l.removePrefix("rename from "))
                    l.startsWith("rename to ") -> renameTo = unquote(l.removePrefix("rename to "))
                    l.startsWith("new file mode") -> isNew = true
                    l.startsWith("deleted file mode") -> isDeleted = true
                    l.startsWith("Binary files ") || l.startsWith("GIT binary patch") -> binary = true
                }
                header.add(l)
                i++
            }
            val hunks = ArrayList<DiffHunk>()
            while (i < lines.size && lines[i].startsWith("@@")) {
                val m = HUNK.find(lines[i])
                if (m == null) {
                    i++
                    continue
                }
                val oldStart = m.groupValues[1].toInt()
                val oldCount = m.groupValues[2].ifEmpty { "1" }.toInt()
                val newStart = m.groupValues[3].toInt()
                val newCount = m.groupValues[4].ifEmpty { "1" }.toInt()
                i++
                val body = ArrayList<DiffLine>()
                var o = oldStart
                var n = newStart
                var oldLeft = oldCount
                var newLeft = newCount
                while (i < lines.size && (oldLeft > 0 || newLeft > 0 || lines[i].startsWith("\\"))) {
                    val l = lines[i]
                    if (l.startsWith("diff --")) break
                    when {
                        l.startsWith("+") -> {
                            body.add(DiffLine('+', l.substring(1), 0, n++))
                            newLeft--
                        }
                        l.startsWith("-") -> {
                            body.add(DiffLine('-', l.substring(1), o++, 0))
                            oldLeft--
                        }
                        l.startsWith("\\") -> body.add(DiffLine('\\', l.substring(1), 0, 0))
                        l.startsWith(" ") || l.isEmpty() -> {
                            // An empty line is a context line whose space an editor took away.
                            if (l.isEmpty() && i == lines.size - 1) break
                            body.add(DiffLine(' ', if (l.isEmpty()) "" else l.substring(1), o++, n++))
                            oldLeft--
                            newLeft--
                        }
                        else -> break
                    }
                    i++
                }
                hunks.add(DiffHunk(oldStart, oldCount, newStart, newCount, m.groupValues[5], body))
            }
            val fromHeader = pathsOf(first)
            val oldP = renameFrom ?: oldPath ?: if (isNew) null else fromHeader.first
            val newP = renameTo ?: newPath ?: if (isDeleted) null else fromHeader.second
            files.add(DiffFile(if (isNew) null else oldP, if (isDeleted) null else newP, header, hunks, binary, isNew, isDeleted, renameFrom != null))
        }
        return files
    }

    /** `a/dir/file` or `/dev/null` (and a possible trailing tab) as a path, or null for nothing. */
    private fun side(raw: String): String? {
        val s = unquote(raw.trimEnd('\t'))
        if (s == "/dev/null") return null
        return if (s.startsWith("a/") || s.startsWith("b/")) s.substring(2) else s
    }

    /** The two paths on a `diff --git a/x b/x` line; they are equal unless the file moved. */
    private fun pathsOf(line: String): Pair<String?, String?> {
        val rest = line.removePrefix("diff --git ").removePrefix("diff --cc ").removePrefix("diff --combined ")
        if (rest.startsWith("\"")) {
            // Quoted: "a/x y" "b/x y"
            val parts = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(rest).map { side(it.value) }.toList()
            if (parts.size >= 2) return parts[0] to parts[1]
        }
        if (!rest.startsWith("a/")) return rest to rest
        // Without a rename both halves are the same length, which settles where the space between them is.
        val half = (rest.length - 1) / 2
        if (rest.length % 2 == 1 && rest[half] == ' ' && rest.substring(2, half) == rest.substring(half + 3)) {
            return rest.substring(2, half) to rest.substring(half + 3)
        }
        val at = rest.indexOf(" b/")
        return if (at < 0) rest.removePrefix("a/") to rest.removePrefix("a/") else rest.substring(2, at) to rest.substring(at + 3)
    }

    /** Git quotes a path that has odd characters: `"a\tb"` and `"caf\303\251"`. */
    fun unquote(s: String): String {
        if (s.length < 2 || s[0] != '"' || s.last() != '"') return s
        val bytes = java.io.ByteArrayOutputStream()
        var i = 1
        val end = s.length - 1
        while (i < end) {
            val c = s[i]
            if (c != '\\' || i + 1 >= end) {
                bytes.write(c.toString().toByteArray(Charsets.UTF_8))
                i++
                continue
            }
            val n = s[i + 1]
            when {
                n in '0'..'3' && i + 3 < end && s.substring(i + 1, i + 4).all { it in '0'..'7' } -> {
                    bytes.write(s.substring(i + 1, i + 4).toInt(8))
                    i += 4
                }
                n == 't' -> { bytes.write(9); i += 2 }
                n == 'n' -> { bytes.write(10); i += 2 }
                n == 'r' -> { bytes.write(13); i += 2 }
                n == '"' -> { bytes.write('"'.code); i += 2 }
                n == '\\' -> { bytes.write('\\'.code); i += 2 }
                else -> {
                    bytes.write(n.toString().toByteArray(Charsets.UTF_8))
                    i += 2
                }
            }
        }
        return bytes.toByteArray().toString(Charsets.UTF_8)
    }

    // ------------------------------------------------------------------ building patches

    private fun headerText(file: DiffFile): String = file.header.joinToString("\n") + "\n"

    private fun hunkText(h: DiffHunk, lines: List<DiffLine>, oldCount: Int, newCount: Int): String {
        val sb = StringBuilder()
        sb.append(DiffHunk(h.oldStart, oldCount, h.newStart, newCount, h.section, lines).header).append('\n')
        for (l in lines) sb.append(l.mark).append(l.text).append('\n')
        return sb.toString()
    }

    /** A patch with one whole hunk of [file]: what `git apply` takes to stage, unstage or throw away that hunk. */
    fun patchForHunk(file: DiffFile, hunk: DiffHunk): String =
        headerText(file) + hunkText(hunk, hunk.lines, hunk.oldCount, hunk.newCount)

    /**
     * A patch with only the lines of [hunk] at the positions in [selected] (indexes into `hunk.lines`), or null when
     * none of them is a change. The changes left out stay as they are: with [reverse] false the patch goes forward
     * (`apply --cached`), so a left out removal is kept as context and a left out addition is dropped; with [reverse]
     * true (for `apply -R`) it is the other way round.
     */
    fun patchForLines(file: DiffFile, hunk: DiffHunk, selected: Set<Int>, reverse: Boolean): String? {
        if (selected.none { it in hunk.lines.indices && hunk.lines[it].changed }) return null
        val out = ArrayList<DiffLine>()
        var keptPrevious = true
        for ((index, l) in hunk.lines.withIndex()) {
            when {
                l.note -> if (keptPrevious) out.add(l)
                !l.changed -> {
                    out.add(l)
                    keptPrevious = true
                }
                index in selected -> {
                    out.add(l)
                    keptPrevious = true
                }
                // Not selected: the side that stays becomes context, the other side is dropped.
                (l.removed && !reverse) || (l.added && reverse) -> {
                    out.add(DiffLine(' ', l.text, l.oldNo, l.newNo))
                    keptPrevious = true
                }
                else -> keptPrevious = false
            }
        }
        val oldCount = out.count { it.mark == ' ' || it.mark == '-' }
        val newCount = out.count { it.mark == ' ' || it.mark == '+' }
        return headerText(file) + hunkText(hunk, out, oldCount, newCount)
    }

    // ------------------------------------------------------------------ showing

    /** Two lines side by side; a null side is empty. */
    class Pair2(val left: DiffLine?, val right: DiffLine?)

    /** The hunk as rows with the old text on the left and the new on the right. A run of removals sits next to the additions that follow it. */
    fun sideBySide(hunk: DiffHunk): List<Pair2> {
        val rows = ArrayList<Pair2>()
        val ls = hunk.lines
        var i = 0
        while (i < ls.size) {
            val l = ls[i]
            when {
                l.note -> i++
                l.mark == ' ' -> {
                    rows.add(Pair2(l, l))
                    i++
                }
                else -> {
                    val del = ArrayList<DiffLine>()
                    val add = ArrayList<DiffLine>()
                    while (i < ls.size && (ls[i].removed || ls[i].note)) {
                        if (ls[i].removed) del.add(ls[i])
                        i++
                    }
                    while (i < ls.size && (ls[i].added || ls[i].note)) {
                        if (ls[i].added) add.add(ls[i])
                        i++
                    }
                    for (k in 0 until maxOf(del.size, add.size)) rows.add(Pair2(del.getOrNull(k), add.getOrNull(k)))
                }
            }
        }
        return rows
    }

    private val TOKEN = Regex("""\s+|\w+|[^\w\s]""")

    /** The pieces of a line that a word-level diff compares. */
    private fun tokens(s: String): List<String> = TOKEN.findAll(s).map { it.value }.toList()

    /**
     * The parts of [old] and [new] that differ, as character ranges in each. Whole words are compared, so a changed
     * word is marked as a whole rather than letter by letter.
     */
    fun inlineChanges(old: String, new: String): Pair<List<IntRange>, List<IntRange>> {
        if (old == new) return emptyList<IntRange>() to emptyList()
        val a = tokens(old)
        val b = tokens(new)
        var start = 0
        while (start < a.size && start < b.size && a[start] == b[start]) start++
        var endA = a.size
        var endB = b.size
        while (endA > start && endB > start && a[endA - 1] == b[endB - 1]) {
            endA--
            endB--
        }
        val midA = a.subList(start, endA)
        val midB = b.subList(start, endB)
        val keepA = BooleanArray(midA.size)
        val keepB = BooleanArray(midB.size)
        if (midA.size * midB.size <= 40_000) {
            // The longest common run of words, by the usual table.
            val t = Array(midA.size + 1) { IntArray(midB.size + 1) }
            for (x in midA.indices.reversed()) for (y in midB.indices.reversed()) {
                t[x][y] = if (midA[x] == midB[y]) t[x + 1][y + 1] + 1 else maxOf(t[x + 1][y], t[x][y + 1])
            }
            var x = 0
            var y = 0
            while (x < midA.size && y < midB.size) {
                when {
                    midA[x] == midB[y] -> {
                        keepA[x] = true
                        keepB[y] = true
                        x++
                        y++
                    }
                    t[x + 1][y] >= t[x][y + 1] -> x++
                    else -> y++
                }
            }
        }
        fun ranges(all: List<String>, mid: List<String>, keep: BooleanArray, from: Int): List<IntRange> {
            val out = ArrayList<IntRange>()
            var pos = all.subList(0, from).sumOf { it.length }
            for ((k, tok) in mid.withIndex()) {
                if (!keep[k] && tok.isNotBlank()) {
                    val last = out.lastOrNull()
                    if (last != null && last.last + 1 == pos) out[out.size - 1] = last.first..(pos + tok.length - 1)
                    else out.add(pos until pos + tok.length)
                }
                pos += tok.length
            }
            return out
        }
        return ranges(a, midA, keepA, start) to ranges(b, midB, keepB, start)
    }

    /** For each removed or added line of [hunk] that has a partner in the other side of a change, the parts of it that differ. Keyed by index in `hunk.lines`. */
    fun inlineForHunk(hunk: DiffHunk): Map<Int, List<IntRange>> {
        val result = HashMap<Int, List<IntRange>>()
        val ls = hunk.lines
        var i = 0
        while (i < ls.size) {
            if (!ls[i].removed) {
                i++
                continue
            }
            val del = ArrayList<Int>()
            while (i < ls.size && (ls[i].removed || ls[i].note)) {
                if (ls[i].removed) del.add(i)
                i++
            }
            val add = ArrayList<Int>()
            while (i < ls.size && (ls[i].added || ls[i].note)) {
                if (ls[i].added) add.add(i)
                i++
            }
            // Only lines that really are an edit of each other are marked inside; unrelated lines would just be noise.
            for (k in 0 until minOf(del.size, add.size)) {
                val (r1, r2) = inlineChanges(ls[del[k]].text, ls[add[k]].text)
                val shared = commonShare(ls[del[k]].text, ls[add[k]].text, r1, r2)
                if (shared >= 0.4) {
                    result[del[k]] = r1
                    result[add[k]] = r2
                }
            }
        }
        return result
    }

    /** How much of the longer line (leaving out spaces) is not marked: near 0 when the two lines have little in common. */
    private fun commonShare(old: String, new: String, r1: List<IntRange>, r2: List<IntRange>): Double {
        val longest = maxOf(old.count { !it.isWhitespace() }, new.count { !it.isWhitespace() })
        if (longest == 0) return 1.0
        val marked = maxOf(r1.sumOf { it.last - it.first + 1 }, r2.sumOf { it.last - it.first + 1 })
        return 1.0 - marked.toDouble() / longest
    }
}
