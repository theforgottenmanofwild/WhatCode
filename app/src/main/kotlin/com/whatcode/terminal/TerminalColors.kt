package com.whatcode.terminal

import android.content.Context
import com.whatcode.settings.TerminalSettings
import com.whatcode.ui.AppTheme

/** The colours the terminal is drawn in, as full ARGB values. */
class TerminalColors(val background: Int, val foreground: Int, val cursor: Int, val selection: Int, val ansi: IntArray) {
    companion object {
        fun of(context: Context, choice: TerminalSettings.Colors): TerminalColors {
            val p = when (choice) {
                TerminalSettings.Colors.EDITOR -> AppTheme.palette(context)
                TerminalSettings.Colors.DARK -> AppTheme.palette(context, false)
                TerminalSettings.Colors.LIGHT -> AppTheme.palette(context, true)
            }
            val ansi = IntArray(16) { 0xFF000000.toInt() or TerminalEmulator.DEFAULT_PALETTE[it] }
            if (p.isLight) {
                // The usual bright colours cannot be read on white.
                LIGHT.forEachIndexed { i, c -> ansi[i] = 0xFF000000.toInt() or c }
            }
            return TerminalColors(p.editor, p.text, p.accent, p.selection, ansi)
        }

        private val LIGHT = intArrayOf(
            0x000000, 0xB3261E, 0x1B6E20, 0x7A5B00, 0x1F4FBF, 0x8A2D8A, 0x00696F, 0x5F6368,
            0x44474A, 0xD32F2F, 0x2E7D32, 0x8D6A00, 0x2962D9, 0xA23BA2, 0x007C83, 0x26282A,
        )
    }
}
