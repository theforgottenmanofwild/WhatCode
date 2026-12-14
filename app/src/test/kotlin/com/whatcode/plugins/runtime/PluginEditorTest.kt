package com.whatcode.plugins.runtime

import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.PluginManifest
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.EditorEvent
import com.whatcode.plugins.api.EditorSurface
import com.whatcode.plugins.api.FakeSurface
import com.whatcode.plugins.api.PluginApp
import com.whatcode.plugins.api.PluginFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The editor API and the events from a plugin's side, with the real engine (so only where its library loads). */
class PluginEditorTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val logs = PluginLogs()
    private var runner: PluginRunner? = null
    private var allow: Boolean? = true
    private var asked = 0
    private val surface = FakeSurface().apply {
        add(1, "a.py", "hello")
        add(2, "b.py", "other")
    }

    private val app = object : PluginApp {
        override fun activeFile(reply: (ActiveFile?) -> Unit) = reply(null)
        override fun editor(work: (EditorSurface?) -> Unit) = work(surface)
        override fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit) {
            asked++
            reply(allow)
        }
    }

    @After
    fun tearDown() {
        runner?.close()
    }

    private val id = "com.example.todo-lens"

    private fun permission(name: String, scope: String = "active", mode: String = "slack") =
        """{"name":"$name","scope":"$scope","mode":"$mode","reason":"r"}"""

    private fun start(code: String, vararg permissions: String, activation: String = """["onStartup"]"""): PluginRunner {
        assumeTrue("The script engine does not load here.", NativeJsEngine.available)
        val store = PluginStore(folder.newFolder())
        val manifest = PluginTestData.manifest(permissions = permissions.joinToString(",", "[", "]"), activation = activation)
        val staged = store.stage(PluginTestData.stream(PluginTestData.zip("plugin.json" to manifest, "main.js" to code))).staged!!
        store.commit(staged.token, emptySet())
        val r = PluginRunner(store, { File("src/main/assets/plugins/prelude.js").readText() }, NativeJsEngine, app, logs, clock = TestClock())
        runner = r
        r.appStarted()
        settle(r)
        return r
    }

    private fun settle(r: PluginRunner) = repeat(12) { r.await() }

    private fun console() = logs.entries(id).filter { it.kind == LogKind.CONSOLE }.map { it.text }

    private fun event(name: String, active: Boolean = true, file: Long = 1, data: Map<String, Any?> = emptyMap()) =
        EditorEvent(name, PluginFile(file, if (file == 1L) "a.py" else "b.py", null, "Python"), active, data)

    @Test
    fun aPluginReadsAndChangesTheFileBeingEdited() {
        start(
            """
            (async () => {
              const r = await whatcode.editor.getText();
              const e = await whatcode.editor.edit([{ start: 0, end: 5, text: r.value.text.toUpperCase() }], { version: r.value.version });
              console.log(e.ok, e.value.version);
              const other = await whatcode.editor.getText({ file: 2 });
              console.log(other.ok, other.error.code, other.error.permission);
            })();
            """,
            permission("editor.read"), permission("editor.edit"),
        )
        assertEquals("HELLO", surface.texts[1])
        assertEquals(listOf("true 2", "false permission_denied editor.read"), console())
    }

    @Test
    fun eventsReachTheListenersOfThatNameWithinTheScope() {
        val r = start(
            "whatcode.editor.on('file.saved', e => console.log(e.name, e.file.name, e.active));",
            permission("editor.events"),
        )
        r.editorEvent(event(EditorEvent.SAVED))
        r.editorEvent(event(EditorEvent.SAVED, active = false, file = 2))
        r.editorEvent(event(EditorEvent.OPENED))
        settle(r)
        assertEquals(listOf("file.saved a.py true"), console())
    }

    @Test
    fun theWideScopeHearsOfOtherFilesAfterThePersonAllowsIt() {
        val r = start(
            "whatcode.editor.on('file.saved', e => console.log(e.file.name));",
            permission("editor.events", scope = "open"),
        )
        r.editorEvent(event(EditorEvent.SAVED, active = false, file = 2))
        settle(r)
        assertEquals(1, asked)
        assertEquals(listOf("b.py"), console())
    }

    @Test
    fun theEventThatStartsAPluginReachesIt() {
        val r = start(
            """
            (async () => {
              await whatcode.editor.getSelection();
              await whatcode.editor.getSelection();
              whatcode.editor.on('text.changed', e => console.log(e.text));
            })();
            """,
            permission("editor.events"), permission("editor.read"), activation = """["onEvent:text.changed"]""",
        )
        assertEquals(null, r.status(id))
        r.editorEvent(event(EditorEvent.TEXT, data = mapOf("text" to "typed")))
        settle(r)
        assertEquals(listOf("typed"), console())
    }

    @Test
    fun withoutThePermissionListeningIsRefusedAndNothingArrives() {
        val r = start(
            "whatcode.editor.on('file.saved', () => console.log('heard')).then(x => console.log(x.ok, x.error.code));",
            permission("editor.read"),
        )
        r.editorEvent(event(EditorEvent.SAVED))
        settle(r)
        assertEquals(listOf("false permission_denied"), console())
    }

    @Test
    fun aListenerThatIsTakenOffHearsNothingMore() {
        val r = start(
            """
            const once = () => { console.log('once'); whatcode.editor.off('file.saved', once); };
            whatcode.editor.on('file.saved', once);
            """,
            permission("editor.events"),
        )
        r.editorEvent(event(EditorEvent.SAVED))
        settle(r)
        r.editorEvent(event(EditorEvent.SAVED))
        settle(r)
        assertEquals(listOf("once"), console())
    }
}
