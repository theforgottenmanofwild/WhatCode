package com.whatcode.settings

import android.content.Context
import android.graphics.Typeface
import com.whatcode.editor.SyntaxRole
import com.whatcode.plugins.PluginContributions
import com.whatcode.ui.AccentChoice
import com.whatcode.ui.AccentRegistry

/** The typefaces the editor text can use. All of them come with Android, so nothing is downloaded or bundled. */
enum class EditorFont(val key: String, val label: String, val note: String, private val family: String) {
    MONOSPACE("monospace", "Monospace", "Every character has the same width", "monospace"),
    SERIF_MONOSPACE("serif-monospace", "Serif monospace", "Same width, with small feet on the letters", "serif-monospace"),
    SANS("sans", "Sans-serif", "Easier on the eye, but columns do not line up", "sans-serif");

    fun typeface(): Typeface = Typeface.create(family, Typeface.NORMAL)

    companion object {
        fun from(key: String?): EditorFont = values().firstOrNull { it.key == key } ?: MONOSPACE
    }
}

/** How much room there is round the text in the editor, in dp. */
enum class EditorSpacing(val key: String, val label: String, val note: String, val horizontalDp: Int, val verticalDp: Int) {
    COMPACT("compact", "Compact", "Small margins, more code on screen", 8, 4),
    NORMAL("normal", "Normal", "The default", 14, 8),
    COMFORTABLE("comfortable", "Comfortable", "Wide margins, easier to read", 22, 14);

    companion object {
        fun from(key: String?): EditorSpacing = values().firstOrNull { it.key == key } ?: NORMAL
    }
}

/**
 * How the app and the editor look, saved on the device. Changed on Settings > Appearance ([AppearanceActivity]) and
 * Settings > Appearance > Syntax colors ([SyntaxColorsActivity]), and read by every screen through
 * [com.whatcode.ui.AppTheme] and by the editor ([com.whatcode.editor.applyAppearance]).
 *
 * It uses the same saved file as the Light / Dark / System choice ([com.whatcode.ui.AppTheme.mode]), which is
 * why [signature] changes for that choice too. Every value is checked when it is read, so a missing or odd value
 * falls back to the default instead of breaking a screen.
 */
class AppearanceSettings(context: Context) {

    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    init {
        // A saved plugin theme is only known once the plugins are read; the first screen built must already have them.
        PluginContributions.ensureLoaded(context)
        UserThemes.load(context)
    }

    /** The colour that buttons, links, switches and the status bar use. */
    var accent: AccentChoice
        get() = AccentRegistry.from(prefs.getString("accent", null))
        set(v) = prefs.edit().putString("accent", v.key).apply()

    /** The dark theme uses black instead of dark grey for its backgrounds. */
    var pureBlack: Boolean
        get() = prefs.getBoolean("pure_black", DEFAULT_PURE_BLACK)
        set(v) = prefs.edit().putBoolean("pure_black", v).apply()

    var font: EditorFont
        get() = EditorFont.from(prefs.getString("font", null))
        set(v) = prefs.edit().putString("font", v.key).apply()

    /** Size of the editor text in sp. */
    var fontSize: Int
        get() = clampFontSize(prefs.getInt("font_size", DEFAULT_FONT_SIZE))
        set(v) = prefs.edit().putInt("font_size", clampFontSize(v)).apply()

    /** Line height as a percentage of the normal one: 100 is the normal height. */
    var lineSpacing: Int
        get() = clampLineSpacing(prefs.getInt("line_spacing", DEFAULT_LINE_SPACING))
        set(v) = prefs.edit().putInt("line_spacing", clampLineSpacing(v)).apply()

    var spacing: EditorSpacing
        get() = EditorSpacing.from(prefs.getString("spacing", null))
        set(v) = prefs.edit().putString("spacing", v.key).apply()

    /** The line with the cursor gets a soft background. */
    var highlightLine: Boolean
        get() = prefs.getBoolean("highlight_line", DEFAULT_HIGHLIGHT_LINE)
        set(v) = prefs.edit().putBoolean("highlight_line", v).apply()

    /** The code is colored by its language. When off, the text keeps one color. */
    var syntaxHighlighting: Boolean
        get() = prefs.getBoolean("syntax_highlighting", DEFAULT_SYNTAX_HIGHLIGHTING)
        set(v) = prefs.edit().putBoolean("syntax_highlighting", v).apply()

    /** A column on the left of the editor numbers the lines of the file (not the rows of a wrapped line). */
    var lineNumbers: Boolean
        get() = prefs.getBoolean("line_numbers", DEFAULT_LINE_NUMBERS)
        set(v) = prefs.edit().putBoolean("line_numbers", v).apply()

    /** Faint marks show the spaces and tabs in the editor. */
    var showWhitespace: Boolean
        get() = prefs.getBoolean("show_whitespace", DEFAULT_SHOW_WHITESPACE)
        set(v) = prefs.edit().putBoolean("show_whitespace", v).apply()

    /** A faint line marks each level of indentation. */
    var indentGuides: Boolean
        get() = prefs.getBoolean("indent_guides", DEFAULT_INDENT_GUIDES)
        set(v) = prefs.edit().putBoolean("indent_guides", v).apply()

    /** A line down the editor marks the column [rulerColumn]. */
    var ruler: Boolean
        get() = prefs.getBoolean("ruler", DEFAULT_RULER)
        set(v) = prefs.edit().putBoolean("ruler", v).apply()

