package com.whatcode.plugins.api

import com.whatcode.settings.SettingsBackup

/** The app's saved settings, by the file they are in. Called from a plugin's thread. */
interface AppSettingsStore {
    fun read(file: String): Map<String, Any?>

    /** Saves a Boolean, an Int or a String; null removes the value, which puts the setting back to its default. */
    fun write(file: String, key: String, value: Any?)
}

/**
 * The calls of `whatcode.settings`. They reach what a settings backup holds and nothing else (so no password, token or
 * key), and a value is held to the same check as one that comes from a backup. The permission is checked by the caller.
 * No Android here (unit tested).
 */
object AppSettingsCalls {

    fun permission(method: String): String? = when (method) {
        "settings.list", "settings.get" -> "settings.read"
        "settings.set" -> "settings.write"
        else -> null
    }

    fun run(method: String, args: Any?, store: AppSettingsStore, allowed: (String) -> Boolean = { true }): ApiResult {
        if (method == "settings.list") return ApiResult.Ok(list(store, allowed))
        val map = args as? Map<*, *> ?: emptyMap<Any, Any?>()
        val section = (map["section"] as? String)?.let { SettingsBackup.section(it) }
            ?: return ApiResult.invalid("There is no settings section of that name.")
        if (!allowed(section.file)) {
            return ApiResult.denied(permission(method).orEmpty(), "The plugin did not ask for the settings section \"${section.file}\".")
        }
        val key = map["key"] as? String
        val kind = key?.let { section.kindOf(it) }
        if (key == null || kind == null) return ApiResult.invalid("That section has no setting of that name.")
        val saved = store.read(section.file)[key]
        if (method == "settings.get") return ApiResult.Ok(saved?.let { kind.fromPref(it) })
        if ("value" !in map) return ApiResult.invalid("There is no value to set. Pass null to go back to the default.")
        val raw = map["value"]
        val value = if (raw == null) null else kind.fromFile(raw) ?: return ApiResult.invalid("That is not a value this setting can hold.")
        if (saved != value) store.write(section.file, key, value)
        return ApiResult.Ok()
    }

    /** What is saved, by section and key. A setting that is not listed is at its default. */
    private fun list(store: AppSettingsStore, allowed: (String) -> Boolean): Map<String, Map<String, Any>> = SettingsBackup.SECTIONS.filter { allowed(it.file) }.associate { section ->
        val values = LinkedHashMap<String, Any>()
        for ((key, value) in store.read(section.file).entries.sortedBy { it.key }) {
            section.kindOf(key)?.fromPref(value)?.let { values[key] = it }
        }
        section.file to values
    }
}
