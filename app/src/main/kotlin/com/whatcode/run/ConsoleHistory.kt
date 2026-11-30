package com.whatcode.run

import com.whatcode.lsp.Json

/**
 * The lines typed in the web view console, for the up and down keys. The newest is last. A line typed again moves to
 * the end instead of being listed twice, and only the last [max] are kept. While going back through them, what was
 * being typed is kept as a draft and comes back at the bottom. Plain logic, no Android.
 */
class ConsoleHistory(start: List<String> = emptyList(), private val max: Int = MAX_LINES) {

    private val items = ArrayList<String>()
    private var at = -1
    private var draft = ""

    init {
        for (s in start) if (accepts(s)) push(s.trimEnd())
    }

    /** The lines, oldest first. */
    fun entries(): List<String> = items.toList()

    /** Remembers [line] after it was run. A blank line, or one longer than [MAX_LENGTH], is not kept. */
    fun add(line: String) {
        at = -1
        draft = ""
        if (accepts(line)) push(line.trimEnd())
    }

    /** The line before the one on show, given what is typed now, or null if there is none further back. */
    fun previous(current: String): String? {
        if (items.isEmpty()) return null
        if (at == -1) {
            draft = current
            at = items.size - 1
        } else if (at > 0) {
            at--
        } else {
            return null
        }
        return items[at]
    }

    /** The line after the one on show, or the draft after the last one; null when not going through the lines. */
    fun next(): String? {
        if (at == -1) return null
        if (at < items.size - 1) return items[++at]
        at = -1
        return draft
    }

    /** True while the lines are being gone through, so a change of the text can be told from a step. */
    val browsing: Boolean get() = at != -1

    /** Starts the next step from the newest line again, and forgets the draft. */
    fun stopBrowsing() {
        at = -1
        draft = ""
    }

    fun clear() {
        items.clear()
        stopBrowsing()
    }

    /** The lines as JSON, to save. */
    fun toJson(): String = Json.write(items)

    private fun accepts(s: String) = s.isNotBlank() && s.length <= MAX_LENGTH

    private fun push(line: String) {
        items.remove(line)
        items.add(line)
        while (items.size > max) items.removeAt(0)
    }

    companion object {
        const val MAX_LINES = 50
        const val MAX_LENGTH = 4000

        /** The history saved as [json]; anything unreadable gives an empty one. */
        fun fromJson(json: String?, max: Int = MAX_LINES): ConsoleHistory {
            if (json.isNullOrBlank()) return ConsoleHistory(emptyList(), max)
            val list = try {
                Json.parse(json) as? List<*>
            } catch (_: Json.ParseException) {
                null
            } ?: return ConsoleHistory(emptyList(), max)
            return ConsoleHistory(list.filterIsInstance<String>(), max)
        }
    }
}
