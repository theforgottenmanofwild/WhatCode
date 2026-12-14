package com.whatcode.plugins

/** The kinds of value a plugin setting can hold. */
enum class SettingType(val key: String) {
    BOOLEAN("boolean"),

    /** A whole number from [PluginSettingDecl.min] to [PluginSettingDecl.max]. */
    NUMBER("number"),

    /** One line of text. */
    TEXT("text"),

    /** One of a short list of [PluginSettingDecl.choices]. */
    CHOICE("choice"),
    ;

    companion object {
        fun of(key: String?): SettingType? = values().firstOrNull { it.key == key }
    }
}

class SettingChoice(val value: String, val label: String)

/**
 * One setting a plugin declares. The app draws a settings page from these, so the plugin needs no screen of its own,
 * and checks every value that is saved against them. A value is a [Boolean], a [Long] or a [String], by [type].
 */
class PluginSettingDecl(
    val key: String,
    val type: SettingType,
    val title: String,
    val description: String,
    val default: Any,
    val min: Long = 0,
    val max: Long = 0,
    val maxLength: Int = 0,
    val choices: List<SettingChoice> = emptyList(),
) {
    /** [raw] as the value this setting holds, or null when it is not a value this setting can have. */
    fun check(raw: Any?): Any? = when (type) {
        SettingType.BOOLEAN -> raw as? Boolean
        SettingType.NUMBER -> when (raw) {
            is Long -> raw
            is Int -> raw.toLong()
            else -> null
        }?.takeIf { it in min..max }
        SettingType.TEXT -> (raw as? String)?.takeIf { it.length <= maxLength && it.none { c -> c < ' ' || c == '\u007F' } }
        SettingType.CHOICE -> (raw as? String)?.takeIf { v -> choices.any { it.value == v } }
    }

    /** The label of the choice [value], or the value itself. */
    fun labelOf(value: String): String = choices.firstOrNull { it.value == value }?.label ?: value
}

/** Why the `settings` list of a manifest cannot be used. */
class PluginSettingsError(message: String) : Exception(message)

/**
 * Reads the `settings` list of a manifest:
 *
 *     "settings": [
 *       { "key": "showDone", "type": "boolean", "title": "Show finished items", "default": false },
 *       { "key": "limit", "type": "number", "title": "Most items", "min": 1, "max": 500, "default": 50 },
 *       { "key": "label", "type": "text", "title": "Label", "maxLength": 40, "default": "TODO" },
 *       { "key": "sort", "type": "choice", "title": "Sort by", "options": [ "line", { "value": "age", "label": "Age" } ] }
 *     ]
 *
 * It comes from outside the app, so nothing in it is trusted: sizes are capped, a default has to be a valid value, and
 * unknown keys are left alone. No Android here (unit tested).
 */
object PluginSettingsFile {

    const val MAX_SETTINGS = 50
    const val MAX_CHOICES = 30
    const val MAX_TEXT = 500
    const val DEFAULT_TEXT = 200
    const val NUMBER_LIMIT = 1_000_000_000L

    private val KEY = Regex("""[A-Za-z][A-Za-z0-9_.-]{0,39}""")

    /** Whether [key] can name a setting. The same words are used in saved data and in backups. */
    fun validKey(key: String): Boolean = KEY.matches(key)

    fun parse(v: Any?): List<PluginSettingDecl> {
        if (v == null) return emptyList()
        val list = v as? List<*> ?: throw PluginSettingsError("\"settings\" must be a list.")
        if (list.size > MAX_SETTINGS) throw PluginSettingsError("\"settings\" has more than $MAX_SETTINGS entries.")
        val out = list.mapIndexed { i, item -> one(item, "settings[$i]") }
        out.groupBy { it.key }.entries.firstOrNull { it.value.size > 1 }?.let { throw PluginSettingsError("Two settings are called \"${it.key}\".") }
        return out
    }

