package com.whatcode.git

/** A piece of a file with merge conflicts: plain text, or one conflict with the two sides (and the common ancestor with diff3 style). */
sealed class ConflictPart {
    class Text(val lines: List<String>) : ConflictPart()
    class Conflict(
        val ours: List<String>,
        val theirs: List<String>,
        val base: List<String>?,
        val oursLabel: String,
        val theirsLabel: String,
        /** The block exactly as it stands in the file, markers included. */
        val raw: List<String>,
    ) : ConflictPart()
}

enum class ConflictChoice { OURS, THEIRS, BOTH, BOTH_REVERSED, BASE }

/** Finds `<<<<<<<` blocks in a file and puts the chosen side in place of each. No Android here (unit tested). */
object GitConflicts {

    fun hasMarkers(text: String): Boolean = text.lineSequence().any { it.startsWith("<<<<<<< ") || it == "<<<<<<<" }

    /** The parts in order. A block that is never closed is left as plain text. */
    fun parse(text: String): List<ConflictPart> {
        val lines = text.split('\n')
        val parts = ArrayList<ConflictPart>()
        val plain = ArrayList<String>()
        var i = 0
        while (i < lines.size) {
            val l = lines[i]
            if (!l.startsWith("<<<<<<<")) {
                plain.add(l)
                i++
                continue
            }
            val ours = ArrayList<String>()
            val base = ArrayList<String>()
            val theirs = ArrayList<String>()
            var hasBase = false
            var j = i + 1
            var section = 0
            var closed = false
            var theirsLabel = ""
            while (j < lines.size) {
                val m = lines[j]
                when {
                    m.startsWith("|||||||") && section == 0 -> {
                        section = 1
                        hasBase = true
                    }
                    m.startsWith("=======") && section <= 1 -> section = 2
                    m.startsWith(">>>>>>>") && section == 2 -> {
                        theirsLabel = m.removePrefix(">>>>>>>").trim()
                        closed = true
                    }
                    section == 0 -> ours.add(m)
                    section == 1 -> base.add(m)
                    else -> theirs.add(m)
                }
                j++
                if (closed) break
            }
            if (!closed) {
                plain.addAll(lines.subList(i, lines.size))
                i = lines.size
                break
            }
            if (plain.isNotEmpty()) {
                parts.add(ConflictPart.Text(ArrayList(plain)))
                plain.clear()
            }
            parts.add(
                ConflictPart.Conflict(
                    ours, theirs, if (hasBase) base else null, l.removePrefix("<<<<<<<").trim(), theirsLabel,
                    ArrayList(lines.subList(i, j)),
                ),
            )
            i = j
        }
        if (plain.isNotEmpty()) parts.add(ConflictPart.Text(plain))
        return parts
    }

    fun conflictCount(parts: List<ConflictPart>): Int = parts.count { it is ConflictPart.Conflict }

    /** The file with the conflict numbered [index] (counting conflicts only) settled as [choice]. */
    fun resolveOne(text: String, index: Int, choice: ConflictChoice): String {
        val parts = parse(text)
        var n = 0
        val out = ArrayList<String>()
        for (p in parts) {
            when (p) {
                is ConflictPart.Text -> out.addAll(p.lines)
                is ConflictPart.Conflict -> {
                    if (n++ == index) out.addAll(chosen(p, choice)) else out.addAll(p.raw)
                }
            }
        }
        return out.joinToString("\n")
    }

    /** The file with every conflict settled as [choice]. */
    fun resolveAll(text: String, choice: ConflictChoice): String {
        val out = ArrayList<String>()
        for (p in parse(text)) {
            when (p) {
                is ConflictPart.Text -> out.addAll(p.lines)
                is ConflictPart.Conflict -> out.addAll(chosen(p, choice))
            }
        }
        return out.joinToString("\n")
    }

    private fun chosen(c: ConflictPart.Conflict, choice: ConflictChoice): List<String> = when (choice) {
        ConflictChoice.OURS -> c.ours
        ConflictChoice.THEIRS -> c.theirs
        ConflictChoice.BOTH -> c.ours + c.theirs
        ConflictChoice.BOTH_REVERSED -> c.theirs + c.ours
        ConflictChoice.BASE -> c.base ?: c.ours
    }

    /**
     * The text of a file from the diff that shows it as new (`git diff --no-index /dev/null file`), or null when the
     * diff is not of that kind (a binary file).
     */
    fun textOf(file: DiffFile): String? {
        if (file.binary) return null
        val lines = file.hunks.flatMap { it.lines }
        val text = lines.filter { it.added }.joinToString("\n") { it.text }
        if (lines.none { it.added }) return ""
        return if (lines.lastOrNull()?.note == true) text else text + "\n"
    }

    /**
     * A patch that turns the file at [path] from [old] into [new], for `git apply`. It removes every line and adds the
     * new ones, so git refuses it when the file is no longer [old] and nothing written meanwhile is lost.
     */
    fun rewritePatch(path: String, old: String, new: String): String {
        fun split(text: String): List<String> = if (text.isEmpty()) emptyList() else text.removeSuffix("\n").split('\n')
        val before = split(old)
        val after = split(new)
        fun name(prefix: String): String {
            val full = "$prefix/$path"
            if (full.none { it == '"' || it == '\\' || it < ' ' }) return full
            val quoted = StringBuilder("\"")
            for (c in full) {
                when {
                    c == '"' || c == '\\' -> quoted.append('\\').append(c)
                    c < ' ' -> quoted.append('\\').append(c.code.toString(8).padStart(3, '0'))
                    else -> quoted.append(c)
                }
            }
            return quoted.append('"').toString()
        }
        val out = StringBuilder()
        out.append("diff --git ").append(name("a")).append(' ').append(name("b")).append('\n')
        // The tab after a name tells git where it ends, which matters when it holds spaces.
        out.append("--- ").append(name("a")).append("\t\n")
        out.append("+++ ").append(name("b")).append("\t\n")
        out.append("@@ -").append(if (before.isEmpty()) "0,0" else "1,${before.size}")
        out.append(" +").append(if (after.isEmpty()) "0,0" else "1,${after.size}").append(" @@\n")
        fun body(lines: List<String>, mark: Char, text: String) {
            for (l in lines) out.append(mark).append(l).append('\n')
            if (lines.isNotEmpty() && !text.endsWith("\n")) out.append("\\ No newline at end of file\n")
        }
        body(before, '-', old)
        body(after, '+', new)
        return out.toString()
    }
}
