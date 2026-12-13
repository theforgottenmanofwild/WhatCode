package com.whatcode.keys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyCommandsTest {

    private val builtin = KeyLayout.BUILTIN.map { it.first }

    @Test
    fun theKeysLeftOutAreRealKeys() {
        assertEquals(emptyList<String>(), KeyCommands.NOT_COMMANDS.filter { it !in builtin })
    }

    @Test
    fun theKeysWithAShortcutAreRealKeys() {
        assertEquals(emptyList<String>(), KeyCommands.SHORTCUTS.keys.filter { it !in builtin })
    }

    @Test
    fun anActionWithoutAKeyDoesNotShareAnIdWithAKeyOrAnotherAction() {
        val ids = KeyCommands.EXTRA.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(emptyList<String>(), ids.filter { it in builtin })
    }

    @Test
    fun everyActionWithoutAKeyHasATitleAndAShortcutLabel() {
        for (e in KeyCommands.EXTRA) {
            assertTrue(e.id, e.title.isNotBlank())
            assertTrue(e.id, e.label.startsWith("Ctrl+"))
        }
    }

    @Test
    fun noShortcutIsShownForTwoCommands() {
        val labels = KeyCommands.SHORTCUTS.values + KeyCommands.EXTRA.map { it.label }
        assertEquals(emptyList<String>(), labels.groupBy { it }.filter { it.value.size > 1 }.keys.toList())
    }

    @Test
    fun theShortcutOfThePaletteIsNotUsedByACommand() {
        val labels = KeyCommands.SHORTCUTS.values + KeyCommands.EXTRA.map { it.label }
        assertTrue("Ctrl+Shift+P" !in labels)
    }
}
