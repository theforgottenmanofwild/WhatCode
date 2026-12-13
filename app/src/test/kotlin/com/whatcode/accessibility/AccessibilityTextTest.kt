package com.whatcode.accessibility

import org.junit.Assert.assertEquals
import org.junit.Test

class AccessibilityTextTest {

    @Test
    fun onlySmallFixedSizesGrow() {
        assertEquals(48, AccessibilityText.grown(34, 48))
        assertEquals(60, AccessibilityText.grown(60, 48))
        assertEquals(0, AccessibilityText.grown(0, 48))
        assertEquals(-1, AccessibilityText.grown(-1, 48))
        assertEquals(-2, AccessibilityText.grown(-2, 48))
    }

    @Test
    fun aTabSaysItsNameItsPlaceAndWhetherItIsSaved() {
        assertEquals("a.kt, tab 1 of 3", AccessibilityText.tab("a.kt", 0, 3, modified = false))
        assertEquals("b.kt, tab 2 of 2, unsaved changes", AccessibilityText.tab("b.kt", 1, 2, modified = true))
    }

    @Test
    fun theEditorSaysTheLineAndWhatIsOnIt() {
        assertEquals("Editor, line 4", AccessibilityText.editor("", 4, breakpoint = false, stopped = false))
        assertEquals(
            "Editor, a.py, line 2, has a breakpoint, the program is stopped here",
            AccessibilityText.editor("a.py", 2, breakpoint = true, stopped = true),
        )
    }

    @Test
    fun theTerminalIsReadWithoutTheEmptyRowsAtTheEnd() {
        assertEquals("Terminal\n$ ls\n\na  b", AccessibilityText.terminal(listOf("$ ls  ", "", "a  b", "", "   ")))
        assertEquals("Terminal, empty", AccessibilityText.terminal(listOf("", "  ")))
    }
}
