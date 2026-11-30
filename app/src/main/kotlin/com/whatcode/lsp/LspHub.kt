package com.whatcode.lsp

import android.content.Context
import com.whatcode.settings.ValueStore

/** The saved preferences behind [LspSettings]. */
fun lspSettings(context: Context): LspSettings {
    val prefs = context.applicationContext.getSharedPreferences(LspSettings.FILE, Context.MODE_PRIVATE)
    return LspSettings(object : ValueStore {
        override fun get(key: String): Any? = prefs.all[key]
        override fun put(key: String, value: Any?) {
            val e = prefs.edit()
            when (value) {
                null -> e.remove(key)
                is Boolean -> e.putBoolean(key, value)
                is Int -> e.putInt(key, value)
                else -> e.putString(key, value.toString())
            }
            e.apply()
        }
    })
}
