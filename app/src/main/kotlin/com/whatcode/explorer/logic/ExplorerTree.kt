package com.whatcode.explorer.logic

/** The rows of the tree style: each open folder is followed by what is in it, one step further in. */
object ExplorerTree {
    class Node(val entry: ExplorerSort.Entry, val depth: Int)

    /** [top] is already arranged; what [children] holds for an [expanded] folder is arranged by [arrange]. */
    fun flatten(
        top: List<ExplorerSort.Entry>,
        expanded: Set<String>,
        children: Map<String, List<ExplorerSort.Entry>>,
        arrange: (List<ExplorerSort.Entry>) -> List<ExplorerSort.Entry>,
    ): List<Node> {
        val out = ArrayList<Node>()
        fun add(entries: List<ExplorerSort.Entry>, depth: Int) {
            for (entry in entries) {
                out.add(Node(entry, depth))
                if (entry.isDir && entry.path in expanded) children[entry.path]?.let { add(arrange(it), depth + 1) }
            }
        }
        add(top, 0)
        return out
    }
}
