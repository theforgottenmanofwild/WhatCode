package com.whatcode.run

import android.content.Context

/**
 * Where the lines typed in the web view console are kept between visits, when Settings asks for it. They are saved in
 * a file of their own that is not part of a settings backup, because a line can hold a password or a token.
 */
class ConsoleHistoryStore(context: Context) {

    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(): ConsoleHistory = ConsoleHistory.fromJson(prefs.getString(KEY, null))

    fun save(history: ConsoleHistory) {
        prefs.edit().putString(KEY, history.toJson()).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val FILE = "console_history"
        private const val KEY = "lines"
    }
}
