package com.whatcode.remote

import android.content.Context
import com.whatcode.settings.ValueStore

/** The saved connections and keys, kept in the app's preferences; the secrets are locked in the Android Keystore. */
fun remoteStore(context: Context): RemoteStore {
    val app = context.applicationContext
    fun values(file: String): ValueStore {
        val prefs = app.getSharedPreferences(file, Context.MODE_PRIVATE)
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
    return RemoteStore(values(RemoteStore.FILE), values(RemoteStore.PRIVATE_FILE), KeystoreLock())
}

private var sharedLink: RemoteLink? = null

/** The one set of open connections of the app. */
@Synchronized
fun remoteLink(context: Context): RemoteLink =
    sharedLink ?: RemoteLink(remoteStore(context)).also { sharedLink = it }
