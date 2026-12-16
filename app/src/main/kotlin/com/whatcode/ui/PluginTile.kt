package com.whatcode.ui

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.widget.TextView

/**
 * The small rounded tile that stands for a plugin in a list: the first letter of its name in the accent, on the soft
 * accent. It is only a mark to tell rows apart; it is not read out, since the name beside it is.
 */
object PluginTile {

    /** The letter shown for [name]: its first letter or digit, in capitals, or a dot when it has none. */
    fun letter(name: String): String = name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•"

    fun of(context: Context, palette: AppTheme.Palette, name: String, sizeDp: Int = 44): TextView = TextView(context).apply {
        text = letter(name)
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = sizeDp * 0.4f
        setTextColor(palette.accent)
        background = AppTheme.rounded(context, palette.accentSoft, 12f)
        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
}
