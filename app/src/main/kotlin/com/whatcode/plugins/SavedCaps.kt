package com.whatcode.plugins

import android.content.Context
import com.whatcode.plugins.runtime.PluginCaps
import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks

/** The plugin caps as saved; the plugin runtime itself has no Android in it. */
fun savedCaps(context: Context): PluginCaps {
    val saved = TweakSettings(context)
    return PluginCaps(
        timeMs = saved[Tweaks.PLUGIN_MAX_TIME],
        memoryMb = saved[Tweaks.PLUGIN_MAX_MEMORY],
        callsPerSecond = saved[Tweaks.PLUGIN_MAX_CALLS],
        stackKb = saved[Tweaks.PLUGIN_STACK],
    )
}
