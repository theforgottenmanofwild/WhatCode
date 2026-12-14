package com.whatcode.plugins.registry

import com.whatcode.lsp.Json
import com.whatcode.plugins.PluginManifestFile
import com.whatcode.plugins.web.PluginLinks
import java.io.IOException

/** What is wrong with a registry or one of its files, in words for the person. */
class RegistryException(message: String) : IOException(message)

/**
 * Reads the files of a plugin registry: the top-level index, the files of entries, the files of search words and the
 * files of versions. They come from outside, so a file that does not fit is an error with words, a plugin that does not
 * fit is left out, text is cleaned, and every number and list is capped. A format number higher than this app knows
 * says that WhatCode must be updated, so that a registry can change its files without breaking older apps.
 * No Android here (unit tested).
 */
object RegistryFiles {

    /** The format of the files this app reads. */
    const val FORMAT = 1L

    /** The most a registry file may hold; the registry's own limit is lower (config.json there). */
    const val MAX_FILE_BYTES = 512 * 1024

    private const val MAX_ENTRY_FILES = 5_000
    private const val MAX_PREFIXES = 20_000
    private const val MAX_FILES_PER_PREFIX = 100
    private const val MAX_PLUGINS_PER_FILE = 1_000
    private const val MAX_ROWS = 20_000
    private const val MAX_IDS_PER_ROW = 5_000
    private const val MAX_VERSIONS = 300
    private const val MAX_PERMISSIONS = 40
    private const val MAX_TAGS = 10
    private const val MAX_SCOPE = 20

    private val FILE = Regex("""[A-Za-z0-9][A-Za-z0-9._-]{0,80}\.json""")
    private val FOLDER = Regex("""[a-z]{1,20}/""")

    private fun fail(message: String): Nothing = throw RegistryException(message)

    private fun root(text: String, what: String): Map<*, *> {
        val parsed = try {
            Json.parse(text.removePrefix("\uFEFF"))
        } catch (e: Json.ParseException) {
            fail("$what is not valid JSON.")
        }
        val map = parsed as? Map<*, *> ?: fail("$what is not a plugin list file.")
        when (val format = map["format"]) {
            FORMAT -> Unit
            is Long -> if (format > FORMAT) fail("This plugin list is newer than this version of WhatCode understands. Update WhatCode to search it.") else fail("$what is not a plugin list file.")
            else -> fail("$what is not a plugin list file.")
        }
        return map
    }

    private fun list(v: Any?): List<*> = v as? List<*> ?: emptyList<Any?>()

    private fun text(v: Any?, max: Int): String = (v as? String)?.let { RegistryText.clean(it, max) }.orEmpty()

    /** A path of a file inside [folder] (`entries/` for instance), or null for anything else. */
    private fun file(v: Any?, folder: String): String? {
        val path = v as? String ?: return null
        if (!path.startsWith(folder) || !FILE.matches(path.removePrefix(folder)) || path.contains("..")) return null
        return path
    }

    /** The top-level file. */
    fun index(text: String): RegistryIndex {
        val map = root(text, "The plugin list")
        val count = ((map["count"] as? Long) ?: 0L).coerceIn(0L, 10_000_000L).toInt()

        val files = list(map["entries"]).take(MAX_ENTRY_FILES + 1).map { f ->
            val m = f as? Map<*, *> ?: fail("The plugin list is not readable.")
            val path = file(m["file"], "entries/") ?: fail("The plugin list names a file it should not.")
            val first = m["first"] as? String
            if (first == null || !PluginManifestFile.validId(first)) fail("The plugin list is not readable.")
            EntryFile(path, first, ((m["count"] as? Long) ?: 0L).coerceIn(0L, MAX_PLUGINS_PER_FILE.toLong()).toInt())
        }
        if (files.size > MAX_ENTRY_FILES) fail("The plugin list is too large for this version of WhatCode.")
        if (files.zipWithNext().any { (a, b) -> a.first >= b.first }) fail("The plugin list is not in order.")

        val search = map["search"] as? Map<*, *> ?: fail("The plugin list has no search.")
        if (search["prefixLength"] != RegistryText.PREFIX_LENGTH.toLong()) fail("Searching this list needs a newer version of WhatCode.")
        val prefixes = LinkedHashMap<String, List<String>>()
        for ((key, value) in search["prefixes"] as? Map<*, *> ?: fail("The plugin list has no search.")) {
            if (prefixes.size >= MAX_PREFIXES) fail("The plugin list is too large for this version of WhatCode.")
            val prefix = key as? String ?: continue
            if (prefix.codePointCount(0, prefix.length) != RegistryText.PREFIX_LENGTH) continue
            prefixes[prefix] = list(value).take(MAX_FILES_PER_PREFIX).mapNotNull { file(it, "search/") }
        }

        val titles = LinkedHashMap<String, String>()
        for ((key, value) in map["permissions"] as? Map<*, *> ?: emptyMap<Any?, Any?>()) {
            val name = key as? String ?: continue
            if (titles.size < MAX_PERMISSIONS * 2 && name.length <= 40) titles[name] = text(value, 60)
        }

        val folder = map["versions"] as? String
        if (folder == null || !FOLDER.matches(folder)) fail("The plugin list is not readable.")
        return RegistryIndex(count, files, prefixes, titles, folder)
    }

