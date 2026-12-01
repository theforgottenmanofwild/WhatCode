package com.whatcode.processes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessTextTest {

    @Test
    fun timesAndSizesAreWrittenShortly() {
        assertEquals("5 s", ProcessText.running(0, 5_000))
        assertEquals("2 min 3 s", ProcessText.running(0, 123_000))
        assertEquals("1 h 1 min", ProcessText.running(0, 3_660_000))
        assertEquals("memory unknown", ProcessText.memory(null))
        assertEquals("2 MB", ProcessText.memory(2048))
    }

    @Test
    fun aRowSaysWhetherACommandRunsAndItsNumber() {
        val p = ProcessInfo("session:a", Kind.TERMINAL, "sh", "/p", Identity(7, 1), 0, Status.RUNNING, 10, busy = true, checkedByServer = true)
        val text = ProcessText.details(p, 1000)
        assertTrue("a command is running" in text && "PID 7" in text)
    }

    @Test
    fun aRowTheServerChecksIsNotDroppedWhenProcCannotBeRead() {
        val row = ProcessInfo("job:x", Kind.LANGUAGE_SERVER, "x", "/p", Identity(7, 1), 0, Status.RUNNING, 10, checkedByServer = true)
        val registry = ProcessRegistry(ProcFiles { null })
        registry.setRemote(object : ProcessRegistry.Remote {
            override fun list() = listOf(row)
            override fun controller(id: String): ProcessController? = null
        })
        assertEquals(Status.RUNNING, registry.snapshot().single().status)
    }
}
