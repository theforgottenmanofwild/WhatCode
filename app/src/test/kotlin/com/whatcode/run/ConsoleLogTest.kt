package com.whatcode.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsoleLogTest {

    private fun number(n: String) = ConsoleOutcome(true, ConsoleValue.Num(n))

    private fun objectOutcome() = ConsoleOutcome(
        true,
        ConsoleValue.Obj(
            "Object", 'o', "", 2,
            listOf("a" to ConsoleValue.Num("1"), "b" to ConsoleValue.Text("hi")),
            0, false,
        ),
    )

    @Test fun anEmptyLogHasNoRows() {
        val log = ConsoleLog()
        assertTrue(log.isEmpty)
        assertEquals(emptyList<ConsoleLog.Line>(), log.lines())
    }

    @Test fun aMessageKeepsItsLevelAndPlace() {
        val log = ConsoleLog()
        log.addMessage("error", "boom", "  (app.js:3)")
        log.addMessage("log", "hello")
        assertEquals("error: boom  (app.js:3)\nlog: hello", log.text())
        assertFalse(log.lines()[0].expandable)
    }

    @Test fun aMessageWithSeveralLinesIsSeveralRows() {
        val log = ConsoleLog()
        log.addMessage("log", "one\ntwo")
        assertEquals(listOf("log: one", "two"), log.lines().map { it.text })
    }

    @Test fun aTypedLineIsEchoedWithAPrompt() {
        val log = ConsoleLog()
        log.addInput("1 + 1")
        log.addInput("a\nb")
        assertEquals(listOf("> 1 + 1", "> a", "  b"), log.lines().map { it.text })
        assertTrue(log.lines().all { it.spans.single().style == ConsoleLog.Style.INPUT })
    }

    @Test fun aSimpleResultIsOneRow() {
        val log = ConsoleLog()
        log.addResult(number("2"))
        val lines = log.lines()
        assertEquals(1, lines.size)
        assertEquals("\u2190 2", lines[0].text)
        assertFalse(lines[0].expandable)
    }

    @Test fun anObjectOpensAndClosesWhenItsRowIsTapped() {
        val log = ConsoleLog()
        val id = log.addResult(objectOutcome())
        val closed = log.lines()
        assertEquals(1, closed.size)
        assertTrue(closed[0].expandable)
        assertEquals(id, closed[0].entry)

        assertTrue(log.toggle(closed[0].entry, closed[0].row))
        val open = log.lines()
        assertEquals(3, open.size)
        assertTrue(open[1].text.contains("a"))
        assertTrue(open[2].text.contains("hi"))
        // Every row of the result says which result and row a tap on it means.
        assertEquals(listOf(0, 1, 2), open.map { it.row })
        assertTrue(open.all { it.entry == id })

        assertTrue(log.toggle(id, 0))
        assertEquals(1, log.lines().size)
    }

    @Test fun aRowWithNothingUnderItDoesNotOpen() {
        val log = ConsoleLog()
        val id = log.addResult(number("1"))
        assertFalse(log.toggle(id, 0))
        assertFalse(log.toggle(id, 7))
        assertFalse(log.toggle(999, 0))
    }

    @Test fun tappingOneResultLeavesTheOthersAlone() {
        val log = ConsoleLog()
        val first = log.addResult(objectOutcome())
        log.addMessage("log", "between")
        val second = log.addResult(objectOutcome())
        log.toggle(second, 0)
        val lines = log.lines()
        assertEquals(1, lines.count { it.entry == first })
        assertEquals(3, lines.count { it.entry == second })
    }

    @Test fun aWaitingPromiseKeepsItsPlaceUntilItSettles() {
        val log = ConsoleLog()
        log.addInput("fetch('/x')")
        val id = log.addWaiting()
        log.addMessage("log", "a message that came while waiting")
        assertEquals("\u2190 waiting for the promise\u2026", log.lines()[1].text)

        assertTrue(log.settle(id, ConsoleOutcome(true, ConsoleValue.Num("5"), promise = true)))
        assertEquals(
            listOf("> fetch('/x')", "\u2190 Promise: 5", "log: a message that came while waiting"),
            log.lines().map { it.text },
        )
    }

    @Test fun aSettledFailureIsShownInTheErrorStyle() {
        val log = ConsoleLog()
        log.addResult(ConsoleOutcome.error("TypeError", "x is not a function"))
        val first = log.lines()[0]
        assertTrue(first.text.startsWith("\u2715 "))
        assertTrue(first.spans.any { it.style == ConsoleLog.Style.ERROR })
    }

    @Test fun settlingAPlaceThatIsGoneReturnsFalse() {
        val log = ConsoleLog()
        val id = log.addWaiting()
        log.clear()
        assertFalse(log.settle(id, number("1")))
        assertTrue(log.isEmpty)
    }

    @Test fun theLastResultIsGivenAsFullText() {
        val log = ConsoleLog()
        assertNull(log.lastResultText())
        log.addResult(number("1"))
        log.addMessage("log", "x")
        log.addResult(objectOutcome())
        val text = log.lastResultText()!!
        assertTrue(text.contains("a: 1"))
        assertTrue(text.contains("\"hi\""))
        // A result that is still waited for is not a result yet.
        log.addWaiting()
        assertEquals(text, log.lastResultText())
    }

    @Test fun theOldestRowsGoWhenTheLogGetsTooBig() {
        val log = ConsoleLog(maxWeight = 100)
        for (i in 0 until 30) log.addMessage("log", "message number $i")
        val lines = log.lines().map { it.text }
        assertTrue(lines.size < 30)
        assertEquals("log: message number 29", lines.last())
        assertFalse(lines.contains("log: message number 0"))
    }

    @Test fun clearEmptiesTheLog() {
        val log = ConsoleLog()
        log.addMessage("log", "x")
        log.addResult(number("1"))
        log.clear()
        assertTrue(log.isEmpty)
        assertEquals("", log.text())
    }
}
