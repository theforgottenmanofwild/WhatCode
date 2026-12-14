package com.whatcode.plugins.runtime

import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.PluginManifest
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.PluginApp
import com.whatcode.plugins.ui.PluginRef
import com.whatcode.plugins.ui.SurfaceSink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What a plugin puts on screen, and what the person does with it, from the plugin's side with the real engine. */
class PluginUiTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val id = "com.example.todo-lens"
    private val ref = PluginRef(id, "Todo Lens")
    private val logs = PluginLogs()
    private val clock = TestClock()
    private var runner: PluginRunner? = null
    private var store: PluginStore? = null

    private val app = object : PluginApp {
        override fun activeFile(reply: (ActiveFile?) -> Unit) = reply(null)
        override fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit) = reply(true)
    }

    @After
    fun tearDown() {
        runner?.close()
    }

    /** [permissions] are strict, unless written like `ui.status:slack`. */
    private fun start(code: String, vararg permissions: String): PluginRunner {
        assumeTrue("The script engine does not load here.", NativeJsEngine.available)
        val store = PluginStore(folder.newFolder())
        this.store = store
        val list = permissions.joinToString(",", "[", "]") {
            """{"name":"${it.substringBefore(':')}","mode":"${if (it.endsWith(":slack")) "slack" else "strict"}","reason":"r"}"""
        }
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

    private fun console(): List<String> = logs.entries(id).filter { it.kind == LogKind.CONSOLE }.map { it.text }

    private val panel = "{ id: 'p', title: 'Todos', body: { type: 'column', children: [" +
        "{ type: 'input', id: 'name', value: 'a' }, { type: 'button', label: 'Go', action: 'go' }] } }"

    @Test
    fun aPanelDescribedByAPluginIsListed() {
        val r = start("whatcode.ui.setPanel($panel).then(function (x) { console.log(String(x.ok)); });", "ui.panels")
        assertEquals(listOf("true"), console())
        val listed = r.surfaces.panels().single()
        assertEquals("Todos", listed.item.title)
        assertEquals("Todo Lens", listed.plugin.name)
        assertEquals(mapOf<String, Any>("name" to "a"), listed.item.document.fields())
    }

    @Test
    fun aDescriptionThatCannotBeUsedIsAnErrorTheScriptCanReadAndNothingIsShown() {
        val r = start(
            "whatcode.ui.setPanel({ id: 'p', title: 'T', body: { type: 'gizmo' } })" +
                ".then(function (x) { console.log(String(x.ok) + ' ' + x.error.code + ' ' + x.error.message); });",
            "ui.panels",
        )
        val line = console().single()
        assertTrue(line, line.startsWith("false invalid_argument body.type"))
        assertTrue(r.surfaces.panels().isEmpty())
    }

    @Test
    fun withoutThePermissionNothingIsShownAndTheAnswerSaysWhich() {
        val r = start(
            "whatcode.ui.setPanel($panel).then(function (x) { console.log(String(x.ok) + ' ' + x.error.code + ' ' + x.error.permission); });" +
                "whatcode.ui.setStatus({ id: 's', text: 't' }).then(function (x) { console.log(x.error.permission); });" +
                "whatcode.ui.setKey({ id: 'k', label: 'K', description: 'd' }).then(function (x) { console.log(x.error.permission); });",
            "editor.read",
        )
        assertEquals(listOf("false permission_denied ui.panels", "ui.status", "ui.keys"), console())
        assertTrue(r.surfaces.panels().isEmpty() && r.surfaces.statusItems().isEmpty() && r.surfaces.keys().isEmpty())
    }

    @Test
    fun aPageOfThePluginsOwnNeedsTheWebViewPermissionToo() {
        val screen = "{ id: 'w', title: 'W', page: 'ui/main.html' }"
        val r = start(
            "whatcode.ui.setScreen($screen).then(function (x) { console.log(x.ok ? 'ok' : x.error.permission); });",
            "ui.panels",
        )
        assertEquals(listOf("ui.webview"), console())
        assertNull(r.surfaces.screen(id, "w"))
        val both = start(
            "whatcode.ui.setScreen($screen).then(function (x) { console.log(x.ok ? 'ok' : x.error.permission); });",
            "ui.panels", "ui.webview",
        )
        assertEquals("ui/main.html", both.surfaces.screen(id, "w")!!.page)
    }

    @Test
    fun keysAndStatusItemsAreShownAndTakenAway() {
        val r = start(
            "whatcode.ui.setKey({ id: 'k', label: 'TODO', description: 'Find todos' });" +
                "whatcode.ui.setStatus({ id: 's', text: '3 todos', tone: 'accent' });" +
                "whatcode.ui.setStatus({ id: 'gone', text: 'x' }).then(function () { return whatcode.ui.removeStatus('gone'); });",
            "ui.keys", "ui.status",
        )
        assertEquals(listOf("k"), r.surfaces.keys().map { it.item.id })
        assertEquals(listOf("s"), r.surfaces.statusItems().map { it.item.id })
    }

    @Test
    fun whatThePersonDoesReachesThePluginWithTheFieldsOfTheScreen() {
        val r = start(
            "whatcode.ui.setPanel($panel);" +
                "whatcode.ui.onAction(function (e) { console.log([e.action, e.kind, e.source, e.item, e.values.name].join(':')); });",
            "ui.panels",
        )
        r.action(id, "panel", "p", "go", null, mapOf("name" to "bob"))
        settle(r)
        assertEquals(listOf("go:panel:p::bob"), console())
    }

    @Test
    fun aTapOnSomethingThatIsNoLongerThereIsNotPassedOn() {
        val r = start(
            "whatcode.ui.setPanel($panel); whatcode.ui.onAction(function (e) { console.log(e.action); });",
            "ui.panels",
        )
        r.surfaces.removePanel(ref, "p")
        r.action(id, "panel", "p", "go", null, emptyMap())
        r.action("com.example.other", "panel", "p", "go", null, emptyMap())
        settle(r)
        assertTrue(console().isEmpty())
    }

    @Test
    fun aHandlerThatThrowsIsLoggedAndTheNextTapStillArrives() {
        val r = start(
            "whatcode.ui.setPanel($panel); var n = 0;" +
                "whatcode.ui.onAction(function (e) { if (++n === 1) throw new Error('boom'); console.log('second'); });",
            "ui.panels",
        )
        r.action(id, "panel", "p", "go", null, emptyMap())
        r.action(id, "panel", "p", "go", null, emptyMap())
        settle(r)
        assertEquals(listOf("second"), console())
        assertEquals(1, logs.count(id, LogKind.ERROR))
    }

    @Test
    fun messagesOfAPageReachThePluginOnlyWhileItsScreenIsThere() {
        val r = start(
            "whatcode.ui.setScreen({ id: 'w', title: 'W', page: 'ui/main.html' });" +
                "whatcode.ui.onPageMessage(function (m) { console.log(m.screen + ':' + m.data.n); });",
            "ui.panels", "ui.webview",
        )
        r.pageMessage(id, "w", mapOf("n" to 7))
        settle(r)
        assertEquals(listOf("w:7"), console())
        r.surfaces.removeScreen(ref, "w")
        r.pageMessage(id, "w", mapOf("n" to 8))
        settle(r)
        assertEquals(1, console().size)
    }

    @Test
    fun aPluginCanAskForItsScreenToBeOpenedAndSendDataToItsPage() {
        class Sink : SurfaceSink {
            val opened = ArrayList<String>()
            val sent = ArrayList<Any?>()
            override fun open(plugin: String, screen: String) {
                opened.add("$plugin/$screen")
            }

            override fun toPage(plugin: String, screen: String, data: Any?): Boolean {
                sent.add(data)
                return true
            }
        }
        val sink = Sink()
        assumeTrue("The script engine does not load here.", NativeJsEngine.available)
        val store = PluginStore(folder.newFolder())
        val manifest = PluginTestData.manifest(
            permissions = """[{"name":"ui.panels","mode":"strict","reason":"r"},{"name":"ui.webview","mode":"strict","reason":"r"}]""",
        )
        val code = "whatcode.ui.setScreen({ id: 'w', title: 'W', page: 'ui/main.html' })" +
            ".then(function () { return whatcode.ui.openScreen('w'); })" +
            ".then(function () { return whatcode.ui.postToPage('w', { n: 1 }); })" +
            ".then(function (x) { console.log(String(x.ok)); });" +
            "whatcode.ui.openScreen('nonesuch').then(function (x) { console.log(x.error.code); });"
        val staged = store.stage(PluginTestData.stream(PluginTestData.zip("plugin.json" to manifest, "main.js" to code))).staged!!
        store.commit(staged.token, emptySet())
        val prelude = File("src/main/assets/plugins/prelude.js").readText()
        val surfaces = com.whatcode.plugins.ui.PluginSurfaces().also { it.sink = sink }
        val r = PluginRunner(store, { prelude }, NativeJsEngine, app, logs, clock = clock, surfaces = surfaces)
        runner = r
        r.appStarted()
        settle(r)
        assertEquals(listOf("$id/w"), sink.opened)
        assertEquals(1, sink.sent.size)
        assertEquals(listOf("invalid_argument", "true"), console())
    }

    @Test
    fun aSwitchedOffSlackPermissionTakesWhatItShowedOffTheScreen() {
        val r = start(
            "whatcode.ui.setPanel($panel); whatcode.ui.setStatus({ id: 's', text: 't' });",
            "ui.panels", "ui.status:slack",
        )
        assertEquals(1, r.surfaces.panels().size)
        assertEquals(1, r.surfaces.statusItems().size)
        assertTrue(store!!.setSlack(id, "ui.status", false))
        r.sync()
        settle(r)
        assertTrue(r.surfaces.statusItems().isEmpty())
        assertEquals(1, r.surfaces.panels().size)
    }

    @Test
    fun whenAPluginIsStoppedEverythingItShowedGoes() {
        val r = start("whatcode.ui.setPanel($panel);", "ui.panels")
        assertFalse(r.surfaces.panels().isEmpty())
        r.close()
        assertTrue(r.surfaces.panels().isEmpty())
    }
}
