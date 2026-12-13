package com.whatcode.adaptive

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareShortcutsTest {

    @Test
    fun noTwoShortcutsShareKeys() {
        val chords = HardwareShortcuts.ALL.map { it.chord }
        assertEquals(chords.toSet().size, chords.size)
    }

    @Test
    fun noShortcutTakesAKeyTheEditorOrTheTerminalAlreadyUses() {
        for (s in HardwareShortcuts.ALL) {
            val c = s.chord
            // The key bar ignores Shift and answers every Ctrl+key without Alt.
            if (c.ctrl && !c.alt) assertFalse(c.label(), c.key in HardwareShortcuts.TAKEN_CTRL_KEYS)
            // The key bar refuses every chord with Alt, so these are free in the editor.
            assertTrue(c.label(), c.ctrl || c.alt || c.key.startsWith("F"))
        }
    }

    @Test
    fun theOnlyPlainAltShortcutsAreTheTabNumbers() {
        for (s in HardwareShortcuts.ALL.filter { it.chord.alt && !it.chord.ctrl }) {
            assertTrue(s.target is Target.Tab)
            assertTrue(s.chord.key in "123456789")
        }
    }

    @Test
    fun theTerminalKeepsItsFKeys() {
        for (s in HardwareShortcuts.ALL.filter { it.chord.key.startsWith("F") && !it.chord.ctrl }) {
            assertEquals(s.chord.label(), Where.EDITOR, s.where)
        }
    }

    @Test
    fun noShortcutIsTheCommandPaletteOrTheTerminalPanel() {
        assertNull(HardwareShortcuts.find(Chord("P", ctrl = true, shift = true)))
        assertNull(HardwareShortcuts.find(Chord("`", ctrl = true)))
    }

    @Test
    fun theKeyBarTakesNoKeyTheListLeavesOut() {
        val dir = listOf("src/main/kotlin", "app/src/main/kotlin").map { File(it) }.first { it.isDirectory }
        val source = File(dir, "com/whatcode/keys/KeyBar.kt").readText()
        val body = source.substringAfter("fun shortcut(").substringBefore("fun onTypedChar")
        val keys = Regex("""^\s*((?:'(?:\\.|[^'])+'(?:,\s*)?)+)\s*->""", RegexOption.MULTILINE).findAll(body)
            .flatMap { Regex("""'((?:\\.|[^'])+)'""").findAll(it.groupValues[1]).map { m -> m.groupValues[1] } }
            .map {
                when (it) {
                    "\\n" -> "ENTER"
                    "\\t" -> "TAB"
                    " " -> "SPACE"
                    else -> it.uppercase()
                }
            }.toList()
        assertTrue("found only ${keys.size} keys", keys.size > 30)
        for (k in keys) assertTrue("KeyBar uses Ctrl+$k; add it to TAKEN_CTRL_KEYS", k in HardwareShortcuts.TAKEN_CTRL_KEYS)
    }

    @Test
    fun theLabelOfACommandIsItsKeys() {
        assertEquals("F5", HardwareShortcuts.labelFor("menu.run"))
        assertEquals("Shift+F11", HardwareShortcuts.labelFor("menu.debug.out"))
        assertEquals("Ctrl+Alt+F", HardwareShortcuts.labelFor("panel.SEARCH"))
        assertNull(HardwareShortcuts.labelFor("menu.save"))
    }

    @Test
    fun chordsReadTheModifiersOfAKeyEvent() {
        val f = android.view.KeyEvent.KEYCODE_F
        val ctrlAlt = android.view.KeyEvent.META_CTRL_ON or android.view.KeyEvent.META_ALT_LEFT_ON or android.view.KeyEvent.META_ALT_ON
        assertEquals(Chord("F", ctrl = true, alt = true), Chord.of(f, ctrlAlt))
        assertEquals(Chord("F5", shift = true), Chord.of(android.view.KeyEvent.KEYCODE_F5, android.view.KeyEvent.META_SHIFT_ON))
        assertEquals(Chord("7"), Chord.of(android.view.KeyEvent.KEYCODE_7, 0))
        assertNull(Chord.of(android.view.KeyEvent.KEYCODE_ENTER, 0))
    }

    @Test
    fun rightAltAndMetaAreNotShortcuts() {
        val altGr = android.view.KeyEvent.META_ALT_RIGHT_ON or android.view.KeyEvent.META_ALT_ON
        assertNull(Chord.of(android.view.KeyEvent.KEYCODE_7, altGr))
        assertNull(Chord.of(android.view.KeyEvent.KEYCODE_F, android.view.KeyEvent.META_META_ON))
    }

    @Test
    fun routingFollowsWhereTheKeyIsPressed() {
        val f5 = Chord("F5")
        assertEquals(Routed.RunCommand("menu.run"), ShortcutRouter.route(f5, editorShowing = true, terminalFocused = false, tabCount = 1))
        assertEquals(Routed.Ignore, ShortcutRouter.route(f5, editorShowing = true, terminalFocused = true, tabCount = 1))
        assertEquals(Routed.Ignore, ShortcutRouter.route(f5, editorShowing = false, terminalFocused = false, tabCount = 1))
        val search = Chord("F", ctrl = true, alt = true)
        assertEquals(Routed.RunCommand("panel.SEARCH"), ShortcutRouter.route(search, editorShowing = false, terminalFocused = true, tabCount = 1))
        assertNotNull(HardwareShortcuts.find(search))
    }

    @Test
    fun altAndANumberShowsThatTab() {
        fun route(n: Int, tabs: Int) = ShortcutRouter.route(Chord(n.toString(), alt = true), true, false, tabs)
        assertEquals(Routed.ShowTab(1), route(2, 3))
        assertEquals(Routed.Ignore, route(4, 3))
        assertEquals(Routed.ShowTab(2), route(9, 3))
        assertEquals(Routed.Ignore, route(1, 1))
    }

    @Test
    fun anUnknownChordIsIgnored() {
        assertEquals(Routed.Ignore, ShortcutRouter.route(Chord("Q", ctrl = true), true, false, 3))
    }
}
