package com.whatcode.plugins.runtime

import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.PluginManifest
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.FakeSurface
import com.whatcode.plugins.api.PluginApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Hooks from a plugin's side, with the real engine (so only where its library loads). */
class PluginHookTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val id = "com.example.todo-lens"
    private val logs = PluginLogs()
    private val clock = TestClock()
    private var runner: PluginRunner? = null
    private val surface = FakeSurface().apply { add(1, "a.py", "hello") }

    private val app = object : PluginApp {
        override fun activeFile(reply: (ActiveFile?) -> Unit) = reply(null)
        override fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit) = reply(true)
    }

    @After
    fun tearDown() {
        runner?.close()
    }

    private fun start(code: String, vararg permissions: String): PluginRunner {
        assumeTrue("The script engine does not load here.", NativeJsEngine.available)
        val store = PluginStore(folder.newFolder())
        val list = permissions.joinToString(",", "[", "]") { """{"name":"$it","mode":"strict","reason":"r"}""" }
        val manifest = PluginTestData.manifest(permissions = list)
        val staged = store.stage(PluginTestData.stream(PluginTestData.zip("plugin.json" to manifest, "main.js" to code))).staged!!
        store.commit(staged.token, emptySet())
        val prelude = File("src/main/assets/plugins/prelude.js").readText()
        val r = PluginRunner(store, { prelude }, NativeJsEngine, app, logs, clock = clock)
        runner = r
        r.appStarted()
        settle(r)
        return r
    }

    private fun settle(r: PluginRunner) = repeat(12) {
        r.await()
        clock.pump()
    }

    private fun save(r: PluginRunner): HookOutcome? {
        var outcome: HookOutcome? = null
        r.intercept(HookSubject.Save(1, "manual"), surface) { outcome = it }
        settle(r)
        return outcome
    }

    @Test
    fun aSaveIsChangedThenCancelled() {
        val r = start(
            "var n = 0; whatcode.hooks.on('file.save', async function (e) {" +
                " if (++n === 1) return { edits: [{ start: e.length, end: e.length, text: '!' }] };" +
                " return { cancel: true, reason: 'again' }; });",
            "editor.intercept", "editor.edit",
        )
        assertTrue(r.hooked(Hook.SAVE))
        assertFalse(r.hooked(Hook.EDIT))
        assertEquals(null, save(r)!!.cancelledBy)
        assertEquals("hello!", surface.texts[1])
        assertEquals("again", save(r)!!.reason)
    }

    @Test
    fun aHookThatThrowsOrNeverAnswersLetsTheActionHappen() {
        val r = start(
            "var n = 0; whatcode.hooks.on('file.save', function () {" +
                " if (++n === 1) throw new Error('boom'); return new Promise(function () {}); });",
            "editor.intercept",
        )
        assertEquals(null, save(r)!!.cancelledBy)
        assertEquals(null, save(r))
        clock.expire()
        clock.pump()
        assertEquals(1, logs.count(id, LogKind.HOOK))
        assertEquals(1, logs.count(id, LogKind.ERROR))
    }

    @Test
    fun withoutThePermissionAHookIsRefused() {
        val r = start(
            "whatcode.hooks.on('command.run', function () {}).then(function (x) { console.log(x.error.code); });",
            "editor.intercept",
        )
        assertFalse(r.hooked(Hook.COMMAND))
        assertEquals("permission_denied", logs.entries(id).last { it.kind == LogKind.CONSOLE }.text)
    }
}
