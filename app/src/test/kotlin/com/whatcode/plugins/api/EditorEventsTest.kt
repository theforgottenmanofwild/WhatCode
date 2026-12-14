package com.whatcode.plugins.api

import com.whatcode.plugins.runtime.EventQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorEventsTest {

    private val seen = mutableListOf<EditorEvent>()
    private val watch = EditorWatch { seen.add(it) }
    private val a = PluginFile(1, "a.py", "/p/a.py", "Python")
    private val b = PluginFile(2, "b.py", "/p/b.py", "Python")

    private fun names() = seen.map { "${it.name} ${it.file.name}${if (it.active) "*" else ""}" }.also { seen.clear() }

    @Test
    fun openingSwitchingRenamingAndClosingAreTold() {
        watch.sync(listOf(a), 1)
        assertEquals(listOf("file.opened a.py*", "file.activated a.py*"), names())
        watch.sync(listOf(a), 1)
        assertEquals(emptyList<String>(), names())
        watch.sync(listOf(a, b), 2)
        assertEquals(listOf("file.opened b.py*", "file.activated b.py*"), names())
        watch.sync(listOf(a, b.copy(name = "c.py")), 2)
        assertEquals("b.py", (seen.single().data["from"] as Map<*, *>)["name"])
        assertEquals(listOf("file.renamed c.py*"), names())
        watch.sync(listOf(a), 1)
        assertEquals(listOf("file.closed c.py*", "file.activated a.py*"), names())
    }

    @Test
    fun aChangeCarriesWhatChangedUnlessItIsVeryLong() {
        watch.sync(listOf(a), 1)
        seen.clear()
        watch.changed(1, 3, 2, "xy", 7, "plugin")
        assertEquals(mapOf("start" to 3, "removed" to 2, "added" to 2, "text" to "xy", "version" to 7L, "by" to "plugin"), seen.single().data)
        seen.clear()
        watch.changed(1, 0, 0, "x".repeat(EditorEvent.MAX_CHANGE_CHARS + 1), 8, null)
        assertNull(seen.single().data["text"])
        seen.clear()
        watch.changed(99, 0, 0, "x", 1, null)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun theCursorAndTheSelectionAreToldOnlyWhenTheyMove() {
        watch.sync(listOf(a), 1)
        seen.clear()
        val locate = { offset: Int -> 1 to offset + 1 }
        watch.selection(1, 0, 0, locate)
        assertEquals(emptyList<String>(), names())
        watch.selection(1, 4, 4, locate)
        watch.selection(1, 4, 4, locate)
        assertEquals(listOf("cursor.moved a.py*"), names())
        watch.selection(1, 4, 6, locate)
        assertEquals(listOf("cursor.moved a.py*", "selection.changed a.py*"), names())
        watch.selection(1, 6, 6, locate)
        assertEquals(listOf("selection.changed a.py*"), names())
    }

    @Test
    fun marksAreToldWhenTheyDiffer() {
        watch.sync(listOf(a), 1)
        seen.clear()
        watch.marks(EditorEvent.BOOKMARKS, 1, emptyList(), emptyMap())
        watch.marks(EditorEvent.BOOKMARKS, 1, listOf(3), mapOf("lines" to listOf(3)))
        watch.marks(EditorEvent.BOOKMARKS, 1, listOf(3), mapOf("lines" to listOf(3)))
        watch.marks(EditorEvent.BOOKMARKS, 1, emptyList(), mapOf("lines" to emptyList<Int>()))
        assertEquals(listOf("bookmarks.changed a.py*", "bookmarks.changed a.py*"), names())
    }

    private fun event(name: String, data: Map<String, Any?> = emptyMap(), file: PluginFile = a) = EditorEvent(name, file, true, data)

    private fun drain(q: EventQueue) = generateSequence { q.poll() }.toList()

    @Test
    fun onlyTheNewestPlaceOfTheCursorWaits() {
        val q = EventQueue()
        q.add(event(EditorEvent.CURSOR, mapOf("offset" to 1)))
        q.add(event(EditorEvent.SAVED))
        q.add(event(EditorEvent.CURSOR, mapOf("offset" to 2)))
        q.add(event(EditorEvent.CURSOR, mapOf("offset" to 3), b))
        val out = drain(q)
        assertEquals(listOf("file.saved", "cursor.moved", "cursor.moved"), out.map { it.name })
        assertEquals(2, out[1].data["offset"])
        assertTrue(q.isEmpty)
    }

    @Test
    fun changesThatPileUpBecomeOneThatSaysToReadAgain() {
        val q = EventQueue(maxEvents = 100, maxChars = 10)
        for (v in 1..5) q.add(event(EditorEvent.TEXT, mapOf("text" to "abcd", "version" to v)))
        val out = drain(q)
        assertEquals(1, out.size)
        assertEquals(true, out.single().data["resync"])
        assertEquals(5, out.single().data["version"])
    }

    @Test
    fun theQueueIsBounded() {
        val q = EventQueue(maxEvents = 3)
        repeat(10) { q.add(event(EditorEvent.SAVED)) }
        assertEquals(3, drain(q).size)
    }
}
