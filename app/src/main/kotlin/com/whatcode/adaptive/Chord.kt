package com.whatcode.adaptive

import android.view.KeyEvent

/**
 * A key with the modifiers held down, written the way the command palette shows it, for example `Ctrl+Alt+F`. [key] is
 * a capital letter, a digit or `F1` to `F12`.
 */
data class Chord(val key: String, val ctrl: Boolean = false, val alt: Boolean = false, val shift: Boolean = false) {

    fun label(): String = buildString {
        if (ctrl) append("Ctrl+")
        if (alt) append("Alt+")
        if (shift) append("Shift+")
        append(key)
    }

    companion object {
        /**
         * The chord of a key press, or null for a key no shortcut uses, and for a press with the right Alt key or the
         * Meta (Windows or Command) key held: AltGr types characters on many layouts, and Meta belongs to the system.
         * Works on the numbers a [KeyEvent] holds, so that it can be tested without Android.
         */
        fun of(keyCode: Int, metaState: Int): Chord? {
            val key = keyName(keyCode) ?: return null
            if (metaState and KeyEvent.META_ALT_RIGHT_ON != 0) return null
            if (metaState and KeyEvent.META_META_ON != 0) return null
            return Chord(
                key,
                ctrl = metaState and KeyEvent.META_CTRL_ON != 0,
                alt = metaState and KeyEvent.META_ALT_LEFT_ON != 0,
                shift = metaState and KeyEvent.META_SHIFT_ON != 0,
            )
        }

        fun keyName(keyCode: Int): String? = when (keyCode) {
            in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> ('A' + (keyCode - KeyEvent.KEYCODE_A)).toString()
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> ('0' + (keyCode - KeyEvent.KEYCODE_0)).toString()
            in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> "F" + (keyCode - KeyEvent.KEYCODE_F1 + 1)
            else -> null
        }
    }
}
