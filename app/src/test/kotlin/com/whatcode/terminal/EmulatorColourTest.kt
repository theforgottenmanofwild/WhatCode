package com.whatcode.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmulatorColourTest {

    @Test
    fun sixteenColours() {
        val t = Term().feed("${CSI}31;42mA${CSI}91;102mB")
        assertEquals(TermColor.indexed(1), t.cell(0, 0).fg)
        assertEquals(TermColor.indexed(2), t.cell(0, 0).bg)
        assertEquals(TermColor.indexed(9), t.cell(1, 0).fg)
        assertEquals(TermColor.indexed(10), t.cell(1, 0).bg)
    }

    @Test
    fun colours256InTheSemicolonForm() {
        val t = Term().feed("${CSI}38;5;200;48;5;17mx")
        assertEquals(TermColor.indexed(200), t.cell(0, 0).fg)
        assertEquals(TermColor.indexed(17), t.cell(0, 0).bg)
    }

    @Test
    fun colours256InTheColonForm() {
        val t = Term().feed("${CSI}38:5:200mx${CSI}48:5:17my")
        assertEquals(TermColor.indexed(200), t.cell(0, 0).fg)
        assertEquals(TermColor.indexed(17), t.cell(1, 0).bg)
    }

    @Test
    fun trueColourInTheSemicolonForm() {
        val t = Term().feed("${CSI}38;2;10;20;30;48;2;200;100;50mx")
        assertEquals(TermColor.rgb(10, 20, 30), t.cell(0, 0).fg)
        assertEquals(TermColor.rgb(200, 100, 50), t.cell(0, 0).bg)
        assertEquals(TermColor.TAG_RGB, TermColor.tag(t.cell(0, 0).fg))
    }

    @Test
    fun trueColourInTheColonFormWithAndWithoutTheColourSpace() {
        val t = Term().feed("${CSI}38:2::10:20:30mx${CSI}48:2:200:100:50my")
        assertEquals(TermColor.rgb(10, 20, 30), t.cell(0, 0).fg)
        assertEquals(TermColor.rgb(200, 100, 50), t.cell(1, 0).bg)
    }

    @Test
    fun parametersAfterAColourStillApply() {
        val t = Term().feed("${CSI}38;5;9;1;4mx${CSI}38:2::1:2:3;1mx")
        assertEquals(TermColor.indexed(9), t.cell(0, 0).fg)
        assertTrue(t.cell(0, 0).has(Attr.BOLD))
        assertTrue(t.cell(0, 0).has(Attr.UNDERLINE))
        assertEquals(TermColor.rgb(1, 2, 3), t.cell(1, 0).fg)
        assertTrue(t.cell(1, 0).has(Attr.BOLD))
    }

    @Test
    fun brokenColoursAreIgnoredWithoutHarm() {
        val t = Term().feed("${CSI}38;5mx${CSI}38;2;1;2mx${CSI}38mx${CSI}1mx")
        assertEquals(0, t.cell(0, 0).fg)
        assertEquals(0, t.cell(1, 0).fg)
        assertTrue(t.cell(3, 0).has(Attr.BOLD))
    }

    @Test
    fun outOfRangeValuesAreClamped() {
        val t = Term().feed("${CSI}38;5;999mx${CSI}38;2;999;0;0my")
        assertEquals(TermColor.indexed(255), t.cell(0, 0).fg)
        assertEquals(TermColor.rgb(255, 0, 0), t.cell(1, 0).fg)
    }

    @Test
    fun defaultColoursComeBack() {
        val t = Term().feed("${CSI}31;42mx${CSI}39;49my")
        assertEquals(0, t.cell(1, 0).fg)
        assertEquals(0, t.cell(1, 0).bg)
    }

    @Test
    fun styles() {
        val t = Term().feed("${CSI}1;2;3;5;7;8;9mx")
        val c = t.cell(0, 0)
        for (f in listOf(Attr.BOLD, Attr.DIM, Attr.ITALIC, Attr.BLINK, Attr.INVERSE, Attr.HIDDEN, Attr.STRIKE)) assertTrue(c.has(f))
        t.feed("${CSI}22;23;25;27;28;29my")
        assertEquals(0, t.cell(1, 0).attr)
    }

    @Test
    fun underlineStyles() {
        val t = Term().feed("${CSI}4mx${CSI}4:3my${CSI}21mz${CSI}4:4mw${CSI}4:5mv${CSI}4:2mu${CSI}4:0mt${CSI}24ms")
        assertTrue(t.cell(0, 0).has(Attr.UNDERLINE))
        assertTrue(t.cell(1, 0).has(Attr.CURLY_UNDERLINE))
        assertFalse(t.cell(1, 0).has(Attr.UNDERLINE))
        assertTrue(t.cell(2, 0).has(Attr.DOUBLE_UNDERLINE))
        assertTrue(t.cell(3, 0).has(Attr.DOTTED_UNDERLINE))
        assertTrue(t.cell(4, 0).has(Attr.DASHED_UNDERLINE))
        assertTrue(t.cell(5, 0).has(Attr.DOUBLE_UNDERLINE))
        assertFalse(t.cell(6, 0).has(Attr.ANY_UNDERLINE))
        assertFalse(t.cell(7, 0).has(Attr.ANY_UNDERLINE))
    }

    @Test
    fun resetWithZeroOrNothing() {
        val t = Term().feed("${CSI}1;31mx${CSI}my${CSI}1;31mz${CSI}0mw${CSI}1;31m${CSI};mv")
        assertEquals(0, t.cell(1, 0).attr)
        assertEquals(0, t.cell(1, 0).fg)
        assertEquals(0, t.cell(3, 0).attr)
        assertEquals(0, t.cell(4, 0).attr)
    }

    @Test
    fun theUnderlineColourIsAcceptedAndIgnored() {
        val t = Term().feed("${CSI}58:2::255:0:0mx${CSI}58;5;3my${CSI}59mz")
        assertEquals(0, t.cell(0, 0).fg)
        assertEquals("xyz", t.row(0))
    }

    @Test
    fun cubeAndGreyColours() {
        assertEquals(0x000000, TermColor.cubeColor(16))
        assertEquals(0xFFFFFF, TermColor.cubeColor(231))
        assertEquals(0x5F0000, TermColor.cubeColor(52))
        assertEquals(0x080808, TermColor.cubeColor(232))
        assertEquals(0xEEEEEE, TermColor.cubeColor(255))
    }
}
