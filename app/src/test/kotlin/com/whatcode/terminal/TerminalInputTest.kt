package com.whatcode.terminal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyEncoderTest {

    private fun s(b: ByteArray) = String(b, Charsets.UTF_8)

    @Test
    fun arrowsInBothCursorModes() {
        assertEquals("\u001B[A", s(KeyEncoder.key(TermKey.UP)))
        assertEquals("\u001B[B", s(KeyEncoder.key(TermKey.DOWN)))
        assertEquals("\u001B[C", s(KeyEncoder.key(TermKey.RIGHT)))
        assertEquals("\u001B[D", s(KeyEncoder.key(TermKey.LEFT)))
        assertEquals("\u001BOA", s(KeyEncoder.key(TermKey.UP, appCursor = true)))
        assertEquals("\u001BOD", s(KeyEncoder.key(TermKey.LEFT, appCursor = true)))
    }

    @Test
    fun modifiedArrowsUseTheNumberForm() {
        assertEquals("\u001B[1;2A", s(KeyEncoder.key(TermKey.UP, Mods.SHIFT)))
        assertEquals("\u001B[1;3C", s(KeyEncoder.key(TermKey.RIGHT, Mods.ALT)))
        assertEquals("\u001B[1;5D", s(KeyEncoder.key(TermKey.LEFT, Mods.CTRL, appCursor = true)))
        assertEquals("\u001B[1;6B", s(KeyEncoder.key(TermKey.DOWN, Mods.CTRL or Mods.SHIFT)))
        assertEquals("\u001B[1;8A", s(KeyEncoder.key(TermKey.UP, Mods.CTRL or Mods.ALT or Mods.SHIFT)))
        assertEquals("\u001B[1;9A", s(KeyEncoder.key(TermKey.UP, Mods.META)))
    }

    @Test
    fun homeEndAndTheTildeKeys() {
        assertEquals("\u001B[H", s(KeyEncoder.key(TermKey.HOME)))
        assertEquals("\u001B[F", s(KeyEncoder.key(TermKey.END)))
        assertEquals("\u001BOH", s(KeyEncoder.key(TermKey.HOME, appCursor = true)))
        assertEquals("\u001B[2~", s(KeyEncoder.key(TermKey.INSERT)))
        assertEquals("\u001B[3~", s(KeyEncoder.key(TermKey.DELETE)))
        assertEquals("\u001B[5~", s(KeyEncoder.key(TermKey.PAGE_UP)))
        assertEquals("\u001B[6~", s(KeyEncoder.key(TermKey.PAGE_DOWN)))
        assertEquals("\u001B[3;5~", s(KeyEncoder.key(TermKey.DELETE, Mods.CTRL)))
        assertEquals("\u001B[5;2~", s(KeyEncoder.key(TermKey.PAGE_UP, Mods.SHIFT)))
    }

    @Test
    fun functionKeys() {
        val expected = listOf(
            "\u001BOP", "\u001BOQ", "\u001BOR", "\u001BOS", "\u001B[15~", "\u001B[17~", "\u001B[18~", "\u001B[19~",
            "\u001B[20~", "\u001B[21~", "\u001B[23~", "\u001B[24~",
        )
        val keys = listOf(
            TermKey.F1, TermKey.F2, TermKey.F3, TermKey.F4, TermKey.F5, TermKey.F6, TermKey.F7, TermKey.F8,
            TermKey.F9, TermKey.F10, TermKey.F11, TermKey.F12,
        )
        keys.forEachIndexed { i, k -> assertEquals(expected[i], s(KeyEncoder.key(k))) }
        assertEquals("\u001B[1;2P", s(KeyEncoder.key(TermKey.F1, Mods.SHIFT)))
        assertEquals("\u001B[15;5~", s(KeyEncoder.key(TermKey.F5, Mods.CTRL)))
        assertEquals("\u001B[24;3~", s(KeyEncoder.key(TermKey.F12, Mods.ALT)))
    }

    @Test
    fun enterTabEscapeAndBackspace() {
        assertEquals("\r", s(KeyEncoder.key(TermKey.ENTER)))
        assertEquals("\t", s(KeyEncoder.key(TermKey.TAB)))
        assertEquals("\u001B[Z", s(KeyEncoder.key(TermKey.TAB, Mods.SHIFT)))
        assertEquals("\u001B", s(KeyEncoder.key(TermKey.ESCAPE)))
        assertEquals("\u007F", s(KeyEncoder.key(TermKey.BACKSPACE)))
        assertEquals("\u0008", s(KeyEncoder.key(TermKey.BACKSPACE, Mods.CTRL)))
        assertEquals("\u001B\u007F", s(KeyEncoder.key(TermKey.BACKSPACE, Mods.ALT)))
        assertEquals("\u001B\r", s(KeyEncoder.key(TermKey.ENTER, Mods.ALT)))
    }

    @Test
    fun theKeypad() {
        assertEquals("5", s(KeyEncoder.key(TermKey.KP_5)))
        assertEquals("+", s(KeyEncoder.key(TermKey.KP_PLUS)))
        assertEquals("\r", s(KeyEncoder.key(TermKey.KP_ENTER)))
        assertEquals("\u001BOu", s(KeyEncoder.key(TermKey.KP_5, appKeypad = true)))
        assertEquals("\u001BOp", s(KeyEncoder.key(TermKey.KP_0, appKeypad = true)))
        assertEquals("\u001BOM", s(KeyEncoder.key(TermKey.KP_ENTER, appKeypad = true)))
        assertEquals("\u001BOn", s(KeyEncoder.key(TermKey.KP_DOT, appKeypad = true)))
        assertEquals("\u001BOl", s(KeyEncoder.key(TermKey.KP_PLUS, appKeypad = true)))
    }

    @Test
    fun controlLetters() {
        assertArrayEquals(byteArrayOf(3), KeyEncoder.text("c", ctrl = true))
        assertArrayEquals(byteArrayOf(3), KeyEncoder.text("C", ctrl = true))
        assertArrayEquals(byteArrayOf(1), KeyEncoder.text("a", ctrl = true))
        assertArrayEquals(byteArrayOf(26), KeyEncoder.text("z", ctrl = true))
        assertArrayEquals(byteArrayOf(0), KeyEncoder.text(" ", ctrl = true))
        assertArrayEquals(byteArrayOf(0), KeyEncoder.text("@", ctrl = true))
        assertArrayEquals(byteArrayOf(0x1B), KeyEncoder.text("[", ctrl = true))
        assertArrayEquals(byteArrayOf(0x1C), KeyEncoder.text("\\", ctrl = true))
        assertArrayEquals(byteArrayOf(0x1D), KeyEncoder.text("]", ctrl = true))
        assertArrayEquals(byteArrayOf(0x1E), KeyEncoder.text("^", ctrl = true))
        assertArrayEquals(byteArrayOf(0x1F), KeyEncoder.text("_", ctrl = true))
        assertArrayEquals(byteArrayOf(0x7F), KeyEncoder.text("?", ctrl = true))
    }

    @Test
    fun controlWithOtherCharactersSendsThemAsTyped() {
        assertEquals("é", s(KeyEncoder.text("é", ctrl = true)))
        assertEquals("%", s(KeyEncoder.text("%", ctrl = true)))
        assertEquals("abc", s(KeyEncoder.text("abc", ctrl = true)))
    }

    @Test
    fun altPutsEscapeInFront() {
        assertEquals("\u001Bx", s(KeyEncoder.text("x", alt = true)))
        assertArrayEquals(byteArrayOf(0x1B, 3), KeyEncoder.text("c", ctrl = true, alt = true))
        assertEquals("", s(KeyEncoder.text("", alt = true)))
    }

    @Test
    fun plainTextIsUtf8() {
        assertArrayEquals("héllo 漢😀".toByteArray(), KeyEncoder.text("héllo 漢😀"))
    }

    @Test
    fun pasteTurnsLineBreaksIntoCarriageReturns() {
        assertEquals("a\rb\rc", s(KeyEncoder.paste("a\nb\r\nc", false)))
    }

    @Test
    fun bracketedPasteWrapsAndStripsEscapes() {
        assertEquals("\u001B[200~hi\r there\u001B[201~", s(KeyEncoder.paste("hi\n there", true)))
        assertEquals("\u001B[200~x[201~y\u001B[201~", s(KeyEncoder.paste("x\u001B[201~y", true)))
    }

    @Test
    fun focusEvents() {
        assertEquals("\u001B[I", s(KeyEncoder.focus(true)))
        assertEquals("\u001B[O", s(KeyEncoder.focus(false)))
    }

    @Test
    fun modifierNumbers() {
        assertEquals(1, KeyEncoder.modifierCode(Mods.NONE))
        assertEquals(2, KeyEncoder.modifierCode(Mods.SHIFT))
        assertEquals(5, KeyEncoder.modifierCode(Mods.CTRL))
        assertEquals(16, KeyEncoder.modifierCode(Mods.SHIFT or Mods.ALT or Mods.CTRL or Mods.META))
    }
}

