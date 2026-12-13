package com.whatcode.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BreakpointsTest {

    @Test
    fun togglesAndSurvivesBeingWrittenDown() {
        val b = Breakpoints()
        b.toggle("/p/a.py", 5)
        b.toggle("/p/a.py", 2)
        b.toggle("/p/b.js", 1)
        b.toggle("/p/b.js", 1)
        assertEquals(mapOf("/p/a.py" to listOf(2, 5)), b.all())
        assertEquals(listOf(2, 5), Breakpoints.read(b.write()).lines("/p/a.py"))
    }

    @Test
    fun movesWithTheLines() {
        assertEquals(listOf(2, 8), Breakpoints.shift(listOf(2, 6), line = 4, removed = 0, added = 2, atStart = false))
        assertEquals(listOf(2, 4), Breakpoints.shift(listOf(2, 4, 6), line = 3, removed = 2, added = 0, atStart = false))
        assertEquals(listOf(5), Breakpoints.shift(listOf(4), line = 4, removed = 0, added = 1, atStart = true))
        assertEquals(listOf(4), Breakpoints.shift(listOf(4), line = 4, removed = 0, added = 1, atStart = false))
    }

    @Test
    fun picksTheDebuggerByTheFilesName() {
        assertEquals(DebugAdapter.PYTHON, DebugAdapter.forFile("/p/a.PY"))
        assertEquals(DebugAdapter.NODE, DebugAdapter.forFile("/p/x.mjs"))
        assertNull(DebugAdapter.forFile("/p.py/readme"))
        assertEquals(40363, DebugAdapter.port("Debug server listening at 127.0.0.1:40363"))
        assertNull(DebugAdapter.port("something else"))
    }
}
