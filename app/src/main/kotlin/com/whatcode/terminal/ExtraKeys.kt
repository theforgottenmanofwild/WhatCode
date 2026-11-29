package com.whatcode.terminal

import android.content.Context
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.ui.AppTheme

/**
 * The row of keys under the terminal, scrolling sideways, drawn like the editor's key rows. CTRL and ALT are sticky:
 * tap once for the next key only, tap again to lock, a third time to release.
 */
class ExtraKeys(
    private val context: Context,
    private val palette: AppTheme.Palette,
    private val terminal: TerminalView,
) : TerminalView.Modifiers {

    private val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    val view = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        setBackgroundColor(palette.surface)
        setPadding(dp(4), dp(3), dp(4), dp(3))
        addView(row)
    }

    private var haptic = false
    private val state = IntArray(2) // 0 off, 1 next key only, 2 locked
    private val modViews = arrayOfNulls<TextView>(2)

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    fun render(keys: List<String>, hapticOn: Boolean) {
        haptic = hapticOn
        row.removeAllViews()
        modViews.fill(null)
        for (i in state.indices) if (MOD_NAMES[i] !in keys) state[i] = 0
        for (id in keys) {
            val key = TextView(context).apply {
                text = LABELS[id] ?: id
                contentDescription = id
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(palette.text)
                minWidth = dp(44)
                setPadding(dp(10), 0, dp(10), 0)
                background = AppTheme.pressable(context, palette.key, palette.ripple, 8f)
                isClickable = true
                setOnClickListener { press(this, id) }
            }
            val mod = MOD_NAMES.indexOf(id)
            if (mod >= 0) modViews[mod] = key
            row.addView(key, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        paint()
    }

    private fun press(v: View, id: String) {
        if (haptic) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val mod = MOD_NAMES.indexOf(id)
        when {
            mod >= 0 -> {
                state[mod] = (state[mod] + 1) % 3
                paint()
            }
            id == "PASTE" -> terminal.paste()
            id in SPECIAL -> terminal.sendKey(SPECIAL.getValue(id))
            else -> terminal.type(id)
        }
    }

    private fun paint() {
        modViews.forEachIndexed { i, v ->
            if (v == null) return@forEachIndexed
            val fill = when (state[i]) {
                0 -> palette.key
                1 -> palette.accentSoft
                else -> palette.accent
            }
            v.background = AppTheme.pressable(context, fill, palette.ripple, 8f)
            v.setTextColor(if (state[i] == 2) palette.lockedText else palette.text)
        }
    }

    override fun held(): Int = (if (state[0] != 0) Mods.CTRL else 0) or (if (state[1] != 0) Mods.ALT else 0)

    override fun used() {
        var changed = false
        for (i in state.indices) if (state[i] == 1) {
            state[i] = 0
            changed = true
        }
        if (changed) paint()
    }

    private companion object {
        val MOD_NAMES = listOf("CTRL", "ALT")
        val LABELS = mapOf("UP" to "↑", "DOWN" to "↓", "LEFT" to "←", "RIGHT" to "→", "PASTE" to "Paste")
        val SPECIAL: Map<String, TermKey> = mapOf(
            "ESC" to TermKey.ESCAPE, "TAB" to TermKey.TAB, "UP" to TermKey.UP, "DOWN" to TermKey.DOWN,
            "LEFT" to TermKey.LEFT, "RIGHT" to TermKey.RIGHT, "HOME" to TermKey.HOME, "END" to TermKey.END,
            "PGUP" to TermKey.PAGE_UP, "PGDN" to TermKey.PAGE_DOWN, "INS" to TermKey.INSERT, "DEL" to TermKey.DELETE,
        ) + (1..12).associate { "F$it" to TermKey.valueOf("F$it") }
    }
}
