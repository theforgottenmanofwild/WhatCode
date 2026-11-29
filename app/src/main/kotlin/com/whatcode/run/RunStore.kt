package com.whatcode.run

import com.whatcode.settings.ValueStore

/**
 * The command the person chose for a project or a file, kept so that Run does not ask again. Long-pressing Run
 * changes it. No Android here: the values live in a [ValueStore] (unit tested).
 */
class RunStore(private val store: ValueStore) {

    fun get(key: String): String? = (store.get(PREFIX + key) as? String)?.takeIf { it.isNotBlank() }

    fun set(key: String, command: String) {
        val line = ShellQuote.oneLine(command)
        if (line.isEmpty()) return forget(key)
        store.put(PREFIX + key, line)
        val keys = keys()
        if (key !in keys) store.put(INDEX, (keys + key).joinToString("\n"))
    }

    fun forget(key: String) {
        store.put(PREFIX + key, null)
        val keys = keys() - key
        store.put(INDEX, keys.takeIf { it.isNotEmpty() }?.joinToString("\n"))
    }

    fun forgetAll() {
        for (key in keys()) store.put(PREFIX + key, null)
        store.put(INDEX, null)
    }

    /** How many projects and files have a remembered command. */
    fun count(): Int = keys().count { get(it) != null }

    private fun keys(): List<String> = (store.get(INDEX) as? String)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()

    private companion object {
        const val PREFIX = "cmd:"
        const val INDEX = "index"
    }
}
