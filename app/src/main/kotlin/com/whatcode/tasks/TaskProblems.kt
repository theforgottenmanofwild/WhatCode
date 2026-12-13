package com.whatcode.tasks

import com.whatcode.lsp.Lsp
import com.whatcode.lsp.Problems

/**
 * The problems that tasks reported, for the list of problems. Each task's are kept under its own name, so running it
 * again replaces them. Safe to use from any thread. No Android here (unit tested).
 */
class TaskProblemList {

    private val byTask = LinkedHashMap<String, LinkedHashSet<Pair<String, Found>>>()

    @Synchronized
    fun clear(task: String) {
        byTask.remove(task)
    }

    /** Adds [found], read from a task that ran in [dir]. The same problem said again is kept once. */
    @Synchronized
    fun add(task: String, dir: String, found: Found) {
        if (byTask.values.sumOf { it.size } >= MAX) return
        byTask.getOrPut(task) { LinkedHashSet() }.add(resolve(dir, found.path) to found)
    }

    @Synchronized
    fun count(task: String): Int = byTask[task]?.size ?: 0

    /** Every problem as the list shows them: by file, the worst first, then by place. */
    @Synchronized
    fun listed(): List<Problems.Listed> = byTask.flatMap { (task, set) ->
        set.map { (path, f) ->
            Problems.Listed(Lsp.fileUri(path), maxOf(0, f.line - 1), maxOf(0, f.column - 1), f.severity, f.message, task)
        }
    }.sortedWith(compareBy({ it.uri }, { it.severity }, { it.line }, { it.character }))

    companion object {
        const val MAX = 500

        /** The one of the app: a task goes on when the screen that started it is closed. */
        val shared = TaskProblemList()

        /** [path] as a whole path: one that is not is taken from [dir]. `.` and `..` are worked out. */
        fun resolve(dir: String, path: String): String {
            val whole = if (path.startsWith("/")) path else "$dir/$path"
            val parts = ArrayList<String>()
            for (part in whole.split('/')) {
                when (part) {
                    "", "." -> Unit
                    ".." -> { if (parts.isNotEmpty()) parts.removeAt(parts.size - 1) }
                    else -> parts.add(part)
                }
            }
            return parts.joinToString("/", prefix = "/")
        }
    }
}
