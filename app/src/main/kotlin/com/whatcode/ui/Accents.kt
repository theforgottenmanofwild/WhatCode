package com.whatcode.ui

import com.whatcode.editor.SyntaxRole

/**
 * An accent colour as the themes use it: a shade for the light theme and one for the dark theme, and the darker fill
 * that the status bar uses with white text on it. The built-in ones are [AccentColor]; a plugin's are [PluginAccent].
 */
interface AccentChoice {
    val key: String
    val label: String
    val light: Int
    val dark: Int
    val statusLight: Int
    val statusDark: Int

    /** The screen colours this theme changes, for the light or the dark theme; the accents of the app change none. */
    fun colors(isLight: Boolean): Map<ThemeColor, Int> = emptyMap()
}

/**
 * The accent colors to choose from in Settings > Appearance. Each has a shade for the light theme and one for the
 * dark theme, and the darker fill that the status bar uses with white text on it. Every shade is checked against
 * the theme surfaces in ThemeContrastTest, so a new accent cannot be added without being readable.
 */
enum class AccentColor(
    override val key: String,
    override val label: String,
    override val light: Int,
    override val dark: Int,
    override val statusLight: Int,
    override val statusDark: Int,
) : AccentChoice {
    BLUE("blue", "Blue", 0xFF176EB5.toInt(), 0xFF65B2F7.toInt(), 0xFF236DA8.toInt(), 0xFF286EA9.toInt()),
    TEAL("teal", "Teal", 0xFF0A7069.toInt(), 0xFF4DD0C4.toInt(), 0xFF0A6B65.toInt(), 0xFF1F7A72.toInt()),
    GREEN("green", "Green", 0xFF2B752F.toInt(), 0xFF7BCB7F.toInt(), 0xFF2B752F.toInt(), 0xFF2E7A33.toInt()),
    ORANGE("orange", "Orange", 0xFFA84D07.toInt(), 0xFFF5A25D.toInt(), 0xFFA84D07.toInt(), 0xFFA45410.toInt()),
    PURPLE("purple", "Purple", 0xFF6D4AC4.toInt(), 0xFFB69CFF.toInt(), 0xFF6D4AC4.toInt(), 0xFF6B52B8.toInt()),
    PINK("pink", "Pink", 0xFFC2185B.toInt(), 0xFFF48FB1.toInt(), 0xFFB5154F.toInt(), 0xFFA8325C.toInt());

    companion object {
        /** The accent saved under [key]; Blue, the original color of the app, for anything unknown. */
        fun from(key: String?): AccentColor = values().firstOrNull { it.key == key } ?: BLUE
    }
}

/** The colours of code a plugin theme brings, for the light and the dark theme. A colour the person chose themselves still wins. */
class ThemeSyntax(val light: Map<SyntaxRole, Int>, val dark: Map<SyntaxRole, Int>) {
    fun forTheme(isLight: Boolean): Map<SyntaxRole, Int> = if (isLight) light else dark
}

/**
 * The accents that plugins bring, next to the built-in ones. The app sets them when it reads the installed plugins, and
 * every screen that looks an accent up by its saved key goes through [from].
 */
object AccentRegistry {

    @Volatile
    private var extra: List<AccentChoice> = emptyList()

    @Volatile
    private var syntax: Map<String, ThemeSyntax> = emptyMap()

    @Volatile
    private var own: List<AccentChoice> = emptyList()

    @Volatile
    private var ownSyntax: Map<String, ThemeSyntax> = emptyMap()

    /** The themes the person added, with their colours of code. */
    fun setUser(list: List<AccentChoice>, colours: Map<String, ThemeSyntax> = emptyMap()) {
        own = list
        ownSyntax = colours
    }

    /** [list] are the accents of plugins; [colours] holds the colours of code that go with an accent, by its key. */
    fun setExtra(list: List<AccentChoice>, colours: Map<String, ThemeSyntax> = emptyMap()) {
        extra = list
        syntax = colours
    }

    /** The colours of code that the accent saved under [key] brings, or null when it brings none (the accents of the app bring none). */
    fun syntaxOf(key: String?): ThemeSyntax? {
        if (key == null || AccentColor.values().any { it.key == key }) return null
        if (own.any { it.key == key }) return ownSyntax[key]
        return if (extra.any { it.key == key }) syntax[key] else null
    }

    /** The accents of plugins, in the order the plugins are listed. */
    fun fromPlugins(): List<AccentChoice> = extra

    /** The accent saved under [key]: a built-in one, else one the person added, else one of a plugin that is in force, else Blue. */
    fun from(key: String?): AccentChoice =
        AccentColor.values().firstOrNull { it.key == key } ?: own.firstOrNull { it.key == key } ?: extra.firstOrNull { it.key == key } ?: AccentColor.BLUE
}
