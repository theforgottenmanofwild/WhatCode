package com.whatcode.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsoleHistoryTest {

    private fun history(vararg lines: String) = ConsoleHistory().also { h -> lines.forEach { h.add(it) } }

    @Test
    fun upGoesBackAndDownComesForwardToTheDraft() {
        val h = history("a", "b", "c")
        assertEquals("c", h.previous("typing"))
        assertEquals("b", h.previous("ignored"))
        assertEquals("a", h.previous(""))
        assertNull(h.previous(""))
        assertEquals("b", h.next())
        assertEquals("c", h.next())
        assertEquals("typing", h.next())
        assertNull(h.next())
        assertFalse(h.browsing)
    }

    @Test
    fun nothingToGoBackTo() {
        val h = ConsoleHistory()
        assertNull(h.previous("x"))
        assertNull(h.next())
        assertFalse(h.browsing)
    }

    @Test
    fun runningALineStartsAgainFromTheNewest() {
        val h = history("a", "b")
        h.previous("")
        h.previous("")
        h.add("c")
        assertFalse(h.browsing)
        assertEquals("c", h.previous("draft"))
    }

    @Test
    fun aLineTypedAgainMovesToTheEnd() {
        val h = history("a", "b", "a")
        assertEquals(listOf("b", "a"), h.entries())
    }

    @Test
    fun blankAndTooLongLinesAreNotKept() {
        val h = history("", "   ", "\n", "x".repeat(ConsoleHistory.MAX_LENGTH + 1), "ok")
        assertEquals(listOf("ok"), h.entries())
        assertEquals(listOf("a"), history("a  \n").entries())
    }

    @Test
    fun onlyTheLastOnesAreKept() {
        val h = ConsoleHistory(emptyList(), 3)
        for (i in 1..5) h.add("l$i")
        assertEquals(listOf("l3", "l4", "l5"), h.entries())
        assertEquals(ConsoleHistory.MAX_LINES, ConsoleHistory((1..80).map { "n$it" }).entries().size)
    }

    @Test
    fun linesWithSeveralRowsSurviveBeingSaved() {
        val h = history("let a = 1\nlet b = \"two\"", "a + b")
        val back = ConsoleHistory.fromJson(h.toJson())
        assertEquals(h.entries(), back.entries())
    }

    @Test
    fun savedTextThatIsNotAHistoryGivesAnEmptyOne() {
        for (bad in listOf(null, "", "  ", "not json", "{\"a\":1}", "5")) {
            assertTrue(bad, ConsoleHistory.fromJson(bad).entries().isEmpty())
        }
        assertEquals(listOf("ok"), ConsoleHistory.fromJson("[1, null, \"ok\", {\"a\":1}]").entries())
    }

    @Test
    fun clearEmptiesItAndStopsBrowsing() {
        val h = history("a", "b")
        h.previous("")
        h.clear()
        assertTrue(h.entries().isEmpty())
        assertFalse(h.browsing)
        assertEquals("[]", h.toJson())
    }
}
