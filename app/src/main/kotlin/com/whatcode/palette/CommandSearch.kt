package com.whatcode.palette

import com.whatcode.settings.ValueStore

/** The commands run from the palette, the last one first. State, not a setting: it is not part of an export. */
class RecentCommands(private val store: ValueStore) {

    fun ids(): List<String> = (store.get(KEY) as? String).orEmpty().split('\n').filter { it.isNotEmpty() }

    fun record(id: String) {
        store.put(KEY, (listOf(id) + ids().filter { it != id }).take(MAX).joinToString("\n"))
    }

    companion object {
        private const val KEY = "recent"
        const val MAX = 20
    }
}

/** What the palette lists for a query. No Android here (unit tested). */
object CommandSearch {

    /** Enough to put a recent command ahead of one that fits about as well, not ahead of a clearly better one. */
    private const val RECENT_BOOST = 3

    /**
     * With nothing typed: the recent commands (ids in [recent], last first), then the rest as they are. With a query:
     * the ones that fit, the best first, a recent one a little ahead, and of two equals the shorter title.
     */
    fun find(commands: List<Command>, query: String, recent: List<String>): List<Command> {
        val rank = recent.withIndex().associate { (i, id) -> id to i }
        if (query.isBlank()) {
            val (used, rest) = commands.partition { it.id in rank }
            return used.sortedBy { rank.getValue(it.id) } + rest
        }
        return commands
            .mapNotNull { c -> FuzzyMatch.score(query, c.title)?.let { s -> c to s + if (c.id in rank) RECENT_BOOST else 0 } }
            .sortedWith(
                compareByDescending<Pair<Command, Int>> { it.second }
                    .thenBy { rank[it.first.id] ?: Int.MAX_VALUE }
                    .thenBy { it.first.title.length },
            )
            .map { it.first }
    }
}