    private fun one(item: Any?, where: String): PluginSettingDecl {
        val m = item as? Map<*, *> ?: throw PluginSettingsError("$where: it must be an object.")
        val key = text(m, "key", where, 40, required = true)
        if (!KEY.matches(key)) throw PluginSettingsError("$where: \"key\" must be a short name of letters, digits and . _ - that starts with a letter.")
        val type = SettingType.of(m["type"] as? String)
            ?: throw PluginSettingsError("$where: \"type\" is boolean, number, text or choice.")
        val title = plain(text(m, "title", where, 80, required = true), where, "title")
        val description = plain(text(m, "description", where, 300, required = false), where, "description")
        val rawDefault = m["default"]
        return when (type) {
            SettingType.BOOLEAN -> {
                if (rawDefault != null && rawDefault !is Boolean) throw PluginSettingsError("$where: \"default\" is true or false.")
                PluginSettingDecl(key, type, title, description, rawDefault as? Boolean ?: false)
            }
            SettingType.NUMBER -> {
                val min = bound(m, "min", where, -NUMBER_LIMIT)
                val max = bound(m, "max", where, NUMBER_LIMIT)
                if (min > max) throw PluginSettingsError("$where: \"min\" is more than \"max\".")
                val default = when (rawDefault) {
                    null -> 0L.coerceIn(min, max)
                    is Long -> rawDefault
                    else -> throw PluginSettingsError("$where: \"default\" must be a whole number.")
                }
                if (default !in min..max) throw PluginSettingsError("$where: \"default\" is not from $min to $max.")
                PluginSettingDecl(key, type, title, description, default, min = min, max = max)
            }
            SettingType.TEXT -> {
                val maxLength = when (val l = m["maxLength"]) {
                    null -> DEFAULT_TEXT
                    is Long -> if (l in 1..MAX_TEXT) l.toInt() else throw PluginSettingsError("$where: \"maxLength\" is from 1 to $MAX_TEXT.")
                    else -> throw PluginSettingsError("$where: \"maxLength\" must be a whole number.")
                }
                val default = when (rawDefault) {
                    null -> ""
                    is String -> rawDefault
                    else -> throw PluginSettingsError("$where: \"default\" must be text.")
                }
                val decl = PluginSettingDecl(key, type, title, description, default, maxLength = maxLength)
                if (decl.check(default) == null) throw PluginSettingsError("$where: \"default\" is too long or has a control character.")
                decl
            }
            SettingType.CHOICE -> {
                val choices = choices(m["options"], where)
                val default = when (rawDefault) {
                    null -> choices.first().value
                    is String -> rawDefault
                    else -> throw PluginSettingsError("$where: \"default\" must be one of the options.")
                }
                if (choices.none { it.value == default }) throw PluginSettingsError("$where: \"default\" is not one of the options.")
                PluginSettingDecl(key, type, title, description, default, choices = choices)
            }
        }
    }

    private fun choices(v: Any?, where: String): List<SettingChoice> {
        val list = v as? List<*> ?: throw PluginSettingsError("$where: \"options\" must be a list of choices.")
        if (list.isEmpty()) throw PluginSettingsError("$where: \"options\" is empty.")
        if (list.size > MAX_CHOICES) throw PluginSettingsError("$where: \"options\" has more than $MAX_CHOICES entries.")
        val out = list.mapIndexed { i, item ->
            val w = "$where.options[$i]"
            when (item) {
                is String -> option(item, item, w)
                is Map<*, *> -> option(text(item, "value", w, 60, required = true), text(item, "label", w, 80, required = false), w)
                else -> throw PluginSettingsError("$w: an option is text or an object with \"value\" and \"label\".")
            }
        }
        out.groupBy { it.value }.entries.firstOrNull { it.value.size > 1 }?.let { throw PluginSettingsError("$where: two options have the value \"${it.key.take(30)}\".") }
        return out
    }

    private fun option(value: String, label: String, where: String): SettingChoice {
        val v = value.trim()
        if (v.isEmpty() || v.length > 60) throw PluginSettingsError("$where: an option's value is from 1 to 60 characters.")
        return SettingChoice(plain(v, where, "value"), plain(label.trim().ifEmpty { v }, where, "label"))
    }

    private fun bound(m: Map<*, *>, key: String, where: String, default: Long): Long = when (val v = m[key]) {
        null -> default
        is Long -> if (v in -NUMBER_LIMIT..NUMBER_LIMIT) v else throw PluginSettingsError("$where: \"$key\" is from -$NUMBER_LIMIT to $NUMBER_LIMIT.")
        else -> throw PluginSettingsError("$where: \"$key\" must be a whole number.")
    }

    private fun text(m: Map<*, *>, key: String, where: String, max: Int, required: Boolean): String {
        val v = m[key] ?: if (required) throw PluginSettingsError("$where: \"$key\" is missing.") else return ""
        val s = (v as? String)?.trim() ?: throw PluginSettingsError("$where: \"$key\" must be text.")
        if (required && s.isEmpty()) throw PluginSettingsError("$where: \"$key\" is empty.")
        if (s.length > max) throw PluginSettingsError("$where: \"$key\" is longer than $max characters.")
        return s
    }

    /** A line of text that is shown to the person: no control characters or marks that turn text round. */
    private fun plain(s: String, where: String, key: String): String {
        if (s.any { it < ' ' || it == '\u007F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' || it == '\u200E' || it == '\u200F' }) {
            throw PluginSettingsError("$where: \"$key\" has a line break or a control character.")
        }
        return s
    }
}
