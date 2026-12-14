package com.whatcode.plugins.data

import com.whatcode.lsp.Json
import com.whatcode.plugins.PluginSettingsFile
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Everything one plugin has saved, as backups and syncing carry it: the values of its settings (as [Boolean], [Long]
 * or [String]) and its key-value storage, each value as the text of its JSON.
 */
class PluginSaved(val settings: Map<String, Any>, val data: Map<String, String>) {
    val isEmpty: Boolean get() = settings.isEmpty() && data.isEmpty()

    /** How many entries there are in all. */
    val count: Int get() = settings.size + data.size
}

/**
 * The key-value storage and the saved setting values of one plugin. The app owns them: a plugin never gets a path, only
 * the calls of the `whatcode` API, and these limits keep one plugin from filling the device or a backup. Reads and
 * writes work on memory; [flush] writes to `data.json` in the plugin's folder (all at once, so a crash leaves the old
 * file or the new one). One object is shared by everything that touches the same folder, so a screen, a backup and the
 * running plugin always see the same values. No Android here (unit tested).
 */
class PluginData private constructor(private val dir: File) {

    private val file = File(dir, FILE)
    private var loaded = false
    private var dirty = false
    private var dropped = false

    private val values = LinkedHashMap<String, Any?>()
    private val texts = HashMap<String, String>()
    private val sizes = HashMap<String, Int>()
    private var bytes = 0
    private val settings = LinkedHashMap<String, Any>()

    // ------------------------------------------------------------------ the key-value storage

    @Synchronized
    fun has(key: String): Boolean = load().let { key in values }

    /** The value of [key], or null when there is none (or the value is null; see [has]). */
    @Synchronized
    fun get(key: String): Any? = load().let { values[key] }

    /**
     * Keeps [value], which must be what the JSON reader gives (maps, lists, text, numbers, booleans, null). Returns why
     * it was refused, or null when it is kept.
     */
    @Synchronized
    fun set(key: String, value: Any?): String? {
        load()
        if (dropped) return "The plugin was removed."
        if (!validKey(key)) return "A key is from 1 to $MAX_KEY_CHARS characters, with no line breaks or other control characters."
        // The file and a backup nest a value inside two more levels, and the reader stops at a depth of its own.
        if (!shallow(value)) return "A value can nest at most $MAX_DEPTH levels deep."
        val text = Json.write(value)
        val valueBytes = text.toByteArray().size
        if (valueBytes > MAX_VALUE_BYTES) return "A value can be at most ${MAX_VALUE_BYTES / 1024} KB."
        val entry = key.toByteArray().size + valueBytes
        val had = sizes[key]
        if (had == null && values.size >= MAX_KEYS) return "A plugin can keep at most $MAX_KEYS keys."
        if (bytes - (had ?: 0) + entry > MAX_BYTES) return "A plugin can keep at most ${MAX_BYTES / 1024} KB. Delete something first."
        values[key] = value
        texts[key] = text
        bytes += entry - (had ?: 0)
        sizes[key] = entry
        dirty = true
        return null
    }

    /** True when there was something to delete. */
    @Synchronized
    fun delete(key: String): Boolean {
        load()
        if (key !in values) return false
        values.remove(key)
        texts.remove(key)
        bytes -= sizes.remove(key) ?: 0
        dirty = true
        return true
    }

    /** The keys that start with [prefix], in order. */
    @Synchronized
    fun keys(prefix: String = ""): List<String> = load().let { values.keys.filter { it.startsWith(prefix) }.sorted() }

    /** Deletes every key; returns how many there were. The saved setting values stay. */
    @Synchronized
    fun clear(): Int {
        load()
        val n = values.size
        if (n == 0) return 0
        values.clear()
        texts.clear()
        sizes.clear()
        bytes = 0
        dirty = true
        return n
    }

    @Synchronized
    fun keyCount(): Int = load().let { values.size }

    @Synchronized
    fun usedBytes(): Int = load().let { bytes }

    // ------------------------------------------------------------------ the saved setting values

    /** What was saved for the setting [key], or null. It still has to be checked against what the plugin declares. */
    @Synchronized
    fun savedSetting(key: String): Any? = load().let { settings[key] }

    @Synchronized
    fun saveSetting(key: String, value: Any): Boolean {
        load()
        if (dropped || !PluginSettingsFile.validKey(key) || !validSettingValue(value)) return false
        if (key !in settings && settings.size >= PluginSettingsFile.MAX_SETTINGS) return false
        settings[key] = if (value is Int) value.toLong() else value
        dirty = true
        return true
    }

    /** Forgets every saved setting value, so that each setting is at its default. */
    @Synchronized
    fun clearSettings() {
        load()
        if (settings.isEmpty()) return
        settings.clear()
        dirty = true
    }