class MouseEncoderTest {

    private fun s(b: ByteArray?) = String(b!!, Charsets.ISO_8859_1)

    @Test
    fun sgrPressAndRelease() {
        assertEquals("\u001B[<0;10;5M", s(MouseEncoder.encode(MouseEncoder.LEFT, 10, 5, true, false, 0, sgr = true)))
        assertEquals("\u001B[<0;10;5m", s(MouseEncoder.encode(MouseEncoder.LEFT, 10, 5, false, false, 0, sgr = true)))
        assertEquals("\u001B[<2;1;1M", s(MouseEncoder.encode(MouseEncoder.RIGHT, 1, 1, true, false, 0, sgr = true)))
        assertEquals("\u001B[<1;300;200M", s(MouseEncoder.encode(MouseEncoder.MIDDLE, 300, 200, true, false, 0, sgr = true)))
    }

    @Test
    fun sgrMotionAndModifiers() {
        assertEquals("\u001B[<32;4;6M", s(MouseEncoder.encode(MouseEncoder.LEFT, 4, 6, true, true, 0, sgr = true)))
        assertEquals("\u001B[<4;1;1M", s(MouseEncoder.encode(MouseEncoder.LEFT, 1, 1, true, false, Mods.SHIFT, sgr = true)))
        assertEquals("\u001B[<8;1;1M", s(MouseEncoder.encode(MouseEncoder.LEFT, 1, 1, true, false, Mods.ALT, sgr = true)))
        assertEquals("\u001B[<16;1;1M", s(MouseEncoder.encode(MouseEncoder.LEFT, 1, 1, true, false, Mods.CTRL, sgr = true)))
        assertEquals("\u001B[<28;1;1M", s(MouseEncoder.encode(MouseEncoder.LEFT, 1, 1, true, false, Mods.CTRL or Mods.ALT or Mods.SHIFT, sgr = true)))
    }

