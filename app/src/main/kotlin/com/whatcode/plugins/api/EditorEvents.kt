package com.whatcode.plugins.api

/** Something that happened to an open file. [active] is true when it is the file being edited. */
class EditorEvent(val name: String, val file: PluginFile, val active: Boolean, val data: Map<String, Any?> = emptyMap()) {
    companion object {
        const val OPENED = "file.opened"
        const val CLOSED = "file.closed"
        const val ACTIVATED = "file.activated"
        const val SAVED = "file.saved"
        const val RENAMED = "file.renamed"
        const val TEXT = "text.changed"
        const val CURSOR = "cursor.moved"
        const val SELECTION = "selection.changed"
        const val SCROLLED = "view.scrolled"
        const val FOCUSED = "editor.focused"
        const val BLURRED = "editor.blurred"
        const val FOLDS = "folds.changed"
        const val BOOKMARKS = "bookmarks.changed"
        const val BREAKPOINTS = "breakpoints.changed"

        /** Every event there is. A manifest's `onEvent:` and a plugin's `whatcode.editor.on` take these names. */
        val NAMES = listOf(
            OPENED, CLOSED, ACTIVATED, SAVED, RENAMED, TEXT, CURSOR, SELECTION, SCROLLED, FOCUSED, BLURRED, FOLDS,
            BOOKMARKS, BREAKPOINTS,
        )

        /** The longest new text a change carries; a longer one says only how long it was. */
        const val MAX_CHANGE_CHARS = 100_000
    }
}

/**
 * Turns what the screen knows into events. It keeps what was last seen, so that being told the same twice says nothing.
 * Call it from the screen's thread. No Android here (unit tested).
 */
class EditorWatch(private val emit: (EditorEvent) -> Unit) {

    private var known: Map<Long, PluginFile> = emptyMap()
    private var activeId = -1L
    private val cursors = HashMap<Long, Pair<Int, Int>>()
    private val views = HashMap<Long, Pair<Int, Int>>()
    private val marks = HashMap<Pair<String, Long>, List<Int>>()

    private fun send(name: String, id: Long, data: Map<String, Any?> = emptyMap()) {
        val file = known[id] ?: return
        emit(EditorEvent(name, file, id == activeId, data))
    }

    /** The open files and which one is being edited, as they are now. */
    fun sync(files: List<PluginFile>, active: Long) {
        val before = known
        val previous = activeId
        val now = files.associateBy { it.id }
        for ((id, file) in before) {
            if (id !in now) {
                cursors.remove(id)
                views.remove(id)
                marks.keys.removeAll { it.second == id }
                emit(EditorEvent(EditorEvent.CLOSED, file, id == previous))
            }
        }
        known = now
        activeId = active
        for (file in files) {
            val old = before[file.id]
            if (old == null) {
                send(EditorEvent.OPENED, file.id)
            } else if (old.name != file.name || old.path != file.path) {
                send(EditorEvent.RENAMED, file.id, mapOf("from" to mapOf("name" to old.name, "path" to old.path)))
            }
        }
        if (active != previous) send(EditorEvent.ACTIVATED, active)
    }

    /** [removed] characters at [start] became [added]. [by] is the plugin that did it, or null. */
    fun changed(id: Long, start: Int, removed: Int, added: CharSequence, version: Long, by: String?) {
        val long = added.length > EditorEvent.MAX_CHANGE_CHARS
        send(
            EditorEvent.TEXT, id,
            mapOf(
                "start" to start,
                "removed" to removed,
                "added" to added.length,
                "text" to if (long) null else added.toString(),
                "version" to version,
                "by" to by,
            ),
        )
    }

    /** The whole text was read again from the file. */
    fun reloaded(id: Long, version: Long) = send(EditorEvent.TEXT, id, mapOf("reloaded" to true, "version" to version))

    fun saved(id: Long) = send(EditorEvent.SAVED, id)

    /** [locate] gives the line and column of an offset. */
    fun selection(id: Long, anchor: Int, head: Int, locate: (Int) -> Pair<Int, Int>) {
        if (id !in known) return
        val now = anchor to head
        val before = cursors.put(id, now)
        if (before == now || (before == null && anchor == 0 && head == 0)) return
        if (before?.second != head) {
            val (line, column) = locate(head)
            send(EditorEvent.CURSOR, id, mapOf("offset" to head, "line" to line, "column" to column))
        }
        if (anchor != head || (before != null && before.first != before.second)) {
            send(EditorEvent.SELECTION, id, mapOf("anchor" to anchor, "head" to head, "start" to minOf(anchor, head), "end" to maxOf(anchor, head)))
        }
    }

    /** The first and last line on screen, counting from 1. */
    fun scrolled(id: Long, first: Int, last: Int) {
        if (id !in known || views.put(id, first to last) == first to last) return
        send(EditorEvent.SCROLLED, id, mapOf("firstLine" to first, "lastLine" to last))
    }

    fun focus(id: Long, focused: Boolean) = send(if (focused) EditorEvent.FOCUSED else EditorEvent.BLURRED, id)

    /** Folds, bookmarks or breakpoints: says [data] when [value] differs from what was last seen. */
    fun marks(name: String, id: Long, value: List<Int>, data: Map<String, Any?>) {
        if (id !in known) return
        val before = marks.put(name to id, value)
        if (before == value || (before == null && value.isEmpty())) return
        send(name, id, data)
    }
}
