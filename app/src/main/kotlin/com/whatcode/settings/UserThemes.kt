package com.whatcode.settings

import android.content.Context
import com.whatcode.plugins.PluginTheme
import com.whatcode.plugins.toAccent
import com.whatcode.ui.AccentRegistry
import com.whatcode.ui.ThemeFile
import com.whatcode.ui.ThemeSyntax

/** The themes the person added, saved on the device and put where accents are looked up. */
object UserThemes {

    private var seen: String? = null
    private var loaded = false
    private var themes: List<PluginTheme> = emptyList()

    private fun prefs(context: Context) = context.getSharedPreferences(ThemeFile.PREFS, Context.MODE_PRIVATE)

    /** The saved themes. They are read again only when the saved text differs, as after an import of settings. */
    @Synchronized
    fun load(context: Context): List<PluginTheme> {
        val text = prefs(context).getString(ThemeFile.KEY_USER, null)
        if (!loaded || text != seen) {
            loaded = true
            seen = text
            themes = ThemeFile.decodeSaved(text)
            AccentRegistry.setUser(
                themes.map { it.toAccent(ThemeFile.keyOf(it.id)) },
                themes.associate { ThemeFile.keyOf(it.id) to ThemeSyntax(it.syntaxLight, it.syntaxDark) },
            )
        }
        return themes
    }

    fun save(context: Context, list: List<PluginTheme>) {
        prefs(context).edit().putString(ThemeFile.KEY_USER, ThemeFile.encodeSaved(list)).apply()
        load(context)
    }
}
