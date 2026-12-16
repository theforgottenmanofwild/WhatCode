package com.whatcode.plugins.runtime

import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.PluginManifest
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.ApiResult
import com.whatcode.plugins.api.DialogCalls
import com.whatcode.plugins.api.PluginApp
import com.whatcode.plugins.api.PluginDialog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The dialogs of a plugin: what they accept, and the calls from a script with the real engine. */
class PluginDialogTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val id = "com.example.todo-lens"
    private val logs = PluginLogs()
    private val clock = TestClock()
    private var runner: PluginRunner? = null
    private val shown = ArrayList<PluginDialog>()
    private var respond: ((PluginDialog) -> ApiResult?) = { null }

    private val app = object : PluginApp {
        override fun activeFile(reply: (ActiveFile?) -> Unit) = reply(null)
        override fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit) = reply(true)
        override fun dialog(plugin: PluginManifest, dialog: PluginDialog, reply: (ApiResult) -> Unit) {
            shown.add(dialog)
            respond(dialog)?.let(reply)
        }
    }

    @After
    fun tearDown() {
        runner?.close()
    }

    private fun start(code: String, permission: String = "ui.panels") {
        assumeTrue("The script engine does not load here.", NativeJsEngine.available)
        val store = PluginStore(folder.newFolder())
        val manifest = PluginTestData.manifest(permissions = """[{"name":"$permission","mode":"strict","reason":"r"}]""")
        val staged = store.stage(PluginTestData.stream(PluginTestData.zip("plugin.json" to manifest, "main.js" to code))).staged!!
        store.commit(staged.token, emptySet())
        val prelude = File("src/main/assets/plugins/prelude.js").readText()
        val r = PluginRunner(store, { prelude }, NativeJsEngine, app, logs, clock = clock)
        runner = r
        r.appStarted()
        repeat(12) {
            r.await()
            clock.pump()
        }
    }

    private fun console(): List<String> = logs.entries(id).filter { it.kind == LogKind.CONSOLE }.map { it.text }

    private val print = "function p(x) { console.log(x.ok ? String(x.value) : x.error.code); }"

    @Test
    fun eachCallShowsItsDialogAndGivesTheAnswerBack() {
        respond = {
            ApiResult.Ok(
                when (it) {
                    is PluginDialog.Confirm -> true
                    is PluginDialog.Prompt -> it.value + "!"
                    is PluginDialog.Pick -> it.items[1]
                    is PluginDialog.Toast -> null
                },
            )
        }
        start(
            "$print var u = whatcode.ui; u.toast('hi').then(p).then(function () { return u.confirm('sure?'); }).then(p)" +
                ".then(function () { return u.prompt('Name', { value: 'a' }); }).then(p)" +
                ".then(function () { return u.pick('One', ['x', 'y']); }).then(p);",
        )
        assertEquals(listOf("null", "true", "a!", "y"), console())
        assertEquals(4, shown.size)
    }

    @Test
    fun withoutThePermissionNothingIsShown() {
        start("$print whatcode.ui.confirm('sure?').then(p); whatcode.ui.toast('hi').then(p);", "editor.read")
        assertEquals(listOf("permission_denied", "permission_denied"), console())
        assertTrue(shown.isEmpty())
    }

    @Test
    fun aSecondQuestionIsRefusedWhileOneIsOpen() {
        start("$print whatcode.ui.confirm('one').then(p); whatcode.ui.confirm('two').then(p);")
        assertEquals(listOf("unavailable"), console())
        assertEquals(1, shown.size)
    }

    @Test
    fun badArgumentsShowNothing() {
        start("$print whatcode.ui.pick('t', []).then(p); whatcode.ui.toast(5).then(p);")
        assertEquals(listOf("invalid_argument", "invalid_argument"), console())
        assertTrue(shown.isEmpty())
    }

    @Test
    fun sizesAreLimited() {
        assertNotNull(DialogCalls.parse("ui.toast", mapOf("text" to "a".repeat(DialogCalls.MAX_TOAST + 1))).error)
        assertNotNull(DialogCalls.parse("ui.pick", mapOf("title" to "t", "items" to List(DialogCalls.MAX_ITEMS + 1) { "a" })).error)
        assertNotNull(DialogCalls.parse("ui.pick", mapOf("title" to "t", "items" to listOf(1))).error)
        assertNotNull(DialogCalls.parse("ui.confirm", mapOf("message" to " ")).error)
    }
}
