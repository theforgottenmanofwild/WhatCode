package com.whatcode.ui

/**
 * An accent that a plugin brings. The plugin names the colour it likes for the light theme and for the dark theme;
 * [of] moves each one only as far as it takes to pass the same checks as the accents of the app (see [AccentFit]), so
 * that no plugin can make text unreadable. Plain Kotlin, no Android (unit tested).
 */
class PluginAccent private constructor(
    override val key: String,
    override val label: String,
    override val light: Int,
    override val dark: Int,
    override val statusLight: Int,
    override val statusDark: Int,
    private val lightColors: Map<ThemeColor, Int>,
    private val darkColors: Map<ThemeColor, Int>,
) : AccentChoice {

    override fun colors(isLight: Boolean): Map<ThemeColor, Int> = if (isLight) lightColors else darkColors

    override fun equals(other: Any?): Boolean =
        other is PluginAccent && key == other.key && light == other.light && dark == other.dark && label == other.label &&
            lightColors == other.lightColors && darkColors == other.darkColors

    override fun hashCode(): Int = ((key.hashCode() * 31 + light) * 31 + dark) * 31 + label.hashCode() + lightColors.hashCode() * 7 + darkColors.hashCode()

    companion object {
        /** The key of the accent of theme [theme] of plugin [plugin]; no built-in accent has a colon in its key. */
        fun keyOf(plugin: String, theme: String) = "plugin:$plugin:$theme"

        fun of(
            key: String, label: String, wantedLight: Int, wantedDark: Int,
            lightColors: Map<ThemeColor, Int> = emptyMap(), darkColors: Map<ThemeColor, Int> = emptyMap(),
        ): PluginAccent {
            val light = AccentFit.fit(wantedLight, true)
            val dark = AccentFit.fit(wantedDark, false)
            return PluginAccent(key, label, light, dark, AccentFit.statusFill(light), AccentFit.statusFill(dark), lightColors, darkColors)
        }
    }
}

/** The checks an accent has to pass, as ThemeContrastTest makes them for the accents of the app. */
object AccentFit {

    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()
    private const val STEPS = 20

    /** The fill that the status bar takes from [accent]: [accent] itself, or darker until white text reads on it. */
    fun statusFill(accent: Int): Int = Contrast.ensure(accent, WHITE, Contrast.TEXT)

    private class Probe(override val light: Int, override val dark: Int) : AccentChoice {
        override val key = "probe"
        override val label = "probe"
        override val statusLight: Int get() = statusFill(light)
        override val statusDark: Int get() = statusFill(dark)
    }

    /**
     * [wanted] if it passes, else the nearest shade towards black (for the light theme) or white (for the dark one)
     * that does. The result is opaque.
     */
    fun fit(wanted: Int, light: Boolean): Int {
        val start = wanted or BLACK
        val toward = if (light) BLACK else WHITE
        for (step in 0..STEPS) {
            val candidate = if (step == 0) start else Contrast.blend(start, toward, step / STEPS.toFloat())
            if (problems(candidate, light).isEmpty()) return candidate
        }
        return toward
    }

    /** What is wrong with [accent] as the accent of the light or the dark theme, in words; empty when nothing is. */
    fun problems(accent: Int, light: Boolean): List<String> {
        val choice = Probe(accent, accent)
        val out = ArrayList<String>()
        val variants = if (light) listOf(false) else listOf(false, true)
        for (black in variants) out += problems(AppTheme.buildPalette(light, choice, black), if (black) "true black" else if (light) "light" else "dark")
        return out
    }

    /** What is wrong with the palette [p], in words; empty when every text on it can be read. */
    fun problems(p: AppTheme.Palette, name: String): List<String> {
        val out = ArrayList<String>()
        fun need(what: String, a: Int, b: Int, min: Double = Contrast.TEXT) {
            val r = Contrast.ratio(a, b)
            if (r < min) out += "$name: $what has contrast %.2f, needs %.1f".format(r, min)
        }
        for ((surface, fill) in listOf("background" to p.background, "surface" to p.surface, "editor" to p.editor, "soft accent" to p.accentSoft)) {
            need("accent on $surface", p.accent, fill)
        }
        need("text on a filled accent", p.onAccent, p.accent)
        need("locked text on a filled accent", p.lockedText, p.accent)
        need("status bar text", p.onStatus, p.status)
        need("text on the current line", p.text, p.currentLine)
        val selected = Contrast.blend(p.editor, p.selection or BLACK, (p.selection ushr 24) / 255f)
        need("text on the selection", p.text, selected)
        return out
    }
}
