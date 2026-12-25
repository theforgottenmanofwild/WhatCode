package com.whatcode.settings

import android.content.Context

/** Reads and saves the [Tweaks]. */
class TweakSettings(context: Context) {
    private val prefs = context.getSharedPreferences(Tweaks.FILE, Context.MODE_PRIVATE)

    operator fun get(tweak: Tweak): Int = prefs.getInt(tweak.key, tweak.default).coerceIn(tweak.range)

    fun on(tweak: Tweak): Boolean = get(tweak) != 0

    operator fun set(tweak: Tweak, value: Int) = prefs.edit().putInt(tweak.key, value.coerceIn(tweak.range)).apply()

    fun reset(vararg groups: Tweaks.Group) {
        val edit = prefs.edit()
        for (group in groups) for (tweak in Tweaks.of(group)) edit.remove(tweak.key)
        edit.apply()
    }
}
