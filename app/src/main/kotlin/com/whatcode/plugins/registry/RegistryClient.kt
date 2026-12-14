package com.whatcode.plugins.registry

import java.io.IOException
import java.util.TreeSet

/** Where the files of a registry are read from; [path] is relative to the registry, like `entries/0001.json`. */
fun interface RegistrySource {
    /** The file's bytes. Throws [IOException] with words for the person, also when the file is longer than [maxBytes]. */
    fun get(path: String, maxBytes: Int): ByteArray
}

/**
 * Searches a plugin registry while reading as little of it as it can, which matters on a slow connection: the top-level
 * index (always), then only the search files of the words that were typed, then only the files of entries that hold
 * what they found, and the versions of one plugin when it is opened. Anything read is kept for a while in memory, so
 * a second search or a look at another plugin asks for less. Calls block, so never make one on the screen's thread.
 * No Android here (unit tested).
 */
class RegistryClient(private val source: RegistrySource, private val now: () -> Long = System::currentTimeMillis) {

    private var index: RegistryIndex? = null
    private var indexAt = 0L
    private val wordFiles = LruCache<Map<String, List<String>>>()
    private val entryFiles = LruCache<List<RegistryEntry>>()

    private class LruCache<T>(private val capacity: Int = 24) : LinkedHashMap<String, T>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, T>?): Boolean = size > capacity
    }

    /** Forgets everything that was read, so that the next call asks again. */
    @Synchronized
    fun forget() {
        index = null
        wordFiles.clear()
        entryFiles.clear()
    }

    @Synchronized
    private fun index(): RegistryIndex {
        val have = index
        if (have != null && now() - indexAt < INDEX_LIFETIME_MS) return have
        forget()
        val read = RegistryFiles.index(String(fetch("index.json"), Charsets.UTF_8))
        index = read
        indexAt = now()
        return read
    }

    private fun fetch(path: String): ByteArray = try {
        source.get(path, RegistryFiles.MAX_FILE_BYTES)
    } catch (e: RegistryException) {
        throw e
    } catch (e: IOException) {
        throw RegistryException("The plugin list could not be read. ${e.message.orEmpty()}".trim())
    }

    /** The first plugins of the list in the order of their names, for browsing without typing anything. */
    @Synchronized
    fun browse(): RegistryResults {
        val idx = index()
        val first = idx.entryFiles.firstOrNull() ?: return RegistryResults(emptyList(), false, idx.permissionTitles)
        val sorted = entries(first.file).sortedWith(compareBy({ it.name.lowercase() }, { it.id }))
        return RegistryResults(sorted.take(RESULT_LIMIT), sorted.size > RESULT_LIMIT || idx.entryFiles.size > 1, idx.permissionTitles)
    }

    /**
     * The plugins that have every word of [query] in their id, name, description, author, tags or repository, where a
     * word typed so far matches the start of a word of the plugin. Words under two characters are not searched for.
     */
    @Synchronized
    fun search(query: String): RegistryResults {
        val words = RegistryText.tokenize(query).distinct().take(MAX_WORDS)
        if (words.isEmpty()) return RegistryResults.EMPTY
        val idx = index()

        var ids: Set<String>? = null
        for (word in words) {
            val found = idsFor(idx, word)
            ids = if (ids == null) found else ids.intersect(found)
            if (ids.isEmpty()) return RegistryResults(emptyList(), false, idx.permissionTitles)
        }
        // The ids are in the order of their entry files, so the first ones need the fewest files.
        val candidates = ids.orEmpty().sorted()
        var truncated = candidates.size > MAX_CANDIDATES

        val byFile = LinkedHashMap<String, MutableList<String>>()
        for (id in candidates.take(MAX_CANDIDATES)) {
            val file = idx.fileFor(id) ?: continue
            byFile.getOrPut(file.file) { ArrayList() }.add(id)
        }
        if (byFile.size > MAX_ENTRY_FILES_READ) truncated = true
        val found = ArrayList<RegistryEntry>()
        for ((file, wanted) in byFile.entries.take(MAX_ENTRY_FILES_READ)) {
            val here = entries(file).associateBy { it.id }
            wanted.mapNotNullTo(found) { here[it] }
        }

        val ranked = found.sortedWith(compareByDescending<RegistryEntry> { score(it, words) }.thenBy { it.name.lowercase() }.thenBy { it.id })
        return RegistryResults(ranked.take(RESULT_LIMIT), truncated || ranked.size > RESULT_LIMIT, idx.permissionTitles)
    }

    /** The versions of [entry], newest first. */
    @Synchronized
    fun versions(entry: RegistryEntry): List<RegistryVersion> {
        val idx = index()
        return RegistryFiles.versions(String(fetch("${idx.versionsFolder}${entry.id}.json"), Charsets.UTF_8), entry.id)
    }

    /** The ids in the plugins that have a word starting with [word]. */
    private fun idsFor(idx: RegistryIndex, word: String): Set<String> {
        val prefix = RegistryText.prefixOf(word)
        val found = TreeSet<String>()
        for (path in idx.searchFiles[prefix].orEmpty()) {
            val rows = wordFiles.getOrPut(path) { RegistryFiles.words(String(fetch(path), Charsets.UTF_8), prefix) }
            for ((token, ids) in rows) if (token.startsWith(word)) found.addAll(ids)
        }
        return found
    }

    private fun entries(path: String): List<RegistryEntry> =
        entryFiles.getOrPut(path) { RegistryFiles.entries(String(fetch(path), Charsets.UTF_8)) }

    /** A word counts most in the name, then in the tags, then anywhere else. */
    private fun score(entry: RegistryEntry, words: List<String>): Int {
        val name = RegistryText.tokenize(entry.name)
        val tags = entry.tags.flatMap { RegistryText.tokenize(it) }
        return words.sumOf { w -> if (name.any { it.startsWith(w) }) 3 else if (tags.any { it.startsWith(w) }) 2 else 1 }
    }

    companion object {
        const val RESULT_LIMIT = 30
        private const val MAX_WORDS = 5
        private const val MAX_CANDIDATES = 60
        private const val MAX_ENTRY_FILES_READ = 8
        private const val INDEX_LIFETIME_MS = 10 * 60_000L
    }
}
