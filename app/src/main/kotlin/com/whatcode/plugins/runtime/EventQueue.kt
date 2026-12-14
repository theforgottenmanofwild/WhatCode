package com.whatcode.plugins.runtime

import com.whatcode.plugins.api.EditorEvent

/**
 * The events a plugin has not been given yet. The app never waits for a plugin, so this is bounded: of the events that
 * only say where things are now, the newest replaces the older one, and when the changes of a file pile up they become
 * one event that says to read the file again (`resync`). Safe to use from several threads. No Android here (unit
 * tested).
 */
class EventQueue(private val maxEvents: Int = 500, private val maxChars: Int = 1_000_000) {

    private val items = ArrayList<EditorEvent>()
    private var chars = 0

    @get:Synchronized
    val isEmpty: Boolean get() = items.isEmpty()

    @Synchronized
    fun add(event: EditorEvent) {
        if (event.name in LATEST) {
            drop { it.name == event.name && it.file.id == event.file.id }
        }
        if (event.name == EditorEvent.TEXT) {
            val pending = items.indexOfFirst { it.name == EditorEvent.TEXT && it.file.id == event.file.id && it.data["resync"] == true }
            val piled = items.size >= maxEvents || chars + size(event) > maxChars
            if (pending >= 0 || piled) {
                drop { it.name == EditorEvent.TEXT && it.file.id == event.file.id }
                items.add(EditorEvent(EditorEvent.TEXT, event.file, event.active, mapOf("resync" to true, "version" to event.data["version"])))
                trim()
                return
            }
        }
        items.add(event)
        chars += size(event)
        trim()
    }

    @Synchronized
    fun poll(): EditorEvent? {
        if (items.isEmpty()) return null
        val first = items.removeAt(0)
        chars -= size(first)
        return first
    }

    @Synchronized
    fun clear() {
        items.clear()
        chars = 0
    }

    private fun size(e: EditorEvent) = (e.data["text"] as? String)?.length ?: 0

    private fun drop(which: (EditorEvent) -> Boolean) {
        val all = items.iterator()
        while (all.hasNext()) {
            val e = all.next()
            if (which(e)) {
                chars -= size(e)
                all.remove()
            }
        }
    }

    private fun trim() {
        while (items.size > maxEvents) chars -= size(items.removeAt(0))
    }

    private companion object {
        val LATEST = setOf(
            EditorEvent.CURSOR, EditorEvent.SELECTION, EditorEvent.SCROLLED, EditorEvent.FOLDS, EditorEvent.BOOKMARKS,
            EditorEvent.BREAKPOINTS,
        )
    }
}
