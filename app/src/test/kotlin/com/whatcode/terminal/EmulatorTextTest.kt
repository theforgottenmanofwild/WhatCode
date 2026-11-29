package com.whatcode.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmulatorTextTest {

    @Test
    fun printsAndBreaksLines() {
        val t = Term().feed("ab\r\ncd")
        assertEquals(listOf("ab", "cd", "", "", "", ""), t.text)
        assertEquals(2, t.em.cursorX)
        assertEquals(1, t.em.cursorY)
    }

    @Test
    fun aLineFeedAloneKeepsTheColumn() {
        val t = Term().feed("ab\ncd")
        assertEquals("ab", t.row(0))
        assertEquals("  cd", t.row(1))
    }

    @Test
    fun wrapsAtTheRightEdgeOnlyWhenTheNextCharacterComes() {
        val t = Term(cols = 5).feed("abcde")
        assertEquals(0, t.em.cursorY)
        assertEquals(4, t.em.cursorX)
        t.feed("f")
        assertEquals(listOf("abcde", "f"), t.text.take(2))
        assertTrue(t.em.screenLine(0).wrapped)
        assertEquals(1, t.em.cursorY)
    }

    @Test
    fun withAutowrapOffTheLastColumnIsOverwritten() {
        val t = Term(cols = 5).feed("$CSI?7labcdefg")
        assertEquals("abcdg", t.row(0))
        assertEquals("", t.row(1))
    }

    @Test
    fun copiedTextJoinsWrappedRowsAndSplitsOthers() {
        val t = Term(cols = 5).feed("abcdefgh\r\nxy")
        // "abcde" wrapped into "fgh"; "xy" is a new line
        assertEquals("abcdefgh\nxy", t.em.textBetween(0, 0, 2, 4))
    }

    @Test
    fun copiedTextCanStartAndEndInTheMiddle() {
        val t = Term().feed("hello world\r\nsecond line")
        assertEquals("world\nsecond", t.em.textBetween(0, 6, 1, 5))
    }

    @Test
    fun backspaceTabAndCarriageReturn() {
        val t = Term().feed("abc\b\bX\rY")
        assertEquals("YXc", t.row(0))
        val u = Term(cols = 30).feed("a\tb\tc")
        assertEquals(8, u.row(0).indexOf('b'))
        assertEquals(16, u.row(0).indexOf('c'))
    }

    @Test
    fun customTabStopsAndClearing() {
        val t = Term(cols = 30).feed("${CSI}3g$CSI" + "5G${ESC}H${CSI}10G${ESC}H\r")
        t.feed("a\tb\tc")
        assertEquals(4, t.row(0).indexOf('b'))
        assertEquals(9, t.row(0).indexOf('c'))
    }

    @Test
    fun forwardAndBackwardTabs() {
        val t = Term(cols = 40).feed("${CSI}2I")
        assertEquals(16, t.em.cursorX)
        t.feed("${CSI}Z")
        assertEquals(8, t.em.cursorX)
    }

    @Test
    fun cursorMovesAndStaysInside() {
        val t = Term().feed("${CSI}3;4Hx")
        assertEquals('x', t.row(2)[3])
        t.feed("${CSI}100A${CSI}100D")
        assertEquals(0, t.em.cursorX)
        assertEquals(0, t.em.cursorY)
        t.feed("${CSI}100B${CSI}100C")
        assertEquals(19, t.em.cursorX)
        assertEquals(5, t.em.cursorY)
    }

    @Test
    fun relativeMovesAndAbsoluteColumnAndRow() {
        val t = Term().feed("${CSI}3;3H${CSI}2A${CSI}3C${CSI}1B${CSI}2D")
        assertEquals(3, t.em.cursorX)
        assertEquals(1, t.em.cursorY)
        t.feed("${CSI}9G${CSI}4d")
        assertEquals(8, t.em.cursorX)
        assertEquals(3, t.em.cursorY)
        t.feed("${CSI}2E")
        assertEquals(0, t.em.cursorX)
        assertEquals(5, t.em.cursorY)
        t.feed("${CSI}3F")
        assertEquals(2, t.em.cursorY)
    }

    @Test
    fun eraseInLine() {
        val t = Term(cols = 10).feed("0123456789${CSI}1;5H${CSI}K")
        assertEquals("0123", t.row(0))
        t.feed("\r${CSI}2K")
        assertEquals("", t.row(0))
        val u = Term(cols = 10).feed("0123456789${CSI}1;5H${CSI}1K")
        assertEquals("     56789", u.row(0))
    }

    @Test
    fun eraseInDisplay() {
        val fill = (0 until 6).joinToString("\r\n") { "line$it" }
        val t = Term().feed(fill + "${CSI}3;3H${CSI}J")
        assertEquals(listOf("line0", "line1", "li", "", "", ""), t.text)
        val u = Term().feed(fill + "${CSI}3;3H${CSI}1J")
        assertEquals(listOf("", "", "   e2", "line3", "line4", "line5"), u.text)
        val v = Term().feed(fill + "${CSI}2J")
        assertTrue(v.text.all { it.isEmpty() })
    }

    @Test
    fun eraseKeepsTheBackgroundColour() {
        val t = Term(cols = 6).feed("${CSI}44m${CSI}2K")
        assertEquals(TermColor.indexed(4), t.cell(3, 0).bg)
        val u = Term(cols = 6).feed("${CSI}44mab${CSI}0m${CSI}2K")
        assertEquals(0, u.cell(1, 0).bg)
    }

    @Test
    fun scrollingMovesRowsIntoTheScrollback() {
        val t = Term(rows = 3, scrollback = 10)
        for (i in 1..6) t.feed("line$i\r\n")
        assertEquals(listOf("line5", "line6", ""), t.text)
        assertEquals(4, t.em.historySize)
        assertEquals("line1", t.em.textBetween(0, 0, 0, 10))
        assertEquals("line4", t.em.textBetween(3, 0, 3, 10))
    }

    @Test
    fun theScrollbackKeepsOnlyTheLimit() {
        val t = Term(rows = 2, scrollback = 3)
        for (i in 1..10) t.feed("l$i\r\n")
        assertEquals(3, t.em.historySize)
        // Two rows on screen: nine lines have moved out of the top, the last three stay.
        assertEquals("l7", t.em.textBetween(0, 0, 0, 5))
        assertEquals(9L, t.em.pushedCount)
        assertEquals(6L, t.em.evictedCount)
    }

    @Test
    fun noScrollbackMeansRowsJustLeave() {
        val t = Term(rows = 2, scrollback = 0)
        for (i in 1..5) t.feed("l$i\r\n")
        assertEquals(0, t.em.historySize)
        assertEquals(listOf("l5", ""), t.text)
    }

    @Test
    fun clearingTheScrollbackWithEd3() {
        val t = Term(rows = 2)
        for (i in 1..5) t.feed("l$i\r\n")
        assertTrue(t.em.historySize > 0)
        t.feed("${CSI}3J")
        assertEquals(0, t.em.historySize)
    }

    @Test
    fun scrollRegionKeepsTheRowsOutsideStill() {
        val t = Term(rows = 5)
        t.feed("top\r\n1\r\n2\r\n3\r\nbottom")
        t.feed("${CSI}2;4r${CSI}4;1H\n\n")
        assertEquals(listOf("top", "3", "", "", "bottom"), t.text)
        assertEquals(0, t.em.historySize)
    }

    @Test
    fun reverseIndexAtTheTopOfTheRegionScrollsDown() {
        val t = Term(rows = 4)
        t.feed("a\r\nb\r\nc\r\nd${CSI}2;3r${CSI}2;1H${ESC}M")
        assertEquals(listOf("a", "", "b", "d"), t.text)
    }

    @Test
    fun scrollUpAndDownSequences() {
        val t = Term(rows = 4).feed("a\r\nb\r\nc\r\nd${CSI}2S")
        assertEquals(listOf("c", "d", "", ""), t.text)
        t.feed("${CSI}1T")
        assertEquals(listOf("", "c", "d", ""), t.text)
    }

    @Test
    fun originModeCountsFromTheRegion() {
        val t = Term(rows = 6).feed("${CSI}3;5r${CSI}?6h${CSI}1;1Hx")
        assertEquals('x', t.row(2)[0])
        t.feed("${CSI}?6l${CSI}1;1Hy")
        assertEquals('y', t.row(0)[0])
    }

    @Test
    fun insertAndDeleteLines() {
        val t = Term(rows = 5).feed("a\r\nb\r\nc\r\nd\r\ne${CSI}2;1H${CSI}2L")
        assertEquals(listOf("a", "", "", "b", "c"), t.text)
        t.feed("${CSI}2M")
        assertEquals(listOf("a", "b", "c", "", ""), t.text)
    }

    @Test
    fun insertAndDeleteCharacters() {
        val t = Term(cols = 10).feed("abcdef${CSI}1;3H${CSI}2@")
        assertEquals("ab  cdef", t.row(0))
        t.feed("${CSI}3P")
        assertEquals("abdef", t.row(0))
        val u = Term(cols = 10).feed("abcdef${CSI}1;3H${CSI}3X")
        assertEquals("ab   f", u.row(0))
    }

    @Test
    fun insertModeShiftsTheLine() {
        val t = Term(cols = 10).feed("abcd\r${CSI}4hXY")
        assertEquals("XYabcd", t.row(0))
    }

    @Test
    fun repeatsTheLastCharacter() {
        val t = Term().feed("a${CSI}3b")
        assertEquals("aaaa", t.row(0))
    }

    @Test
    fun savesAndRestoresTheCursor() {
        val t = Term().feed("${CSI}2;3H${CSI}31m${ESC}7${CSI}5;5H${CSI}0m${ESC}8x")
        assertEquals('x', t.row(1)[2])
        assertEquals(TermColor.indexed(1), t.cell(2, 1).fg)
    }

    @Test
    fun csiSAndUSaveAndRestoreToo() {
        val t = Term().feed("${CSI}2;3H${CSI}s${CSI}5;5H${CSI}ux")
        assertEquals('x', t.row(1)[2])
    }

    @Test
    fun lineDrawingCharacterSet() {
        val t = Term().feed("${ESC}(0lqk${ESC}(Blqk")
        assertEquals("┌─┐lqk", t.row(0))
    }

    @Test
    fun shiftOutUsesTheSecondSet() {
        val t = Term().feed("${ESC})0\u000Eq\u000Fq")
        assertEquals("─q", t.row(0))
    }

    @Test
    fun screenAlignmentTest() {
        val t = Term(cols = 4, rows = 2).feed("${ESC}#8")
        assertEquals(listOf("EEEE", "EEEE"), t.text)
    }

    @Test
    fun newlineModeAddsTheCarriageReturn() {
        val t = Term().feed("${CSI}20hab\ncd")
        assertEquals(listOf("ab", "cd"), t.text.take(2))
    }

    @Test
    fun indexAndNextLine() {
        val t = Term().feed("ab${ESC}Dc${ESC}Ed")
        assertEquals(listOf("ab", "  c", "d"), t.text.take(3))
    }

    @Test
    fun controlCharactersInsideASequenceStillWork() {
        val t = Term().feed("${CSI}3\u0008;4Hx")
        assertEquals('x', t.row(2)[3])
    }

    @Test
    fun cancelAbortsASequence() {
        val t = Term().feed("a${CSI}31\u0018b")
        assertEquals("ab", t.row(0))
        assertEquals(0, t.cell(1, 0).fg)
    }

    @Test
    fun theBellIsReported() {
        var rings = 0
        val t = Term()
        t.em.onBell = { rings++ }
        t.feed("a\u0007\u0007")
        assertEquals(2, rings)
    }

    @Test
    fun dirtyRowsAreReportedOnce() {
        val t = Term()
        t.em.takeDirty()
        assertEquals(null, t.em.takeDirty())
        t.feed("${CSI}3;1Hx")
        assertEquals(2..2, t.em.takeDirty())
        assertEquals(null, t.em.takeDirty())
        t.feed("a\r\nb\r\nc")
        assertEquals(2..4, t.em.takeDirty())
    }

    @Test
    fun resetClearsTheScreenButNotTheScrollback() {
        val t = Term(rows = 2)
        for (i in 1..4) t.feed("l$i\r\n")
        t.feed("${ESC}c")
        assertTrue(t.text.all { it.isEmpty() })
        assertTrue(t.em.historySize > 0)
        assertFalse(t.em.altActive)
    }

    @Test
    fun randomBytesNeverBreakTheScreen() {
        val rnd = java.util.Random(42)
        val t = Term(cols = 17, rows = 7, scrollback = 20)
        val sequences = listOf("${ESC}[", "${ESC}]", "${ESC}P", ";", ":", "?", "m", "H", "J", "K", "r", "h", "l", "\u001B", "漢", "é", "\n", "\t")
        repeat(300) {
            val b = ByteArray(200)
            rnd.nextBytes(b)
            t.em.feed(b)
            t.feed(sequences[rnd.nextInt(sequences.size)])
            assertTrue(t.em.cursorX in 0 until t.em.cols)
            assertTrue(t.em.cursorY in 0 until t.em.rows)
        }
        t.em.resize(9, 4)
        t.feed("ok")
        assertTrue(t.em.cursorX in 0 until 9)
    }
}
