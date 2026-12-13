package com.whatcode.lsp

import com.whatcode.settings.TerminalSettings
import com.whatcode.settings.ValueStore
import com.whatcode.terminal.JobApi
import com.whatcode.terminal.JobPipe
import com.whatcode.terminal.JobRow
import com.whatcode.terminal.JobSpec
import com.whatcode.terminal.Proot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class JobEnvironmentsTest {

    private fun proot() = Proot(
        File("/n/libproot.so"), File("/n/libproot-loader.so"), listOf(File("/n")),
        File("/data/alpine"), File("/data/home"), File("/cache/pt"),
    )

    private val builtin = BuiltinJobEnvironment({ proot() }, { mapOf("ANDROID_ROOT" to "/system") })
    private val termux = TermuxJobEnvironment()

    @Test
    fun builtinRunsTheScriptThroughProotWithTheProjectBoundAtItsOwnPath() {
        val s = builtin.spec("j1", "install", "Install x", "x", builtin.shell("echo hi"), binds = listOf("/storage/emulated/0/p"), cwd = "/storage/emulated/0/p")
        assertEquals("/n/libproot.so", s.argv.first())
        assertTrue(s.argv.zipWithNext().contains("-b" to "/storage/emulated/0/p"))
        assertEquals("/storage/emulated/0/p", s.argv[s.argv.indexOf("-w") + 1])
        assertEquals(listOf("/bin/sh", "-c", "echo hi"), s.argv.takeLast(3))
        assertEquals("/system", s.env["ANDROID_ROOT"])
        assertEquals("", s.cwd)
    }

    @Test
    fun bindsThatCouldBreakProotAreLeftOut() {
        val l = proot().launch(listOf("/bin/true"), binds = listOf("relative", "/a:/b", "/", "/ok", "/ok"))
        assertEquals(1, l.argv.count { it == "/ok" })
        assertTrue("relative" !in l.argv && "/a:/b" !in l.argv)
    }

    @Test
    fun termuxRunsWithItsOwnShellAndFolders() {
        val s = termux.spec("j2", "install", "Install x", "x", termux.shell("pkg install -y x"))
        assertEquals(listOf("/data/data/com.termux/files/usr/bin/bash", "-c", "pkg install -y x"), s.argv)
        assertEquals("/data/data/com.termux/files/usr", s.env["PREFIX"])
        assertEquals("/data/data/com.termux/files/home", s.cwd)
        assertEquals("noninteractive", s.env["DEBIAN_FRONTEND"])
    }

    @Test
    fun aServerNamedWithoutAPathIsLookedUpByTermuxsShell() {
        val s = termux.spec("j3", "lsp", "gopls", "p", listOf("gopls", "-remote=a b"), cwd = "/data/data/com.termux/files/home/p")
        assertEquals("/data/data/com.termux/files/usr/bin/bash", s.argv[0])
        assertEquals("exec 'gopls' '-remote=a b'", s.argv[2])
        assertEquals("/data/data/com.termux/files/home/p", s.cwd)
        // Without it a server installed by npm cannot start: there is no /usr/bin/env.
        assertEquals("/data/data/com.termux/files/usr/lib/libtermux-exec.so", s.env["LD_PRELOAD"])
    }

    // --- runner

    private class FakeApi : JobApi {
        var log = ""
        var status = "running"
        var exit = 0
        var listFails = false
        var missing = false
        val stops = ArrayList<Boolean>()
        var started: JobSpec? = null
        override fun openStream(spec: JobSpec): JobPipe = throw UnsupportedOperationException()
        override fun run(spec: JobSpec): String { started = spec; return "job:" + spec.id }
        override fun list(): List<JobRow> {
            if (listFails) throw IOException("gone")
            if (missing) return emptyList()
            return listOf(JobRow("job:" + started!!.id, "install", "x", "x", 1, 1, 1, status, exit, 0, true, false))
        }
        override fun stop(id: String, force: Boolean): Boolean { stops.add(force); return true }
        override fun log(id: String, offset: Long, max: Int): String? = log.toByteArray().let { if (offset >= it.size) "" else String(it, offset.toInt(), it.size - offset.toInt()) }
    }

    private class Collect : LspInstaller.Sink {
        val text = StringBuilder()
        var code: Int? = -99
        @Volatile var ended = false
        override fun output(text: String) { this.text.append(text) }
        override fun exited(code: Int?) { this.code = code; ended = true }
    }

    private class MapStore : ValueStore {
        val m = HashMap<String, Any?>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: Any?) { if (value == null) m.remove(key) else m[key] = value }
    }

    private fun job(): LspInstaller.Job {
        val d = LspCatalog.byId("gopls")!!
        return LspInstaller.Job(1, d, InstallOp.INSTALL, TerminalSettings.Backend.BUILTIN, d.sourcesFor(TerminalSettings.Backend.BUILTIN).first())
    }

    private fun runner(api: FakeApi) = JobInstallRunner({ api }, { builtin }, sleep = { Thread.sleep(2) }, pollMs = 2, stopGraceMs = 20)

    private fun await(c: Collect) { val end = System.currentTimeMillis() + 3000; while (!c.ended && System.currentTimeMillis() < end) Thread.sleep(2) }

    @Test
    fun theLogIsFollowedAndTheExitCodeIsTold() {
        val api = FakeApi()
        api.log = "@@stage Installing\n@@done\n"
        api.status = "exited"
        api.exit = 0
        val c = Collect()
        runner(api).start(job(), "echo", c)
        await(c)
        assertEquals("@@stage Installing\n@@done\n", c.text.toString())
        assertEquals(0, c.code)
        assertEquals("install", api.started!!.kind)
        assertTrue(api.started!!.leaseSeconds > 0)
    }

    @Test
    fun aFailureCodeComesThrough() {
        val api = FakeApi()
        api.status = "exited"; api.exit = 3
        val c = Collect()
        runner(api).start(job(), "x", c)
        await(c)
        assertEquals(3, c.code)
    }

    @Test
    fun aJobTheServerForgotEndsWithoutACode() {
        val api = FakeApi()
        api.missing = true
        val c = Collect()
        runner(api).start(job(), "x", c)
        await(c)
        assertNull(c.code)
    }

    @Test
    fun aServerThatStopsAnsweringEndsTheJobAfterAFewTries() {
        val api = FakeApi()
        api.listFails = true
        val c = Collect()
        runner(api).start(job(), "x", c)
        await(c)
        assertNull(c.code)
    }

    @Test
    fun stoppingAsksNicelyThenForces() {
        val api = FakeApi()
        val c = Collect()
        val h = runner(api).start(job(), "x", c)
        h.stop()
        Thread.sleep(300)
        assertEquals(listOf(false, true), api.stops)
        api.status = "exited"; api.exit = 143
        await(c)
        assertNull(c.code)
    }

    @Test
    fun aRunnerThatCannotReachTheServerThrowsSoTheInstallFails() {
        val api = object : JobApi by FakeApi() {
            override fun run(spec: JobSpec): String = throw IOException("The terminal server is not running")
        }
        val i = LspInstaller(InstallState(MapStore()), JobInstallRunner({ api }, { builtin }))
        val j = i.enqueue(LspCatalog.byId("gopls")!!, InstallOp.INSTALL, TerminalSettings.Backend.BUILTIN)!!
        assertEquals(LspInstaller.Phase.FAILED, j.phase)
        assertEquals("The terminal server is not running", j.error)
    }
}
