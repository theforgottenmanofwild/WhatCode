package com.whatcode.lsp

import com.whatcode.settings.TerminalSettings
import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LspInstallTest {

    private class MapStore : ValueStore {
        val map = HashMap<String, Any?>()
        override fun get(key: String): Any? = map[key]
        override fun put(key: String, value: Any?) { if (value == null) map.remove(key) else map[key] = value }
    }

    private val builtin = TerminalSettings.Backend.BUILTIN
    private val termux = TerminalSettings.Backend.TERMUX

    private fun script(id: String, op: InstallOp, b: TerminalSettings.Backend = builtin): String {
        val d = LspCatalog.byId(id)!!
        return InstallScripts.script(d, d.sourcesFor(b).first(), op, b)
    }

    // --- scripts

    @Test
    fun apkInstallsAreQuietAndNeverAsk() {
        val s = script("gopls", InstallOp.INSTALL)
        assertTrue("apk add --no-progress --no-cache 'gopls'" in s)
        assertTrue(s.contains("@@done") && s.contains("command -v 'gopls'"))
    }

    @Test
    fun npmInstallsSkipAuditAndFundingAndInstallNodeFirst() {
        val s = script("typescript", InstallOp.INSTALL)
        assertTrue("--no-audit --no-fund" in s)
        assertTrue("apk add --no-progress --no-cache nodejs npm" in s)
        assertTrue("'typescript-language-server' 'typescript@6'" in s)
        val t = script("typescript", InstallOp.INSTALL, termux)
        assertTrue("pkg install -y nodejs" in t)
    }

    @Test
    fun pipInstallsAreNonInteractive() {
        val s = script("pylsp", InstallOp.INSTALL)
        assertTrue("pip install --no-input --progress-bar off --break-system-packages 'python-lsp-server'" in s)
    }

    @Test
    fun termuxUsesPkgAndNeverApk() {
        val s = script("gopls", InstallOp.INSTALL, termux)
        assertTrue("pkg install -y 'gopls'" in s)
        assertFalse("apk add 'gopls'" in s)
    }

    @Test
    fun releaseDownloadsShowRealProgressAndAreCheckedForTheProgram() {
        val s = script("luau-lsp", InstallOp.INSTALL)
        assertTrue("curl -fL -#" in s)
        assertTrue("releases/latest/download/" in s)
        assertTrue("not-in-archive" in s)
    }

    @Test
    fun updateAndRemoveHaveTheirOwnCommands() {
        assertTrue("npm install -g" in script("typescript", InstallOp.UPDATE) && "@latest" in script("typescript", InstallOp.UPDATE))
        assertTrue("npm uninstall -g" in script("typescript", InstallOp.UNINSTALL))
        assertTrue("apk del" in script("gopls", InstallOp.UNINSTALL))
        assertTrue("still-there" in script("gopls", InstallOp.UNINSTALL))
    }

    @Test
    fun typescriptStaysOnSixBecauseSevenHasNoTsserver() {
        // TypeScript 7 has no lib/tsserver.js, so typescript-language-server and vtsls fail to initialize with it.
        val update = script("typescript", InstallOp.UPDATE)
        assertTrue("'typescript-language-server@latest' 'typescript@6'" in update)
        assertFalse("typescript@latest" in update)
        assertTrue("'typescript-language-server' 'typescript'" in script("typescript", InstallOp.UNINSTALL))
        val check = script("typescript", InstallOp.CHECK)
        assertTrue("npm outdated -g --parseable 'typescript-language-server'" in check)
        assertTrue("npm ls -g --depth=0 'typescript@6' >/dev/null 2>&1 || OUT=yes" in check)
        assertTrue("typescript@6" in script("vtsls", InstallOp.INSTALL) && "@vtsls/language-server@latest" in script("vtsls", InstallOp.UPDATE))
    }

    @Test
    fun quotingKeepsOddNamesInOneWord() {
        assertEquals("'a'\\''b'", InstallScripts.quote("a'b"))
    }

    // --- progress

    @Test
    fun apkStepsGiveARealFraction() {
        val p = InstallProgress()
        p.feed("@@stage Downloading\n(1/4) Installing a\n(2/4) Installing b\n")
        assertEquals("Installing…", p.stage)
        assertEquals(0.5f, p.fraction!!, 0.001f)
    }

    @Test
    fun curlPercentageIsReadEvenWithoutALineEnd() {
        val p = InstallProgress()
        p.feed("@@stage Downloading\n")
        p.feed("######           45.3%")
        assertEquals(0.453f, p.fraction!!, 0.001f)
        p.feed("\r##########      80.0%\r")
        assertEquals(0.8f, p.fraction!!, 0.001f)
    }

    @Test
    fun noNumbersMeansNoFraction() {
        val p = InstallProgress()
        p.feed("@@stage Downloading\nCollecting x\nDownloading x-1.0.whl (2 MB)\nInstalling collected packages: x\n")
        assertEquals("Installing…", p.stage)
        assertNull(p.fraction)
    }

    @Test
    fun aStageChangeForgetsTheOldFraction() {
        val p = InstallProgress()
        p.feed("@@stage Downloading\n 50.0%\n@@stage Finishing\n")
        assertNull(p.fraction)
        assertEquals("Finishing…", p.stage)
    }

    @Test
    fun doneAndFailAreRemembered() {
        val p = InstallProgress()
        p.feed("@@fail missing-binary\n")
        assertEquals("missing-binary", p.failCode)
        assertFalse(p.done)
        val q = InstallProgress()
        q.feed("@@outdated yes\n@@done\n")
        assertTrue(q.done)
        assertEquals(true, q.outdated)
    }

    @Test
    fun aSplitLineIsJoined() {
        val p = InstallProgress()
        p.feed("@@sta")
        p.feed("ge Finishing\n@@do")
        p.feed("ne\n")
        assertEquals("Finishing…", p.stage)
        assertTrue(p.done)
    }

    // --- errors

    @Test
    fun errorsAreShortSentences() {
        assertTrue("connection" in InstallErrors.explain(null, "curl: Could not resolve host", 6))
        assertTrue("not available" in InstallErrors.explain(null, "ERROR: unable to select packages:\n  gopls (no such package)", 1))
        assertTrue("space" in InstallErrors.explain(null, "write error: No space left on device", 1))
        assertTrue("missing" in InstallErrors.explain("missing-binary", "", 3))
        assertTrue("stopped" in InstallErrors.explain(null, "", null))
        assertTrue("code 9" in InstallErrors.explain(null, "boom", 9))
    }

    // --- state

    @Test
    fun anInstallIsOnlyInstalledWhenRecordedAndPresent() {
        val st = InstallState(MapStore())
        assertEquals(InstallState.State.NOT_INSTALLED, st.state("gopls", true, false))
        st.markInstalling("gopls")
        assertEquals(InstallState.State.NOT_INSTALLED, st.state("gopls", true, false))
        assertEquals(InstallState.State.INSTALLING, st.state("gopls", true, true))
        st.markInstalled("gopls")
        assertEquals(InstallState.State.INSTALLED, st.state("gopls", true, false))
        assertEquals(InstallState.State.NOT_INSTALLED, st.state("gopls", false, false))
        st.setOutdated("gopls", true)
        assertEquals(InstallState.State.UPDATE_AVAILABLE, st.state("gopls", true, false))
    }

    @Test
    fun recoverForgetsInstallsThatNeverFinished() {
        val st = InstallState(MapStore())
        st.markInstalling("gopls")
        st.markInstalled("pylsp")
        assertEquals(listOf("gopls"), st.recover(listOf("gopls", "pylsp", "ty")))
        assertNull(st.record("gopls"))
        assertEquals("installed", st.record("pylsp"))
    }

    // --- queue

    private class FakeRunner : LspInstaller.Runner {
        val started = ArrayList<LspInstaller.Job>()
        val sinks = HashMap<Int, LspInstaller.Sink>()
        val stopped = ArrayList<Int>()
        var failStart: String? = null
        override fun start(job: LspInstaller.Job, script: String, sink: LspInstaller.Sink): LspInstaller.Handle {
            failStart?.let { throw java.io.IOException(it) }
            started.add(job)
            sinks[job.id] = sink
            return object : LspInstaller.Handle { override fun stop() { stopped.add(job.id) } }
        }
    }

    private fun installer(runner: FakeRunner, store: MapStore = MapStore(), present: Boolean = true) =
        LspInstaller(InstallState(store), runner) { _, _ -> present }

    private fun def(id: String) = LspCatalog.byId(id)!!

    @Test
    fun oneInstallAtATimeForEachEnvironment() {
        val r = FakeRunner()
        val i = installer(r)
        val a = i.enqueue(def("gopls"), InstallOp.INSTALL, builtin)!!
        val b = i.enqueue(def("pylsp"), InstallOp.INSTALL, builtin)!!
        val c = i.enqueue(def("pylsp"), InstallOp.INSTALL, termux)!!
        assertEquals(LspInstaller.Phase.RUNNING, a.phase)
        assertEquals(LspInstaller.Phase.QUEUED, b.phase)
        assertEquals(LspInstaller.Phase.RUNNING, c.phase)
        r.sinks[a.id]!!.output("@@done\n")
        r.sinks[a.id]!!.exited(0)
        assertEquals(LspInstaller.Phase.SUCCEEDED, a.phase)
        assertEquals(LspInstaller.Phase.RUNNING, b.phase)
    }

    @Test
    fun theSameRequestIsNotQueuedTwice() {
        val r = FakeRunner()
        val i = installer(r)
        val a = i.enqueue(def("gopls"), InstallOp.INSTALL, builtin)!!
        assertSame(a, i.enqueue(def("gopls"), InstallOp.INSTALL, builtin))
        assertEquals(1, r.started.size)
        assertTrue(i.busy("gopls", builtin))
    }

    @Test
    fun aGoodInstallIsRecordedOnlyAtTheEnd() {
        val r = FakeRunner()
        val store = MapStore()
        val i = installer(r, store)
        val j = i.enqueue(def("gopls"), InstallOp.INSTALL, builtin)!!
        assertEquals("installing", InstallState(store).record("gopls"))
        r.sinks[j.id]!!.output("@@stage Installing\n(1/2) Installing x\n@@done\n")
        assertEquals(0.5f, j.fraction!!, 0.001f)
        r.sinks[j.id]!!.exited(0)
        assertEquals("installed", InstallState(store).record("gopls"))
        assertEquals("Done", j.stage)
    }

    @Test
    fun exitZeroWithoutDoneIsAFailure() {
        val r = FakeRunner()
        val store = MapStore()
        val i = installer(r, store)
        val j = i.enqueue(def("gopls"), InstallOp.INSTALL, builtin)!!
        r.sinks[j.id]!!.exited(0)
        assertEquals(LspInstaller.Phase.FAILED, j.phase)
        assertNull(InstallState(store).record("gopls"))
    }

    @Test
    fun aMissingProgramAfterASuccessfulScriptIsAFailure() {
        val r = FakeRunner()
        val store = MapStore()
        val i = installer(r, store, present = false)
        val j = i.enqueue(def("gopls"), InstallOp.INSTALL, builtin)!!
        r.sinks[j.id]!!.output("@@done\n")
        r.sinks[j.id]!!.exited(0)
        assertEquals(LspInstaller.Phase.FAILED, j.phase)
        assertNull(InstallState(store).record("gopls"))
    }

    @Test
    fun aFailureKeepsTheLogAndAPlainError() {
        val r = FakeRunner()
        val i = installer(r)
        val j = i.enqueue(def("gopls"), InstallOp.INSTALL, builtin)!!
        r.sinks[j.id]!!.output("ERROR: unable to select packages\n")
        r.sinks[j.id]!!.exited(1)
        assertEquals(LspInstaller.Phase.FAILED, j.phase)
        assertTrue("not available" in j.error!!)
        assertTrue("unable to select" in j.logText())
    }

    @Test
    fun aFailureWithAReasonShowsTheReasonNotJustStopped() {
        val r = FakeRunner()
        val store = MapStore()
        val i = installer(r, store)
        val a = i.enqueue(def("gopls"), InstallOp.INSTALL, builtin)!!
        r.sinks[a.id]!!.failed("Switch the terminal on in Settings to run language servers.")
        assertEquals(LspInstaller.Phase.FAILED, a.phase)
        assertEquals("Switch the terminal on in Settings to run language servers.", a.error)
        assertNull(InstallState(store).record("gopls"))
    }

    @Test
    fun cancellingARunningInstallStopsItAndLeavesNoRecord() {
        val r = FakeRunner()
        val store = MapStore()
        val i = installer(r, store)
        val a = i.enqueue(def("gopls"), InstallOp.INSTALL, builtin)!!
        val b = i.enqueue(def("pylsp"), InstallOp.INSTALL, builtin)!!
        i.cancel(a)
        assertEquals(listOf(a.id), r.stopped)
        r.sinks[a.id]!!.exited(null)
        assertEquals(LspInstaller.Phase.CANCELLED, a.phase)
        assertNull(InstallState(store).record("gopls"))
        assertEquals(LspInstaller.Phase.RUNNING, b.phase)
    }

    @Test
    fun cancellingAQueuedInstallNeverStartsIt() {
        val r = FakeRunner()
        val i = installer(r)
        i.enqueue(def("gopls"), InstallOp.INSTALL, builtin)
        val b = i.enqueue(def("pylsp"), InstallOp.INSTALL, builtin)!!
        i.cancel(b)
        assertEquals(LspInstaller.Phase.CANCELLED, b.phase)
        assertEquals(1, r.started.size)
    }

    @Test
    fun aRunnerThatCannotStartFailsTheJobAndTheNextOneRuns() {
        val r = FakeRunner()
        r.failStart = "The terminal server is not running"
        val i = installer(r)
        val a = i.enqueue(def("gopls"), InstallOp.INSTALL, builtin)!!
        assertEquals(LspInstaller.Phase.FAILED, a.phase)
        assertEquals("The terminal server is not running", a.error)
        r.failStart = null
        val b = i.enqueue(def("pylsp"), InstallOp.INSTALL, builtin)!!
        assertEquals(LspInstaller.Phase.RUNNING, b.phase)
    }

    @Test
    fun aRemovalClearsTheRecordAndACheckStoresTheAnswer() {
        val r = FakeRunner()
        val store = MapStore()
        val st = InstallState(store)
        st.markInstalled("gopls")
        val i = installer(r, store)
        val c = i.enqueue(def("gopls"), InstallOp.CHECK, builtin)!!
        r.sinks[c.id]!!.output("@@outdated yes\n@@done\n")
        r.sinks[c.id]!!.exited(0)
        assertEquals(true, c.outdated)
        assertEquals(InstallState.State.UPDATE_AVAILABLE, st.state("gopls", true, false))
        val u = i.enqueue(def("gopls"), InstallOp.UNINSTALL, builtin)!!
        r.sinks[u.id]!!.output("@@done\n")
        r.sinks[u.id]!!.exited(0)
        assertNull(st.record("gopls"))
        assertNotNull(i.jobFor("gopls", builtin))
    }

    @Test
    fun aServerWithoutASourceForTheBackendIsRefused() {
        val r = FakeRunner()
        val i = installer(r)
        val none = ServerDef(ServerSpec("x", "X", setOf("X")), "x", listOf("x"), emptyMap())
        assertNull(i.enqueue(none, InstallOp.INSTALL, builtin))
    }
}