    // ------------------------------------------------------------------ backups and sync

    @Synchronized
    fun snapshot(): PluginSaved = load().let { PluginSaved(LinkedHashMap(settings), LinkedHashMap(texts)) }

    /** Puts what [saved] holds in place of everything here. What does not pass the limits is left out. */
    @Synchronized
    fun replace(saved: PluginSaved) {
        load()
        if (dropped) return
        values.clear()
        texts.clear()
        sizes.clear()
        bytes = 0
        settings.clear()
        for ((k, v) in saved.settings) {
            if (PluginSettingsFile.validKey(k) && validSettingValue(v) && settings.size < PluginSettingsFile.MAX_SETTINGS) {
                settings[k] = if (v is Int) v.toLong() else v
            }
        }
        for ((k, text) in saved.data) {
            val value = try {
                Json.parse(text)
            } catch (e: Json.ParseException) {
                continue
            }
            set(k, value)
        }
        dirty = true
    }

    // ------------------------------------------------------------------ the file

    /** Writes what changed since the last time. Does nothing for data that was dropped with its plugin. */
    @Synchronized
    fun flush() {
        if (!dirty || dropped) return
        dirty = false
        try {
            if (values.isEmpty() && settings.isEmpty()) {
                file.delete()
                return
            }
            val json = Json.write(
                mapOf(
                    "format" to FORMAT,
                    "data" to values.toSortedMap(),
                    "settings" to settings.toSortedMap(),
                ),
            )
            dir.mkdirs()
            val tmp = File(dir, "$FILE.tmp")
            tmp.writeText(json)
            if (!tmp.renameTo(file)) {
                file.writeText(json)
                tmp.delete()
            }
        } catch (e: java.io.IOException) {
            // Kept in memory and tried again at the next change.
            dirty = true
        }
    }

    /** True when the folder has a file of data, or there are changes that are not written yet. */
    @Synchronized
    fun exists(): Boolean = !dropped && (file.isFile || dirty)

    /** The folder is being removed: nothing is written again, and what is in memory is forgotten. */
    @Synchronized
    private fun drop() {
        dropped = true
        dirty = false
        values.clear()
        texts.clear()
        sizes.clear()
        bytes = 0
        settings.clear()
    }

    private fun load() {
        if (loaded) return
        loaded = true
        if (!file.isFile || file.length() > MAX_FILE_BYTES) return
        val root = try {
            Json.parse(file.readText()) as? Map<*, *>
        } catch (e: Exception) {
            null
        } ?: return
        (root["settings"] as? Map<*, *>)?.forEach { (k, v) ->
            if (k is String && v != null && PluginSettingsFile.validKey(k) && validSettingValue(v) && settings.size < PluginSettingsFile.MAX_SETTINGS) {
                settings[k] = if (v is Int) v.toLong() else v
            }
        }
        (root["data"] as? Map<*, *>)?.forEach { (k, v) -> if (k is String) set(k, v) }
        // What was read is what is in the file.
        dirty = false
    }

    companion object {
        const val FILE = "data.json"
        const val FORMAT = 1L
        const val MAX_KEYS = 1_000
        const val MAX_KEY_CHARS = 128
        const val MAX_VALUE_BYTES = 64 * 1024
        const val MAX_BYTES = 256 * 1024
        const val MAX_DEPTH = 32
        private const val MAX_FILE_BYTES = 2L * MAX_BYTES + 64 * 1024

        private val open = ConcurrentHashMap<String, PluginData>()

        /** The data kept in [dir] (a plugin's folder). The same object comes back for the same folder. */
        fun of(dir: File): PluginData = open.computeIfAbsent(dir.absoluteFile.path) { PluginData(dir.absoluteFile) }

        /** [dir] is being deleted: its data object stops writing. */
        fun forget(dir: File) {
            open.remove(dir.absoluteFile.path)?.drop()
        }

        fun validKey(key: String): Boolean = key.isNotEmpty() && key.length <= MAX_KEY_CHARS && key.none { it < ' ' || it == '\u007F' }

        /** Whether [v] nests no deeper than [MAX_DEPTH] lists and maps. */
        fun shallow(v: Any?, depth: Int = 0): Boolean = when (v) {
            is Map<*, *> -> depth < MAX_DEPTH && v.values.all { shallow(it, depth + 1) }
            is List<*> -> depth < MAX_DEPTH && v.all { shallow(it, depth + 1) }
            else -> true
        }

        /** A value a saved setting can hold: a boolean, a whole number or one line of text. */
        fun validSettingValue(v: Any?): Boolean = when (v) {
            is Boolean, is Long, is Int -> true
            is String -> v.length <= PluginSettingsFile.MAX_TEXT && v.none { it < ' ' || it == '\u007F' }
            else -> false
        }
    }
}
