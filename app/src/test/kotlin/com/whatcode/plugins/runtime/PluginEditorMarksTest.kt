package com.whatcode.plugins.runtime

import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.PluginManifest
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.EditorSurface
import com.whatcode.plugins.api.FakeSurface
import com.whatcode.plugins.api.NavigateSurface
import com.whatcode.plugins.api.PluginApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** `editor.navigate`, `editor.decorate` and `editor.complete` from a plugin's side, with the real engine. */
class PluginEditorMarksTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val logs = PluginLogs()
    private val clock = TestClock()
    private var runner: PluginRunner? = null
    private lateinit var store: PluginStore
    private lateinit var project: File
    private val done = ArrayList<String>()
    private val surface = FakeSurface().apply { add(1, "a.py", "hello") }
    private val id = "com.example.todo-lens"

    private val screen = object : NavigateSurface {
        override fun open(file: File, line: Int, column: Int): Boolean = done.add("open ${file.name} $line:$column")
        override fun goTo(line: Int, column: Int): Boolean = done.add("go $line:$column")
        override fun save(): String? {
            done.add("save")
            return null
        }
    }

    private val app = object : PluginApp {
        override fun activeFile(reply: (ActiveFile?) -> Unit) = reply(null)
        override fun editor(work: (EditorSurface?) -> Unit) = work(surface)
        override fun navigate(work: (NavigateSurface?) -> Unit) = work(screen)
        override fun projectFolder(reply: (String?) -> Unit) = reply(project.path)
        override fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit) = reply(true)
    }

    @After
    fun tearDown() {
        runner?.close()
    }

    private fun start(code: String, vararg permissions: String): PluginRunner {
        assumeTrue("The script engine does not load here.", NativeJsEngine.available)
        project = folder.newFolder("project")
        File(project, "a.py").writeText("hello")
        store = PluginStore(folder.newFolder())
        val manifest = PluginTestData.manifest(permissions = permissions.joinToString(",", "[", "]"))
        val staged = store.stage(PluginTestData.stream(PluginTestData.zip("plugin.json" to manifest, "main.js" to code))).staged!!
        store.commit(staged.token, emptySet())
        val r = PluginRunner(store, { File("src/main/assets/plugins/prelude.js").readText() }, NativeJsEngine, app, logs, clock = clock)
        runner = r
        r.appStarted()
        settle(r)
        return r
    }

    private fun settle(r: PluginRunner) = repeat(12) {
        r.await()
        clock.pump()
    }

    private fun console() = logs.entries(id).filter { it.kind == LogKind.CONSOLE }.map { it.text }

    private fun permission(name: String, scope: String? = null) =
        """{"name":"$name",${if (scope == null) "" else "\"scope\":$scope,"}"mode":"slack","reason":"r"}"""

    private val moves = """
        const p = r => console.log(r.ok ? 'ok' : r.error.code);
        (async () => {
          p(await whatcode.editor.open('a.py', { line: 2 }));
          p(await whatcode.editor.goToLine(3, 4));
          p(await whatcode.editor.save());
          p(await whatcode.editor.decorate('k', { gutter: [{ line: 1 }] }));
        })();
    """

    @Test
    fun withThePermissionsAPluginMovesAboutAndDraws() {
        val r = start(moves, permission("editor.navigate"), permission("editor.decorate"))
        assertEquals(listOf("ok", "ok", "ok", "ok"), console())
        assertEquals(listOf("open a.py 2:1", "go 3:4", "save"), done)
        assertEquals(1, r.decorations.of(1).size)
        store.setSlack(id, "editor.decorate", false)
        r.sync()
        settle(r)
        assertTrue(r.decorations.of(1).isEmpty())
    }

    @Test
    fun withoutThemEveryCallIsRefused() {
        val r = start(moves, permission("editor.read", "\"active\""))
        assertEquals(List(4) { "permission_denied" }, console())
        assertTrue(done.isEmpty())
        assertTrue(!r.decorations.any)
    }

    private val provider = """
        whatcode.hooks.on('completion.request', e => ({ items: [{ label: e.prefix + 'lo', detail: String(e.lineText) }] }));
        whatcode.hooks.on('hover.request', e => ({ text: 'about ' + e.word }));
    """

    private fun ask(r: PluginRunner, hook: Hook, language: String): List<ProviderAnswer> {
        var got: List<ProviderAnswer> = emptyList()
        r.provide(hook, language, { reads -> mapOf("prefix" to "hel", "word" to "hello", "lineText" to if (reads) "hello" else null) }) { got = it }
        settle(r)
        return got
    }

    @Test
    fun aPluginIsAskedOnlyAboutTheLanguagesItListed() {
        val r = start(provider, permission("editor.complete", "[\"python\"]"))
        assertTrue(r.provides(Hook.COMPLETE, "Python"))
        assertTrue(!r.provides(Hook.COMPLETE, "Kotlin"))
        assertTrue(ask(r, Hook.COMPLETE, "Kotlin").isEmpty())
        val items = Providers.completions(ask(r, Hook.COMPLETE, "Python").single().answer)!!
        assertEquals("hello", items.single().label)
        // Without "editor.read" the line is not handed over.
        assertEquals("null", items.single().detail)
        assertEquals("about hello", Providers.hover(ask(r, Hook.HOVER, "Python").single().answer)!!.text)
    }

    @Test
    fun withoutThePermissionNothingIsAsked() {
        val r = start(provider, permission("editor.read", "\"active\""))
        assertTrue(!r.provides(Hook.COMPLETE, "Python"))
        assertTrue(ask(r, Hook.HOVER, "Python").isEmpty())
    }
}
