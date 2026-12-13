package com.whatcode.debug

/** The breakpoints of every file, by its path; lines count from 1. No Android here (unit tested). */
class Breakpoints {

    private val files = LinkedHashMap<String, List<Int>>()

    @Synchronized
    fun lines(path: String): List<Int> = files[path].orEmpty()

    @Synchronized
    fun all(): Map<String, List<Int>> = LinkedHashMap(files)

    @Synchronized
    fun set(path: String, lines: List<Int>) {
        val clean = lines.filter { it > 0 }.distinct().sorted()
        if (clean.isEmpty()) files.remove(path) else files[path] = clean
    }

    /** Adds the breakpoint at [line], or takes it away. */
    @Synchronized
    fun toggle(path: String, line: Int) {
        val now = lines(path)
        set(path, if (line in now) now - line else now + line)
    }

    @Synchronized
    fun write(): String = files.entries.joinToString("\n") { it.key + "\t" + it.value.joinToString(",") }

    companion object {
        fun read(text: String): Breakpoints {
            val out = Breakpoints()
            for (row in text.split('\n')) {
                val tab = row.lastIndexOf('\t')
                if (tab > 0) out.set(row.substring(0, tab), row.substring(tab + 1).split(',').mapNotNull { it.toIntOrNull() })
            }
            return out
        }

        /**
         * Where the breakpoints are after an edit that began on [line], took out [removed] line breaks and put in
         * [added]. [atStart] says it began at the first column, so new lines there push that line's breakpoint down.
         */
        fun shift(lines: List<Int>, line: Int, removed: Int, added: Int, atStart: Boolean): List<Int> {
            if (removed == 0 && added == 0) return lines
            return lines.mapNotNull {
                when {
                    it < line -> it
                    it == line -> if (atStart && removed == 0) it + added else it
                    it <= line + removed -> null
                    else -> it - removed + added
                }
            }.distinct()
        }
    }
}
