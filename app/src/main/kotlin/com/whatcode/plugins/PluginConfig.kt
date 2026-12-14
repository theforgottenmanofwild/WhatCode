package com.whatcode.plugins

import com.whatcode.plugins.data.PluginData

/**
 * The settings of one plugin as they are now: what it declares, with what was saved for each. A saved value that the
 * plugin no longer accepts (after an update, or from a backup) reads as the default. The plugin's `whatcode.config`
 * calls and its settings page both go through here. No Android here (unit tested).
 */
class PluginConfig(private val manifest: PluginManifest, private val data: PluginData) {

    val declared: List<PluginSettingDecl> get() = manifest.settings

    /** The value of the setting [key], or null when the plugin declares none of that name. */
    fun value(key: String): Any? {
        val decl = manifest.setting(key) ?: return null
        return decl.check(data.savedSetting(key)) ?: decl.default
    }

    fun all(): Map<String, Any> = declared.associate { it.key to (value(it.key) ?: it.default) }

    /** Saves [raw] for [key]. Returns why it was refused, or null when it is kept. */
    fun set(key: String, raw: Any?): String? {
        val decl = manifest.setting(key) ?: return "plugin.json declares no setting called \"${key.take(40)}\"."
        val value = decl.check(raw) ?: return "That is not a value \"${decl.key}\" can hold."
        return if (data.saveSetting(key, value)) null else "The setting could not be saved."
    }

    fun reset() = data.clearSettings()
}
