package com.whatcode.lsp

import android.content.Context
import com.whatcode.settings.ValueStore

/** The saved preferences behind [LspSettings]. */
fun lspSettings(context: Context): LspSettings = LspSettings(lspStore(context))

/** The saved file shared by every language server setting and the record of installs. */
fun lspStore(context: Context): ValueStore {
    val prefs = context.applicationContext.getSharedPreferences(LspSettings.FILE, Context.MODE_PRIVATE)
    return object : ValueStore {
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
    }
}
