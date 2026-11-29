package com.whatcode.terminal

import com.whatcode.settings.TerminalSettings

/** The quick panel's height as pixels and as a share of the screen. No Android here. */
object PanelSize {
    fun percent(heightPx: Int, screenPx: Int): Int =
        (heightPx * 100 / maxOf(screenPx, 1)).coerceIn(TerminalSettings.PANEL_RANGE)

    fun height(percent: Int, screenPx: Int): Int = screenPx * percent.coerceIn(TerminalSettings.PANEL_RANGE) / 100
}
