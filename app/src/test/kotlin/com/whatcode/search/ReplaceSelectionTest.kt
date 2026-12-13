package com.whatcode.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplaceSelectionTest {

    private fun selection() = ReplaceSelection().apply {
        add("a", mapOf(1 to 2, 5 to 1))
        add("b", mapOf(3 to 4))
    }

    @Test
    fun everythingStartsTicked() {
        val s = selection()
        assertEquals(2, s.files)
        assertEquals(7, s.matches)
    }

    @Test
    fun linesAndFilesCanBeUnticked() {
        val s = selection()
        s.set("a", 1, false)
        s.setFile("b", false)
        assertEquals(1, s.files)
        assertEquals(1, s.matches)
        assertEquals(setOf(5), s.lines("a"))
        assertFalse(s.anyOn("b"))
        s.setFile("b", true)
        assertTrue(s.isOn("b", 3))
    }

    @Test
    fun aLineThatIsNotThereIsNotAdded() {
        val s = selection()
        s.set("a", 9, true)
        assertEquals(setOf(1, 5), s.lines("a"))
    }
}
