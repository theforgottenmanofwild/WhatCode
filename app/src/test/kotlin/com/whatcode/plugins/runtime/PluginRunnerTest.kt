package com.whatcode.plugins.runtime

import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.PluginManifest
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.PluginApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Plugins run from start to end. These use the real engine, so they run only where its library loads (Termux). */
class PluginRunnerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val logs = PluginLogs()
    private var runner: PluginRunner? = null
    private var allow: Boolean? = true
    private var asked = 0
    private var file: ActiveFile? = ActiveFile("a.py", "/p/a.py", "Python", "print(1)", false, 8)

    private val app = object : PluginApp {
        override fun activeFile(reply: (ActiveFile?) -> Unit) = reply(file)
        override fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit) {
            asked++
            reply(allow)
        }
    }

    private val prelude get() = File("src/main/assets/plugins/prelude.js").readText()

    @After
    fun tearDown() {
        runner?.close()
    }

    private val commandList = ""","commands":[{"id":"go","title":"Go"}]"""

    private fun permissions(readMode: String = "slack", readScope: String = "active") =
        """[{"name":"ui.commands","mode":"strict","reason":"r"},{"name":"editor.read","scope":"$readScope","mode":"$readMode","reason":"r"}]"""

    private fun install(
        code: String,
        activation: String = """["onStartup"]""",
        permissions: String = permissions(),
    ): PluginStore {
        assumeTrue("The script engine does not load here.", NativeJsEngine.available)
        val store = PluginStore(folder.newFolder())
        val manifest = PluginTestData.manifest(permissions = permissions, activation = activation, extra = commandList)
        val zip = PluginTestData.zip("plugin.json" to manifest, "main.js" to code)
        val staged = store.stage(PluginTestData.stream(zip)).staged!!
        store.commit(staged.token, emptySet())
        return store
    }

    private fun start(store: PluginStore): PluginRunner {
        val r = PluginRunner(store, { prelude }, NativeJsEngine, app, logs, clock = TestClock())
        runner = r
        r.appStarted()
        settle(r)
        return r
    }

    /** Lets the calls and their answers go back and forth until nothing is left. */
    private fun settle(r: PluginRunner) = repeat(8) { r.await() }

    private val id = "com.example.todo-lens"

    private fun console() = logs.entries(id).filter { it.kind == LogKind.CONSOLE }.map { it.text }

    private val readOnce = """
        whatcode.commands.register('go', async () => {
          const r = await whatcode.editor.getActiveFile();
          console.log(r.ok ? r.value.text : r.error.code + ' ' + r.error.permission);
        });
    """

    @Test
    fun aCommandReadsTheActiveFile() {
        val r = start(install(readOnce))
        assertEquals(listOf("go"), r.commands(id).map { it.command })
        r.run(id, "go")
        settle(r)
        assertEquals(listOf("print(1)"), console())
        assertEquals(0, asked)
    }

    @Test
    fun aPluginThatMatchesNothingIsNotLoaded() {
        val r = start(install(readOnce, activation = """["onCommand:go"]"""))
        assertEquals(null, r.status(id))
        assertEquals(listOf("go"), r.commands(id).map { it.command })
        r.run(id, "go")
        settle(r)
        assertEquals(listOf("print(1)"), console())
    }

    @Test
    fun aFileOfTheRightLanguageStartsThePlugin() {
        val r = start(install(readOnce, activation = """["onLanguage:python"]"""))
        assertEquals(null, r.status(id))
        r.fileShown("/p/a.kt", "Kotlin")
        assertEquals(null, r.status(id))
        r.fileShown("/p/a.py", "Python")
        settle(r)
        assertEquals(PluginHost.Status.RUNNING, r.status(id))
    }

    @Test
    fun aSwitchedOffPermissionResolvesAsDenied() {
        val store = install(readOnce)
        val r = start(store)
        store.setSlack(id, "editor.read", false)
        r.sync()
        r.run(id, "go")
        settle(r)
        assertEquals(listOf("permission_denied editor.read"), console())
        assertEquals(1, logs.count(id, LogKind.DENIED))
    }

    @Test
    fun aRiskyPermissionIsAskedAboutOnce() {
        val store = install(readOnce, permissions = permissions(readScope = "open"))
        val r = start(store)
        r.run(id, "go")
        settle(r)
        r.run(id, "go")
        settle(r)
        assertEquals(1, asked)
        assertEquals(listOf("print(1)", "print(1)"), console())
        assertTrue("editor.read" in store.get(id)!!.state.firstUse)
    }

    @Test
    fun refusingASlackPermissionLeavesThePluginRunning() {
        allow = false
        val r = start(install(readOnce, permissions = permissions(readScope = "open")))
        r.run(id, "go")
        settle(r)
        assertEquals(listOf("permission_denied editor.read"), console())
        assertEquals(PluginHost.Status.RUNNING, r.status(id))
    }

    @Test
    fun refusingAStrictPermissionStopsThePlugin() {
        allow = false
        val r = start(install(readOnce, permissions = permissions(readMode = "strict", readScope = "open")))
        r.run(id, "go")
        settle(r)
        assertEquals(PluginHost.Status.STOPPED, r.status(id))
    }

    @Test
    fun anEndlessLoopIsStopped() {
        val r = start(install("while (true) {}"))
        assertEquals(PluginHost.Status.STOPPED, r.status(id))
        assertEquals(1, logs.count(id, LogKind.LIMIT))
    }

    @Test
    fun tooMuchMemoryStopsThePlugin() {
        val r = start(install("const a = []; while (true) a.push('x'.repeat(100000) + a.length);"))
        assertEquals(PluginHost.Status.STOPPED, r.status(id))
        assertEquals(1, logs.count(id, LogKind.LIMIT))
    }

    @Test
    fun tooManyCallsStopThePlugin() {
        val r = start(install("for (let i = 0; i < 500; i++) whatcode.editor.getActiveFile();"))
        assertEquals(PluginHost.Status.STOPPED, r.status(id))
        assertEquals(1, logs.count(id, LogKind.LIMIT))
    }

    @Test
    fun thrownErrorsAndTimersReachTheLog() {
        val done = CountDownLatch(1)
        val r = start(install("setTimeout(() => { console.log('later'); }, 20); Promise.reject(new Error('lost'));"))
        done.await(300, TimeUnit.MILLISECONDS)
        settle(r)
        assertEquals(listOf("later"), console())
        assertTrue(logs.entries(id).any { it.kind == LogKind.ERROR && "lost" in it.text })
    }

    @Test
    fun aScriptThatCannotBeReadIsStopped() {
        val r = start(install("this is not javascript"))
        assertEquals(PluginHost.Status.STOPPED, r.status(id))
        assertTrue(logs.count(id, LogKind.ERROR) > 0)
    }

    /** One step of the language that goes on and on is not interrupted by the engine, so the watchdog gives up on it. */
    @Test
    fun aLongStepOfTheLanguageOrARunawayPatternIsStopped() {
        for (code in listOf("new Array(200000000).indexOf(1);", "/(a+)+b/.test('a'.repeat(64));")) {
            val store = install(code)
            store.setLimits(id, LimitChoices(timeMs = 200))
            val r = PluginRunner(store, { prelude }, NativeJsEngine, app, logs, graceMs = 200, clock = TestClock())
            logs.clear(id)
            r.appStarted()
            val until = System.currentTimeMillis() + 5_000
            while (r.status(id) != PluginHost.Status.STOPPED && System.currentTimeMillis() < until) Thread.sleep(20)
            assertEquals(code, PluginHost.Status.STOPPED, r.status(id))
            assertEquals(code, 1, logs.count(id, LogKind.LIMIT))
            r.close()
        }
    }

    @Test
    fun aModuleThatThrowsCouldNotStart() {
        assumeTrue("The script engine does not load here.", NativeJsEngine.available)
        val store = PluginStore(folder.newFolder())
        val manifest = PluginTestData.manifest().replace("main.js", "main.mjs")
        val zip = PluginTestData.zip("plugin.json" to manifest, "main.mjs" to "export const a = 1; throw new Error('no');")
        store.commit(store.stage(PluginTestData.stream(zip)).staged!!.token, emptySet())
        val r = start(store)
        assertEquals(PluginHost.Status.STOPPED, r.status(id))
        assertTrue(logs.entries(id).any { it.kind == LogKind.ERROR && "no" in it.text })
    }

    @Test
    fun limitsAreKeptAndAStoppedPluginCanStartAgain() {
        val store = install(readOnce)
        store.setLimits(id, LimitChoices(timeMs = 500, callsPerSecond = 20))
        assertEquals(LimitChoices(500, null, 20), store.get(id)!!.state.limits)
        val r = start(store)
        r.restart(id)
        settle(r)
        assertEquals(PluginHost.Status.RUNNING, r.status(id))
    }
}
