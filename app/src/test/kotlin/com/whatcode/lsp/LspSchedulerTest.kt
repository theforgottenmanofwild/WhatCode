package com.whatcode.lsp

import com.whatcode.lsp.LspScheduler.Callbacks
import com.whatcode.lsp.LspScheduler.Key
import com.whatcode.lsp.LspScheduler.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LspSchedulerTest {

    private class Fake : LspScheduler.Launcher {
        val started = ArrayList<Key>()
        val stopped = ArrayList<Key>()
        val callbacks = HashMap<Key, Callbacks>()
        override fun start(key: Key, spec: ServerSpec, callbacks: Callbacks): LspScheduler.Handle {
            started.add(key)
            this.callbacks[key] = callbacks
            return object : LspScheduler.Handle {
                override fun stop() {
                    stopped.add(key)
                }
            }
        }
    }

    private val ts = ServerSpec("ts", "TypeScript", setOf("TypeScript", "JavaScript"), listOf("tsconfig.json", "package.json"))
    private val eslint = ServerSpec("eslint", "ESLint", setOf("TypeScript", "JavaScript"), listOf("package.json"), priority = 1)
    private val tailwind = ServerSpec("tailwind", "Tailwind", setOf("HTML", "CSS", "TypeScript"), listOf("tailwind.config.*"), priority = 2)
    private val gopls = ServerSpec("gopls", "Go", setOf("Go"), listOf("go.mod"))
    private val css = ServerSpec("css", "CSS", setOf("CSS"))

    /** A small file tree: folder -> names in it. */
    private val tree = HashMap<String, Set<String>>()
    private var clock = 0L
    private var max = 2
    private var idle = 60_000L
    private var lazy = true
    private val off = HashSet<String>()
    private val fake = Fake()

    private fun scheduler(vararg specs: ServerSpec): LspScheduler {
        val list = specs.toList()
        return LspScheduler(
            servers = { list },
            enabled = { it !in off },
            roots = LspRoots({ tree[it] }, "/work"),
            launcher = fake,
            limits = { LspScheduler.Limits(max, idle, lazy) },
            startTimeoutMs = { 10_000 },
            now = { clock },
        )
    }

    private fun project(name: String, vararg files: String) {
        tree["/work/$name"] = files.toSet()
    }

    private fun phase(s: LspScheduler, server: String, root: String) =
        s.statuses().first { it.key == Key(server, root) }.phase

    @Test
    fun aServerStartsOnlyWhenAFileOfItsLanguageIsShownAndTheRootHasAMarker() {
        project("a", "go.mod")
        project("b", "readme.md")
        val s = scheduler(gopls)
        assertTrue(fake.started.isEmpty())
        s.fileShown("u1", "/work/b/main.go", "Go")
        assertTrue("no marker, no server", fake.started.isEmpty())
        s.fileShown("u2", "/work/a/main.go", "Go")
        assertEquals(listOf(Key("gopls", "/work/a")), fake.started)
        s.fileShown("u3", "/work/a/other.go", "Go")
        assertEquals("one process per root", 1, fake.started.size)
    }

    @Test
    fun theRootIsTheNearestFolderAboveTheFileWithAMarker() {
        project("web", "package.json")
        tree["/work/web/src"] = setOf("index.ts")
        val s = scheduler(ts)
        s.fileShown("u", "/work/web/src/index.ts", "TypeScript")
        assertEquals(Key("ts", "/work/web"), fake.started.single())
    }

    @Test
    fun aLanguageThatIsNotTheServersNeverStartsIt() {
        project("a", "go.mod")
        val s = scheduler(gopls)
        s.fileShown("u", "/work/a/notes.md", "Markdown")
        assertTrue(fake.started.isEmpty())
    }

    @Test
    fun aServerWithoutMarkersStartsInTheOpenFolder() {
        val s = scheduler(css)
        s.fileShown("u", "/work/site/a.css", "CSS")
        assertEquals(Key("css", "/work"), fake.started.single())
    }

    @Test
    fun aSwitchedOffServerIsNeverStarted() {
        project("a", "go.mod")
        off.add("gopls")
        val s = scheduler(gopls)
        assertTrue(s.fileShown("u", "/work/a/main.go", "Go").isEmpty())
        assertTrue(fake.started.isEmpty())
    }

    @Test
    fun severalServersServeOneFileInTheOrderOfTheirPriority() {
        project("web", "package.json", "tailwind.config.js")
        max = 3
        val s = scheduler(tailwind, eslint, ts)
        val keys = s.fileShown("u", "/work/web/app.ts", "TypeScript")
        assertEquals(3, keys.size)
        assertEquals(listOf("ts", "eslint", "tailwind"), s.serversFor("u").map { it.key.serverId })
        assertEquals(3, fake.started.size)
    }

    @Test
    fun theLimitIsNeverExceededAndTheNewServerWaitsWhenAllAreInUse() {
        project("a", "go.mod")
        project("b", "package.json")
        project("c", "tailwind.config.js")
        val s = scheduler(gopls, ts, tailwind)
        s.fileShown("1", "/work/a/m.go", "Go")
        s.fileShown("2", "/work/b/i.ts", "TypeScript")
        s.fileShown("3", "/work/c/x.html", "HTML")
        assertEquals(2, fake.started.size)
        assertEquals(Phase.QUEUED, phase(s, "tailwind", "/work/c"))
        s.fileClosed("1")
        assertEquals("the freed server is pushed out and the waiting one starts", Key("tailwind", "/work/c"), fake.started.last())
        assertEquals(Key("gopls", "/work/a"), fake.stopped.single())
        assertEquals(2, fake.started.size - fake.stopped.size)
    }

    @Test
    fun theLeastRecentlyUsedServerWithNoOpenFilesIsPushedOut() {
        project("a", "go.mod")
        project("b", "package.json")
        project("c", "tailwind.config.js")
        val s = scheduler(gopls, ts, tailwind)
        s.fileShown("1", "/work/a/m.go", "Go")
        clock = 1_000
        s.fileShown("2", "/work/b/i.ts", "TypeScript")
        clock = 2_000
        s.fileClosed("2")
        clock = 3_000
        s.fileClosed("1")
        clock = 4_000
        s.fileShown("3", "/work/c/x.html", "HTML")
        assertEquals("ts was used before go", listOf(Key("ts", "/work/b")), fake.stopped)
        assertEquals(Key("tailwind", "/work/c"), fake.started.last())
    }

    @Test
    fun aServerWithOpenFilesIsNeverPushedOut() {
        project("a", "go.mod")
        project("b", "package.json")
        project("c", "tailwind.config.js")
        val s = scheduler(gopls, ts, tailwind)
        s.fileShown("1", "/work/a/m.go", "Go")
        s.fileShown("2", "/work/b/i.ts", "TypeScript")
        s.fileShown("3", "/work/c/x.html", "HTML")
        assertTrue(fake.stopped.isEmpty())
        assertEquals(Phase.QUEUED, phase(s, "tailwind", "/work/c"))
        assertTrue(s.statuses().first { it.phase == Phase.QUEUED }.message!!.contains("2"))
    }

    @Test
    fun aServerIsStoppedAfterItsLastFileHasBeenClosedForTheIdleTime() {
        project("a", "go.mod")
        val s = scheduler(gopls)
        s.fileShown("1", "/work/a/m.go", "Go")
        fake.callbacks[Key("gopls", "/work/a")]!!.ready()
        s.fileClosed("1")
        clock += 59_000
        s.tick()
        assertTrue(fake.stopped.isEmpty())
        clock += 2_000
        s.tick()
        assertEquals(1, fake.stopped.size)
        assertEquals(Phase.STOPPED, phase(s, "gopls", "/work/a"))
    }

    @Test
    fun aServerWithFilesIsNeverStoppedForBeingIdle() {
        project("a", "go.mod")
        val s = scheduler(gopls)
        s.fileShown("1", "/work/a/m.go", "Go")
        fake.callbacks[Key("gopls", "/work/a")]!!.ready()
        clock += 10 * 60_000
        s.tick()
        assertTrue(fake.stopped.isEmpty())
    }

    @Test
    fun anIdleTimeOfZeroStopsAtOnceAndNeverKeepsIt() {
        project("a", "go.mod")
        idle = 0
        var s = scheduler(gopls)
        s.fileShown("1", "/work/a/m.go", "Go")
        fake.callbacks[Key("gopls", "/work/a")]!!.ready()
        s.fileClosed("1")
        assertEquals(1, fake.stopped.size)

        fake.stopped.clear()
        idle = -1
        s = scheduler(gopls)
        s.fileShown("1", "/work/a/m.go", "Go")
        fake.callbacks[Key("gopls", "/work/a")]!!.ready()
        s.fileClosed("1")
        clock += 100 * 3_600_000L
        s.tick()
        assertTrue(fake.stopped.isEmpty())
    }

    @Test
    fun withoutStartingOnlyWhenNeededServersAreKept() {
        project("a", "go.mod")
        lazy = false
        idle = 0
        val s = scheduler(gopls)
        s.fileShown("1", "/work/a/m.go", "Go")
        fake.callbacks[Key("gopls", "/work/a")]!!.ready()
        s.fileClosed("1")
        clock += 3_600_000
        s.tick()
        assertTrue(fake.stopped.isEmpty())
    }

    @Test
    fun switchingAServerOffStopsItAndForgetsItsFiles() {
        project("a", "go.mod")
        val s = scheduler(gopls)
        s.fileShown("1", "/work/a/m.go", "Go")
        off.add("gopls")
        s.settingsChanged()
        assertEquals(1, fake.stopped.size)
        assertTrue(s.statuses().isEmpty())
    }

    @Test
    fun loweringTheLimitPushesOutServersThatAreNotInUse() {
        project("a", "go.mod")
        project("b", "package.json")
        val s = scheduler(gopls, ts)
        s.fileShown("1", "/work/a/m.go", "Go")
        s.fileShown("2", "/work/b/i.ts", "TypeScript")
        s.fileClosed("1")
        max = 1
        s.settingsChanged()
        assertEquals(listOf(Key("gopls", "/work/a")), fake.stopped)
    }

    @Test
    fun aServerThatDoesNotStartInTimeFails() {
        project("a", "go.mod")
        val s = scheduler(gopls)
        s.fileShown("1", "/work/a/m.go", "Go")
        clock += 11_000
        s.tick()
        val st = s.statuses().single()
        assertEquals(Phase.FAILED, st.phase)
        assertTrue(st.message!!.contains("10"))
        assertEquals(1, fake.stopped.size)
    }

    @Test
    fun aServerThatIsReadyIsRunningAndALateReadyOfAStoppedOneIsIgnored() {
        project("a", "go.mod")
        val s = scheduler(gopls)
        s.fileShown("1", "/work/a/m.go", "Go")
        val key = Key("gopls", "/work/a")
        fake.callbacks[key]!!.ready()
        assertEquals(Phase.RUNNING, phase(s, "gopls", "/work/a"))
        val old = fake.callbacks[key]!!
        s.stopServer(key)
        old.ready()
        assertEquals(Phase.STOPPED, phase(s, "gopls", "/work/a"))
    }

    @Test
    fun aCrashIsRestartedAFewTimesThenFailsWithAMessage() {
        project("a", "go.mod")
        val s = scheduler(gopls)
        s.fileShown("1", "/work/a/m.go", "Go")
        val key = Key("gopls", "/work/a")
        repeat(3) {
            fake.callbacks[key]!!.exited("crashed")
            assertEquals(Phase.STARTING, phase(s, "gopls", "/work/a"))
        }
        assertEquals(4, fake.started.size)
        fake.callbacks[key]!!.exited("crashed")
        val st = s.statuses().single()
        assertEquals(Phase.FAILED, st.phase)
        assertTrue(st.message!!.startsWith("crashed"))
        assertEquals(4, fake.started.size)
        s.retry(key)
        assertEquals(5, fake.started.size)
    }

    @Test
    fun crashesLongApartAreNotCountedTogether() {
        project("a", "go.mod")
        val s = scheduler(gopls)
        s.fileShown("1", "/work/a/m.go", "Go")
        val key = Key("gopls", "/work/a")
        repeat(6) {
            clock += 120_000
            fake.callbacks[key]!!.exited("crashed")
            assertEquals(Phase.STARTING, phase(s, "gopls", "/work/a"))
        }
    }

    @Test
    fun aServerThatEndsWithNoFilesJustStops() {
        project("a", "go.mod")
        idle = 60_000
        val s = scheduler(gopls)
        s.fileShown("1", "/work/a/m.go", "Go")
        val key = Key("gopls", "/work/a")
        s.fileClosed("1")
        fake.callbacks[key]!!.exited(null)
        assertEquals(Phase.STOPPED, phase(s, "gopls", "/work/a"))
        assertEquals(1, fake.started.size)
    }

    @Test
    fun theChangeListenerIsToldAfterEachChange() {
        project("a", "go.mod")
        val s = scheduler(gopls)
        var n = 0
        s.onChange = { n++ }
        s.fileShown("1", "/work/a/m.go", "Go")
        assertTrue(n > 0)
        val before = n
        fake.callbacks[Key("gopls", "/work/a")]!!.ready()
        assertTrue(n > before)
    }

    @Test
    fun markersMatchWithOneStar() {
        assertTrue(LspRoots.matches("tailwind.config.*", "tailwind.config.ts"))
        assertTrue(LspRoots.matches("go.mod", "go.mod"))
        assertFalse(LspRoots.matches("go.mod", "go.sum"))
        assertFalse(LspRoots.matches("tailwind.config.*", "tailwind.config"))
    }

    @Test
    fun serverAnswersAreMerged() {
        assertEquals("b", LspMerge.firstNonEmpty(listOf(null, "b", "c")))
        assertEquals(listOf(1, 2), LspMerge.firstNonEmpty(listOf(emptyList(), listOf(1, 2))))
        assertEquals(listOf("a", "b", "c"), LspMerge.union(listOf(listOf("a", "b"), listOf("b", "c"))) { it })
    }
}