    var rulerColumn: Int
        get() = prefs.getInt("ruler_column", DEFAULT_RULER_COLUMN).coerceIn(MIN_RULER_COLUMN, MAX_RULER_COLUMN)
        set(v) = prefs.edit().putInt("ruler_column", v.coerceIn(MIN_RULER_COLUMN, MAX_RULER_COLUMN)).apply()

    // ------------------------------------------------------------------ syntax colours

    private fun syntaxKey(role: SyntaxRole, light: Boolean) = "syntax_${if (light) "light" else "dark"}_${role.key}"

    /** The colour the person chose for [role] in the light or dark theme, or null to use the default. */
    fun syntaxColor(role: SyntaxRole, light: Boolean): Int? {
        val key = syntaxKey(role, light)
        return if (prefs.contains(key)) opaque(prefs.getInt(key, 0)) else null
    }

    /** Saves [color] for [role], or goes back to the default when it is null. */
    fun setSyntaxColor(role: SyntaxRole, light: Boolean, color: Int?) {
        val edit = prefs.edit()
        if (color == null) edit.remove(syntaxKey(role, light)) else edit.putInt(syntaxKey(role, light), opaque(color))
        edit.apply()
    }

    /**
     * The colours for the light or dark theme: the ones the chosen plugin theme brings, if it is one, and over them the
     * ones the person chose; roles left at their default are not in it.
     */
    fun syntaxOverrides(light: Boolean): Map<SyntaxRole, Int> {
        val out = LinkedHashMap<SyntaxRole, Int>()
        AccentRegistry.syntaxOf(prefs.getString("accent", null))?.forTheme(light)?.let { out.putAll(it) }
        out.putAll(ownSyntaxOverrides(light))
        return out
    }

    /** Only the colours the person chose, for the light or dark theme: what the syntax colors page counts and resets. */
    fun ownSyntaxOverrides(light: Boolean): Map<SyntaxRole, Int> {
        val out = LinkedHashMap<SyntaxRole, Int>()
        for (role in SyntaxRole.values()) syntaxColor(role, light)?.let { out[role] = it }
        return out
    }

    /** The colour the chosen plugin theme gives [role], or null when the theme gives none or no plugin theme is chosen. */
    fun themeSyntaxColor(role: SyntaxRole, light: Boolean): Int? =
        AccentRegistry.syntaxOf(prefs.getString("accent", null))?.forTheme(light)?.get(role)

    // ------------------------------------------------------------------ resetting

    /** Puts the font, size, spacing, current-line, line number, whitespace and syntax highlighting choices back to their defaults. */
    fun resetEditorText() {
        prefs.edit().remove("font").remove("font_size").remove("line_spacing").remove("spacing")
            .remove("highlight_line").remove("syntax_highlighting").remove("line_numbers").remove("show_whitespace")
            .remove("indent_guides").remove("ruler").remove("ruler_column").apply()
    }

    /** Puts every syntax colour back to its default, in both themes. */
    fun resetSyntaxColors() {
        val edit = prefs.edit()
        for (role in SyntaxRole.values()) edit.remove(syntaxKey(role, true)).remove(syntaxKey(role, false))
        edit.apply()
    }

    /** Puts everything on the Appearance page back to its default, including Light / Dark / System. */
    fun resetAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        /** The saved file; Light / Dark / System lives in it too (see AppTheme). */
        const val FILE = "appearance"

        const val DEFAULT_PURE_BLACK = false
        const val DEFAULT_FONT_SIZE = 15
        const val MIN_FONT_SIZE = 10
        const val MAX_FONT_SIZE = 28
        const val DEFAULT_LINE_SPACING = 100
        const val MIN_LINE_SPACING = 100
        const val MAX_LINE_SPACING = 200
        const val LINE_SPACING_STEP = 10
        const val DEFAULT_HIGHLIGHT_LINE = false
        const val DEFAULT_SYNTAX_HIGHLIGHTING = true
        const val DEFAULT_LINE_NUMBERS = false
        const val DEFAULT_SHOW_WHITESPACE = false
        const val DEFAULT_INDENT_GUIDES = false
        const val DEFAULT_RULER = false
        const val DEFAULT_RULER_COLUMN = 80
        const val MIN_RULER_COLUMN = 20
        const val MAX_RULER_COLUMN = 200

        fun clampFontSize(v: Int): Int = v.coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE)

        /** Keeps [v] inside the range and on one of the steps, so an odd saved number still gives a sensible height. */
        fun clampLineSpacing(v: Int): Int {
            val steps = Math.round((v.coerceIn(MIN_LINE_SPACING, MAX_LINE_SPACING) - MIN_LINE_SPACING) / LINE_SPACING_STEP.toFloat())
            return MIN_LINE_SPACING + steps * LINE_SPACING_STEP
        }

        private fun opaque(color: Int): Int = color or 0xFF000000.toInt()

        /**
         * A string that differs whenever any appearance choice differs. A screen keeps the one from when it was built
         * and builds itself again when it no longer matches.
         */
        fun signature(context: Context): String {
            PluginContributions.ensureLoaded(context)
            UserThemes.load(context)
            val all = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).all.toSortedMap()
            // A plugin theme can change or go without any setting changing, so what the accent stands for counts too.
            val saved = all["accent"] as? String
            val accent = AccentRegistry.from(saved)
            val code = AccentRegistry.syntaxOf(saved)
            return "$all|${accent.light}|${accent.dark}|${code?.light}|${code?.dark}|${accent.colors(true)}|${accent.colors(false)}"
        }
    }
}
