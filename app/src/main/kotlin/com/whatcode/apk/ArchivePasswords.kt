package com.whatcode.apk

import java.io.File

/**
 * The passwords typed for archives, kept only in memory while the app runs, so that browsing a locked archive, opening
 * an entry of it and extracting it do not each ask again. Nothing is written to disk. A password belongs to one file
 * as it is now: when the archive changes it is no longer used. No Android here (unit tested).
 */
object ArchivePasswords {

    /** How many archives are remembered; the one used longest ago is forgotten first. */
    const val MAX_KNOWN = 16

    private val known = object : LinkedHashMap<String, String>(MAX_KNOWN, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > MAX_KNOWN
    }

    private fun key(file: File): String = "${file.absolutePath}|${file.lastModified()}|${file.length()}"

    /** The password typed for [file], or null when none was. */
    @Synchronized
    fun get(file: File): String? = known[key(file)]

    /** Keeps [password] for [file]. An empty one is not kept (it means no password). */
    @Synchronized
    fun remember(file: File, password: String) {
        if (password.isEmpty()) known.remove(key(file)) else known[key(file)] = password
    }

    @Synchronized
    fun forget(file: File) {
        known.remove(key(file))
    }

    @Synchronized
    fun clear() {
        known.clear()
    }
}