    /** The plugins of one file of entries; one that does not fit is left out. */
    fun entries(text: String): List<RegistryEntry> {
        val map = root(text, "A file of plugins")
        return list(map["plugins"]).take(MAX_PLUGINS_PER_FILE).mapNotNull { entry(it) }
    }

    private fun entry(v: Any?): RegistryEntry? {
        val m = v as? Map<*, *> ?: return null
        val id = m["id"] as? String ?: return null
        if (!PluginManifestFile.validId(id)) return null
        val repo = PluginLinks.repo(m["repo"] as? String ?: return null) ?: return null
        val name = text(m["name"], 60)
        if (name.isEmpty()) return null
        val permissions = list(m["permissions"]).take(MAX_PERMISSIONS).mapNotNull { p ->
            val pm = p as? Map<*, *> ?: return@mapNotNull null
            val permission = pm["name"] as? String ?: return@mapNotNull null
            if (permission.length > 40) return@mapNotNull null
            RegistryPermission(
                permission,
                list(pm["scope"]).take(MAX_SCOPE).mapNotNull { (it as? String)?.let { s -> text(s, 80) }?.ifEmpty { null } },
                strong = pm["strong"] == true,
                optional = pm["mode"] == "slack",
            )
        }
        return RegistryEntry(
            id = id,
            repo = repo,
            name = name,
            description = text(m["description"], 500),
            author = text(m["author"], 80),
            tags = list(m["tags"]).take(MAX_TAGS).mapNotNull { (it as? String)?.let { t -> text(t, 40) }?.ifEmpty { null } },
            version = text(m["version"], 40),
            tag = (m["tag"] as? String)?.takeIf { goodTag(it) },
            permissions = permissions,
            builds = m["build"] == true,
            stale = m["stale"] == true,
        )
    }

    /**
     * A file of search words: each word and the ids of the plugins it is in. A file that is not for [prefix] (it was
     * put in the wrong place) holds nothing.
     */
    fun words(text: String, prefix: String): Map<String, List<String>> {
        val map = root(text, "A file of search words")
        if (map["prefix"] != prefix) return emptyMap()
        val out = LinkedHashMap<String, List<String>>()
        for ((key, value) in map["tokens"] as? Map<*, *> ?: return emptyMap()) {
            if (out.size >= MAX_ROWS) break
            val word = key as? String ?: continue
            out[word] = list(value).take(MAX_IDS_PER_ROW).mapNotNull { (it as? String)?.takeIf { id -> PluginManifestFile.validId(id) } }
        }
        return out
    }

    /** The versions of the plugin [id], newest first. */
    fun versions(text: String, id: String): List<RegistryVersion> {
        val map = root(text, "A file of versions")
        if (map["id"] != id) fail("A file of versions is for another plugin.")
        return list(map["versions"]).take(MAX_VERSIONS).mapNotNull { v ->
            val m = v as? Map<*, *> ?: return@mapNotNull null
            val tag = (m["tag"] as? String)?.takeIf { goodTag(it) } ?: return@mapNotNull null
            RegistryVersion(
                tag,
                release = m["release"] == true,
                prerelease = m["prerelease"] == true,
                date = (m["date"] as? String)?.takeIf { DATE.matches(it) },
            )
        }
    }

    private val DATE = Regex("""\d{4}-\d{2}-\d{2}""")

    /** A tag the way the app reads them from GitHub: no spaces or control characters, no empty or dotted parts. */
    private fun goodTag(t: String): Boolean =
        t.isNotEmpty() && t.length <= 100 && t.none { it <= ' ' || it == '\u007F' } && t.split('/').none { it.isEmpty() || it == "." || it == ".." }
}
