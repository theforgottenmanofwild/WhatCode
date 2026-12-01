package com.whatcode.processes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessRegistryTest {

    private val files = HashMap<String, String>()
    private var clock = 0L
    private val registry = ProcessRegistry(ProcFiles { files[it] }, { clock }, { clock += it })

    private fun stat(pid: Int, comm: String, ticks: Long) =
        "$pid ($comm) S 1 1 1 0 -1 4194560 100 0 0 0 1 1 0 0 20 0 3 0 $ticks 1000 500 18446744073709551615 0 0 0"

    private fun live(pid: Int, ticks: Long, rssKb: Long = 2048, comm: String = "node") {
        files["/proc/$pid/stat"] = stat(pid, comm, ticks)
        files["/proc/$pid/status"] = "Name:\t$comm\nVmRSS:\t   $rssKb kB\n"
    }

    private fun die(pid: Int) {
        files.remove("/proc/$pid/stat")
        files.remove("/proc/$pid/status")
    }

    /** Ends only after [endsAfterTerminate] says so; kill always ends it. */
    private inner class Fake(val pid: Int, val obeysTerminate: Boolean = true, val canRestart: Boolean = false) : ProcessController {
        var alive = true
        var terminated = 0
        var killed = 0
        var restarted = 0
        override fun terminate() {
            terminated++
            if (obeysTerminate) { alive = false; die(pid) }
        }
        override fun kill() {
            killed++
            alive = false
            die(pid)
        }
        override fun isAlive() = alive
        override fun restart(): Boolean { restarted++; return canRestart }
        override fun log(): String? = "log of $pid"
    }

    private fun info(id: String, pid: Int, ticks: Long, kind: Kind = Kind.LANGUAGE_SERVER, busy: Boolean = false) =
        ProcessInfo(id, kind, id, "project", Identity(pid, ticks), 0, Status.RUNNING, hasLog = true, busy = busy)

    private fun add(id: String, pid: Int, ticks: Long, kind: Kind = Kind.LANGUAGE_SERVER, c: Fake = Fake(pid), busy: Boolean = false): Fake {
        live(pid, ticks)
        registry.register(id, c) { info(id, pid, ticks, kind, busy) }
        return c
    }

    @Test
    fun theStartTimeIsReadEvenWhenTheNameHasSpacesAndBrackets() {
        assertEquals(777L, ProcFiles.parseStartTicks(stat(5, "my (odd) name", 777)))
        assertNull(ProcFiles.parseStartTicks("garbage"))
        assertEquals(2048L, ProcFiles.parseRssKb("Name:\tx\nVmRSS:\t   2048 kB\n"))
        assertNull(ProcFiles.parseRssKb("Name:\tx\n"))
    }

    @Test
    fun theSnapshotShowsMemoryAndMarksAVanishedProcessStopped() {
        add("a", 100, 10)
        add("b", 200, 20)
        live(100, 10, rssKb = 5000)
        die(200)
        val s = registry.snapshot().associateBy { it.id }
        assertEquals(5000L, s.getValue("a").memoryKb)
        assertEquals(Status.RUNNING, s.getValue("a").status)
        assertEquals(Status.STOPPED, s.getValue("b").status)
    }

    @Test
    fun aPolitelyEndedProcessIsStoppedWithoutForce() {
        val c = add("a", 100, 10)
        assertEquals(StopResult.STOPPED, registry.stop("a"))
        assertEquals(1, c.terminated)
        assertEquals(0, c.killed)
    }

    @Test
    fun aProcessThatIgnoresTheRequestIsForcedAfterTheWait() {
        val c = add("a", 100, 10, c = Fake(100, obeysTerminate = false))
        assertEquals(StopResult.FORCED, registry.stop("a", graceMs = 1_000))
        assertEquals(1, c.killed)
        assertTrue("it waited the grace time first", clock >= 1_000)
    }

    @Test
    fun aNumberHandedToAnotherProcessIsNeverSignalled() {
        val c = add("a", 100, 10)
        // The registered process ended and the system gave number 100 to something else.
        live(100, ticks = 99999)
        assertEquals(StopResult.GONE, registry.stop("a"))
        assertEquals(StopResult.GONE, registry.forceStop("a"))
        assertEquals(0, c.terminated)
        assertEquals(0, c.killed)
    }

    @Test
    fun whatTheAppDidNotStartIsNotManaged() {
        live(300, 30)
        assertEquals(StopResult.NOT_MANAGED, registry.stop("system"))
        assertEquals(StopResult.NOT_MANAGED, registry.forceStop("system"))
        assertFalse(registry.restart("system"))
        assertTrue(registry.snapshot().isEmpty())
    }

    @Test
    fun restartAndLogGoToTheOwner() {
        val c = add("a", 100, 10, c = Fake(100, canRestart = true))
        assertTrue(registry.restart("a"))
        assertEquals(1, c.restarted)
        assertEquals("log of 100", registry.log("a"))
        assertNull(registry.log("nope"))
    }

    @Test
    fun theGoServersListIsMergedWithoutDuplicatesAndTheAppKeepsItsOwnNames() {
        live(100, 10)
        live(400, 40)
        registry.register("ls", Fake(100)) { info("ls", 100, 10).copy(identity = null, name = "gopls") }
        val goFake = Fake(400)
        registry.setRemote(object : ProcessRegistry.Remote {
            override fun list() = listOf(info("ls", 100, 10).copy(name = "from go"), info("go:sess1", 400, 40, Kind.TERMINAL))
            override fun controller(id: String) = if (id == "go:sess1") goFake else null
        })
        val s = registry.snapshot()
        assertEquals(2, s.size)
        val ls = s.first { it.id == "ls" }
        assertEquals("gopls", ls.name)
        assertEquals("the number comes from the Go server", 100, ls.identity?.pid)
        assertEquals(StopResult.STOPPED, registry.stop("go:sess1"))
        assertEquals(1, goFake.terminated)
    }

    @Test
    fun stopAllEndsTheTerminalServerLast() {
        val order = ArrayList<String>()
        fun fake(pid: Int, id: String) = object : ProcessController {
            var alive = true
            override fun terminate() { order.add(id); alive = false; die(pid) }
            override fun kill() {}
            override fun isAlive() = alive
        }
        live(1, 1); live(2, 2); live(3, 3)
        registry.register("srv", fake(1, "srv")) { info("srv", 1, 1, Kind.TERMINAL_SERVER) }
        registry.register("ls", fake(2, "ls")) { info("ls", 2, 2) }
        registry.register("inst", fake(3, "inst")) { info("inst", 3, 3, Kind.INSTALL) }
        val r = registry.stopAll()
        assertEquals("srv", order.last())
        assertEquals(3, r.size)
        assertTrue(r.values.all { it == StopResult.STOPPED })
    }

    @Test
    fun aTerminalWithARunningCommandNeedsTheStrongerQuestion() {
        add("ls", 100, 10)
        assertFalse(registry.needsStrongConfirm())
        add("t1", 200, 20, Kind.TERMINAL, busy = false)
        assertFalse(registry.needsStrongConfirm())
        add("t2", 300, 30, Kind.TERMINAL, busy = true)
        assertTrue(registry.needsStrongConfirm())
        assertFalse("stopping only the language server is harmless", registry.needsStrongConfirm(registry.snapshot().filter { it.id == "ls" }))
        assertTrue(registry.needsStrongConfirm(registry.snapshot().filter { it.id == "t2" }))
    }

    @Test
    fun theStoppingStateIsShownWhileItWaitsAndTheListenerIsTold() {
        var seenStopping = false
        var told = 0
        val c = object : ProcessController {
            override fun terminate() { seenStopping = registry.snapshot().first().status == Status.STOPPING }
            override fun kill() { die(100) }
            override fun isAlive() = files.containsKey("/proc/100/stat")
        }
        live(100, 10)
        registry.register("a", c) { info("a", 100, 10) }
        registry.onChange = { told++ }
        registry.stop("a", graceMs = 200)
        assertTrue(seenStopping)
        assertTrue(told >= 2)
    }
}
