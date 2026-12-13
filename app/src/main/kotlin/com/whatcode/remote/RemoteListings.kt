package com.whatcode.remote

import com.whatcode.lsp.LspRoots
import java.util.concurrent.ConcurrentHashMap

/**
 * What the folders of a server hold, kept for a minute, so that finding the project root of a file (which asks for the
 * names in each folder above it) never waits for the network: [load] reads the folders first, on a background thread,
 * and [names] only looks at what was read. A folder that cannot be read counts as empty. No Android here (unit tested).
 */
class RemoteListings(
    private val read: (String) -> Set<String>?,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private class Entry(val names: Set<String>, val at: Long)

    private val cache = ConcurrentHashMap<String, Entry>()

    /** The names in [dir] as last read, or null when it was not read lately (or could not be). */
    fun names(dir: String): Set<String>? = cache[dir]?.takeIf { now() - it.at < KEEP_MS }?.names

    /**
     * Reads every folder from the one that holds [path] up to [stop] (the open folder) or the top, skipping the ones
     * read lately. Blocks, so it is called off the main thread. Returns how many folders it read.
     */
    fun load(path: String, stop: String?): Int {
        val end = stop?.trimEnd('/')?.ifEmpty { null }
        var dir = LspRoots.parent(path)
        var reads = 0
        var guard = 0
        while (guard++ < MAX_DEPTH) {
            if (names(dir) == null) {
                val names = try {
                    read(dir)
                } catch (_: Exception) {
                    null
                }
                cache[dir] = Entry(names ?: emptySet(), now())
                reads++
            }
            if (dir == end || dir.isEmpty() || dir == "/") break
            val up = LspRoots.parent(dir)
            if (up == dir) break
            dir = up
        }
        return reads
    }

    /** Forgets everything read (a server is tried again, or its files changed). */
    fun clear() = cache.clear()

    private companion object {
        const val KEEP_MS = 60_000L
        const val MAX_DEPTH = 64
    }
}