    @Test
    fun theWheel() {
        assertEquals("\u001B[<64;2;3M", s(MouseEncoder.encode(MouseEncoder.WHEEL_UP, 2, 3, true, false, 0, sgr = true)))
        assertEquals("\u001B[<65;2;3M", s(MouseEncoder.encode(MouseEncoder.WHEEL_DOWN, 2, 3, true, false, 0, sgr = true)))
        assertEquals("\u001B[M" + (64 + 32).toChar() + (2 + 32).toChar() + (3 + 32).toChar(), s(MouseEncoder.encode(MouseEncoder.WHEEL_UP, 2, 3, true, false, 0, sgr = false)))
    }

    @Test
    fun theOldFormAddsThirtyTwo() {
        assertEquals("\u001B[M" + 32.toChar() + 42.toChar() + 37.toChar(), s(MouseEncoder.encode(MouseEncoder.LEFT, 10, 5, true, false, 0, sgr = false)))
    }

    @Test
    fun theOldFormReleaseDoesNotNameTheButton() {
        assertEquals("\u001B[M" + 35.toChar() + 42.toChar() + 37.toChar(), s(MouseEncoder.encode(MouseEncoder.RIGHT, 10, 5, false, false, 0, sgr = false)))
    }

    @Test
    fun theOldFormStopsAt223() {
        assertEquals("\u001B[M" + 32.toChar() + 255.toChar() + 33.toChar(), s(MouseEncoder.encode(MouseEncoder.LEFT, 223, 1, true, false, 0, sgr = false)))
        assertNull(MouseEncoder.encode(MouseEncoder.LEFT, 224, 1, true, false, 0, sgr = false))
        assertNull(MouseEncoder.encode(MouseEncoder.LEFT, 1, 224, true, false, 0, sgr = false))
    }

    @Test
    fun theUtf8FormReachesFurther() {
        val b = MouseEncoder.encode(MouseEncoder.LEFT, 300, 1, true, false, 0, sgr = false, utf8 = true)!!
        assertEquals("\u001B[M", String(b, 0, 3, Charsets.ISO_8859_1))
        assertEquals(String(charArrayOf(332.toChar())), String(b, 4, 2, Charsets.UTF_8))
    }

    @Test
    fun theUrxvtForm() {
        assertEquals("\u001B[32;10;5M", s(MouseEncoder.encode(MouseEncoder.LEFT, 10, 5, true, false, 0, sgr = false, urxvt = true)))
    }

    @Test
    fun whichEventsEachModeWants() {
        assertFalse(MouseEncoder.wants(0, false, false))
        assertTrue(MouseEncoder.wants(1000, false, true))
        assertFalse(MouseEncoder.wants(1000, true, true))
        assertTrue(MouseEncoder.wants(1002, true, true))
        assertFalse(MouseEncoder.wants(1002, true, false))
        assertTrue(MouseEncoder.wants(1003, true, false))
    }
}
