package com.whatcode.plugins.data

import com.whatcode.lsp.Json
import com.whatcode.plugins.PluginSettingsFile

/**
 * What one plugin saved, as a backup or the sync file carries it: one entry of the zip for each plugin,
 *
 *     { "settings": { "limit": 50 }, "data": { "seen": [1,2,3] } }
 *
 * The file comes from outside the app, so nothing in it is trusted: keys, sizes and values are held to the same limits
 * as the storage itself, and what fails is counted and left out. No Android here (unit tested).
 */
object PluginDataFile {

    class Parsed(val saved: PluginSaved, val skipped: Int)

    fun write(saved: PluginSaved): String = buildString {
        append("{\"settings\":").append(Json.write(saved.settings.toSortedMap()))
        append(",\"data\":{")
        saved.data.keys.sorted().forEachIndexed { i, k ->
            if (i > 0) append(',')
            append(Json.write(k)).append(':').append(saved.data.getValue(k))
        }
        append("}}")
    }

    /** Null when [text] is not an entry of this kind at all. */
    fun parse(text: String): Parsed? {
        val root = try {
            Json.parse(text) as? Map<*, *>
        } catch (e: Json.ParseException) {
            null
        } ?: return null
        var skipped = 0
        val settings = LinkedHashMap<String, Any>()
        (root["settings"] as? Map<*, *>)?.forEach { (k, v) ->
            if (k is String && v != null && PluginSettingsFile.validKey(k) && PluginData.validSettingValue(v) && settings.size < PluginSettingsFile.MAX_SETTINGS) {
                settings[k] = v
            } else {
                skipped++
            }
        }
        val data = LinkedHashMap<String, String>()
        var bytes = 0
        (root["data"] as? Map<*, *>)?.forEach { (k, v) ->
            if (k !is String || !PluginData.validKey(k) || !PluginData.shallow(v) || data.size >= PluginData.MAX_KEYS) {
                skipped++
                return@forEach
            }
            val json = Json.write(v)
            val value = json.toByteArray().size
            val size = k.toByteArray().size + value
            if (value > PluginData.MAX_VALUE_BYTES || bytes + size > PluginData.MAX_BYTES) {
                skipped++
            } else {
                data[k] = json
                bytes += size
            }
        }
        return Parsed(PluginSaved(settings, data), skipped)
    }

    /**
     * What the digest of a backup counts for one plugin: the same for the same saved values, in any order, and nothing
     * for a plugin that saved nothing, so that installing one is not a change of the settings.
     */
    fun fingerprint(id: String, saved: PluginSaved): String = if (saved.isEmpty) "" else "plugin\u0000$id\u0000${write(saved)}\u0001"
}
