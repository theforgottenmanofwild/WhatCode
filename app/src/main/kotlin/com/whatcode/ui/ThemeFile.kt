package com.whatcode.ui

import com.whatcode.editor.SyntaxRole
import com.whatcode.plugins.ContributesError
import com.whatcode.plugins.ContributesFile
import com.whatcode.plugins.PluginTheme
import com.whatcode.settings.SettingsBackup

/**
 * The JSON of the themes a person adds. A theme is written as in a plugin's `contributes.themes` and checked by the
 * same reader. A file is `{ "themes": [ … ] }`; a bare list or one theme is read too. No Android (unit tested).
 */
object ThemeFile {

    const val PREFS = "themes"
    const val KEY_USER = "user"
    const val MAX_THEMES = ContributesFile.MAX_THEMES
    const val MAX_BYTES = 200_000

    /** The key a person's theme is chosen under; no built-in accent has a colon in its key. */
    fun keyOf(id: String) = "user:$id"

    class Read(val themes: List<PluginTheme>, val error: String?)

    fun read(text: String): Read {
        if (text.length > MAX_BYTES) return Read(emptyList(), "This is too big to be a theme file.")
        val root = try {
            SettingsBackup.Json.parse(text.trim())
        } catch (_: IllegalArgumentException) {
            return Read(emptyList(), "This is not valid JSON.")
        }
        val list = when {
            root is List<*> -> root
            root is Map<*, *> && root.containsKey("themes") -> root["themes"] as? List<*>
            root is Map<*, *> -> listOf(root)
            else -> null
        }
        if (list.isNullOrEmpty()) return Read(emptyList(), "There is no theme in this.")
        return try {
            Read(ContributesFile.themes(list, "themes"), null)
        } catch (e: ContributesError) {
            Read(emptyList(), e.message)
        }
    }

    private fun hex(c: Int) = Hex.format(c)

    fun toValue(t: PluginTheme): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        out["id"] = t.id
        out["name"] = t.name
        fun sides(name: String, light: Map<String, String>, dark: Map<String, String>) {
            val both = LinkedHashMap<String, Any>()
            if (light.isNotEmpty()) both["light"] = light
            if (dark.isNotEmpty()) both["dark"] = dark
            if (both.isNotEmpty()) out[name] = both
        }
        val accent = LinkedHashMap<String, String>()
        t.accentLight?.let { accent["light"] = hex(it) }
        t.accentDark?.let { accent["dark"] = hex(it) }
        if (accent.isNotEmpty()) out["accent"] = accent
        fun screen(m: Map<ThemeColor, Int>) = m.entries.associate { it.key.key to hex(it.value) }
        fun code(m: Map<SyntaxRole, Int>) = m.entries.associate { it.key.key to hex(it.value) }
        sides("colors", screen(t.colorsLight), screen(t.colorsDark))
        sides("syntax", code(t.syntaxLight), code(t.syntaxDark))
        return out
    }

    /** The text of a file, or of the JSON editor, that holds [list]. */
    fun write(list: List<PluginTheme>): String = "{\n  \"themes\": " + pretty(list.map { toValue(it) }, "  ") + "\n}\n"

    /** One theme as the JSON editor shows it. */
    fun writeOne(theme: PluginTheme): String = pretty(toValue(theme), "")

    private fun pretty(v: Any?, indent: String): String {
        val inner = "$indent  "
        return when {
            v is Map<*, *> && v.isNotEmpty() -> v.entries.joinToString(",\n", "{\n", "\n$indent}") {
                "$inner${SettingsBackup.Json.write(it.key)}: ${pretty(it.value, inner)}"
            }
            v is List<*> && v.isNotEmpty() -> v.joinToString(",\n", "[\n", "\n$indent]") { inner + pretty(it, inner) }
            else -> SettingsBackup.Json.write(v)
        }
    }

    /** How the themes are saved on the device: the JSON of their list. */
    fun encodeSaved(list: List<PluginTheme>): String = SettingsBackup.Json.write(list.map { toValue(it) })

    /** The saved or backed up themes; one that cannot be read is left out, and so is a repeated id. */
    fun fromValues(values: List<*>): List<PluginTheme> = values.mapNotNull {
        try {
            ContributesFile.themes(listOf(it), "themes").single()
        } catch (_: ContributesError) {
            null
        }
    }.distinctBy { it.id }.take(MAX_THEMES)

    fun decodeSaved(text: String?): List<PluginTheme> {
        val list = try {
            text?.let { SettingsBackup.Json.parse(it) as? List<*> }
        } catch (_: IllegalArgumentException) {
            null
        }
        return fromValues(list ?: emptyList<Any>())
    }

    class Merged(val list: List<PluginTheme>, val added: Int, val replaced: Int, val dropped: Int)

    /** [mine] with [incoming] added: one with the id of one of mine takes its place; the rest go at the end while there is room. */
    fun merge(mine: List<PluginTheme>, incoming: List<PluginTheme>): Merged {
        val out = ArrayList(mine)
        var added = 0
        var replaced = 0
        var dropped = 0
        for (t in incoming) {
            val at = out.indexOfFirst { it.id == t.id }
            when {
                at >= 0 -> { out[at] = t; replaced++ }
                out.size < MAX_THEMES -> { out.add(t); added++ }
                else -> dropped++
            }
        }
        return Merged(out, added, replaced, dropped)
    }

    /** An id made from [name] that none of [taken] has. */
    fun freeId(name: String, taken: Collection<String>): String {
        val base = name.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("")
            .trim('-').take(30).ifEmpty { "theme" }
        var id = base
        var n = 2
        while (id in taken) id = "$base-${n++}"
        return id
    }

    fun copy(t: PluginTheme, id: String = t.id, name: String = t.name) =
        PluginTheme(id, name, t.accentLight, t.accentDark, t.syntaxLight, t.syntaxDark, t.colorsLight, t.colorsDark)
}
