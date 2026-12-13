package com.whatcode.search

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReplaceUndoStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val old = "old".toByteArray()
    private val new = "new!".toByteArray()

    private fun entry(backup: String, finished: Boolean = true) =
        UndoEntry("content://a\tb", "dir/a\nb\\c.txt", backup, Stamp.of(old), Stamp.of(new), finished)

    @Test
    fun aSessionIsReadBackByANewStore() {
        val dir = temp.newFolder()
        val store = ReplaceUndoStore(dir)
        store.begin("x\ty", 42)
        val first = store.backup(old)
        store.add(entry(first))
        store.finished(first)
        val second = store.backup(old)
        store.add(entry(second))

        val session = ReplaceUndoStore(dir).session()!!
        assertEquals("x\ty", session.label)
        assertEquals(42L, session.time)
        assertEquals("content://a\tb", session.entries[0].uri)
        assertEquals("dir/a\nb\\c.txt", session.entries[0].path)
        assertTrue(session.entries[0].finished)
        assertFalse(session.entries[1].finished)
        assertArrayEquals(old, store.bytes(session.entries[0]))
    }

    @Test
    fun startingAgainForgetsTheLastOne() {
        val store = ReplaceUndoStore(temp.newFolder())
        store.begin("a", 1)
        store.add(entry(store.backup(old)))
        store.begin("b", 2)
        assertTrue(store.session()!!.entries.isEmpty())
        store.clear()
        assertNull(store.session())
    }

    @Test
    fun aCopyThatWasChangedIsNotUsed() {
        val dir = temp.newFolder()
        val store = ReplaceUndoStore(dir)
        store.begin("a", 1)
        val name = store.backup(old)
        dir.resolve(name).writeText("something else")
        assertNull(store.bytes(entry(name)))
        assertNull(store.bytes(entry("../$name")))
    }

    @Test
    fun onlyWhatTheReplaceWroteOrLeftHalfWrittenIsPutBack() {
        val other = Stamp.of("edited".toByteArray())
        assertEquals(UndoAction.RESTORE, UndoRules.action(entry("b0"), Stamp.of(new)))
        assertEquals(UndoAction.UNCHANGED, UndoRules.action(entry("b0"), Stamp.of(old)))
        assertEquals(UndoAction.CHANGED, UndoRules.action(entry("b0"), other))
        assertEquals(UndoAction.CHANGED, UndoRules.action(entry("b0"), null))
        assertEquals(UndoAction.RESTORE, UndoRules.action(entry("b0", finished = false), other))
    }
}
