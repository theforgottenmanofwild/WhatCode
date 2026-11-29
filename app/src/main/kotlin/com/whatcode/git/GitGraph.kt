package com.whatcode.git

/**
 * One row of the history graph. The lanes are columns: [before] is the colour of each lane as the row starts (-1 for an
 * empty one) and [after] as it ends. The commit is a dot in lane [col]. Lanes in [incoming] run into the dot from
 * above (the commit's children), and every lane in [outgoing] leaves it downwards (towards its parents). A lane that
 * is in [before] but not in [incoming] passes by the row on a straight line.
 */
class GraphRow(
    val commit: GitCommit,
    val col: Int,
    val color: Int,
    val before: IntArray,
    val after: IntArray,
    val incoming: IntArray,
    val outgoing: IntArray,
) {
    val width: Int get() = maxOf(before.size, after.size, col + 1)
}

/** Lays commits out in lanes. [commits] must be newest first, with every child before its parents (what `log --date-order` prints). No Android here. */
object GitGraph {
    /** How many colours the lanes cycle through. */
    const val COLORS = 8

    fun layout(commits: List<GitCommit>): List<GraphRow> {
        val hashes = ArrayList<String?>()
        val colors = ArrayList<Int>()
        var nextColor = 0
        val rows = ArrayList<GraphRow>(commits.size)

        fun freeLane(): Int {
            val i = hashes.indexOf(null)
            if (i >= 0) return i
            hashes.add(null)
            colors.add(0)
            return hashes.size - 1
        }

        for (c in commits) {
            val before = IntArray(hashes.size) { if (hashes[it] == null) -1 else colors[it] }
            val incoming = hashes.indices.filter { hashes[it] == c.hash }
            val col: Int
            val color: Int
            if (incoming.isEmpty()) {
                col = freeLane()
                color = nextColor++ % COLORS
            } else {
                col = incoming[0]
                color = colors[col]
            }
            for (i in incoming) hashes[i] = null

            val outgoing = ArrayList<Int>()
            for ((n, p) in c.parents.withIndex()) {
                val existing = hashes.indexOf(p)
                when {
                    existing >= 0 -> outgoing.add(existing)
                    n == 0 -> {
                        hashes[col] = p
                        colors[col] = color
                        outgoing.add(col)
                    }
                    else -> {
                        val lane = freeLane()
                        hashes[lane] = p
                        colors[lane] = nextColor++ % COLORS
                        outgoing.add(lane)
                    }
                }
            }
            while (hashes.isNotEmpty() && hashes.last() == null) {
                hashes.removeAt(hashes.size - 1)
                colors.removeAt(colors.size - 1)
            }
            val after = IntArray(hashes.size) { if (hashes[it] == null) -1 else colors[it] }
            rows.add(GraphRow(c, col, color, before, after, incoming.toIntArray(), outgoing.toIntArray()))
        }
        return rows
    }
}
