package com.whatcode.plugins.dev

import com.whatcode.lsp.Json
import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.PermissionMode
import com.whatcode.plugins.PluginManifest
import com.whatcode.plugins.PluginManifestFile
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.EditorEvent
import com.whatcode.plugins.api.PluginApp
import com.whatcode.plugins.api.PluginFile
import com.whatcode.plugins.runtime.LogKind
import com.whatcode.plugins.runtime.NativeJsEngine
import com.whatcode.plugins.runtime.PluginLogs
import com.whatcode.plugins.runtime.PluginRunner
import com.whatcode.plugins.runtime.TestClock
import com.whatcode.plugins.ui.UiBox
import com.whatcode.plugins.ui.UiNode
import com.whatcode.plugins.ui.UiText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The template that a plugin starts from: that it is a good plugin, and that the files are put in place safely. */
class PluginTemplateTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val sdk = File("../plugin-sdk")
    private val logs = PluginLogs()
    private val clock = TestClock()
    private var runner: PluginRunner? = null

    private val app = object : PluginApp {
        override fun activeFile(reply: (ActiveFile?) -> Unit) = reply(null)
        override fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit) = reply(true)
    }

    @After
    fun tearDown() {
        runner?.close()
    }

    private fun templateFiles(): Map<String, ByteArray> =
        PluginTemplate.files(
            File(sdk, "template").listFiles()!!.filter { it.isFile }.associate { it.name to it.readBytes() },
            File(sdk, "whatcode.d.ts").readBytes(),
        )

    private fun made(): File {
        val folder = tmp.newFolder()
        val created = PluginTemplate.create(folder, templateFiles())
        assertNull(created.error)
        return folder
    }

    // ------------------------------------------------------------------ putting the files in place

    @Test
    fun theDefinitionsComeLastAndTheRestInAStableOrder() {
        val files = PluginTemplate.files(mapOf("main.js" to byteArrayOf(1), "a.json" to byteArrayOf(2)), byteArrayOf(3))
        assertEquals(listOf("a.json", "main.js", PluginTemplate.DEFINITIONS), files.keys.toList())
    }

    @Test
    fun theFilesAreWrittenIntoAFolder() {
        val folder = tmp.newFolder()
        val created = PluginTemplate.create(folder, mapOf("a.txt" to "1".toByteArray(), "b.txt" to "2".toByteArray()))
        assertNull(created.error)
        assertEquals(listOf("a.txt", "b.txt"), created.written)
        assertEquals("2", File(folder, "b.txt").readText())
    }

    @Test
    fun nothingIsWrittenOverAndNothingAtAllIsWrittenWhenOneFileIsThere() {
        val folder = tmp.newFolder()
        File(folder, "b.txt").writeText("mine")
        val created = PluginTemplate.create(folder, mapOf("a.txt" to "1".toByteArray(), "b.txt" to "2".toByteArray()))
        assertTrue(created.error!!.contains("b.txt"))
        assertEquals("mine", File(folder, "b.txt").readText())
        assertFalse(File(folder, "a.txt").exists())
    }

    @Test
    fun aFolderThatIsNotThereGivesAnError() {
        assertNotNull(PluginTemplate.create(File(tmp.root, "nothing"), mapOf("a.txt" to byteArrayOf(1))).error)
    }

    @Test
    fun aNameThatLeavesTheFolderIsNotWritten() {
        val folder = tmp.newFolder()
        val created = PluginTemplate.create(folder, mapOf("../outside.txt" to byteArrayOf(1)))
        assertNotNull(created.error)
        assertFalse(File(folder.parentFile, "outside.txt").exists())
    }

    // ------------------------------------------------------------------ what the template is

    @Test
    fun theTemplateWithItsDefinitionsIsAPluginThatCanBeLoadedFromItsFolder() {
        val folder = made()
        assertEquals(listOf("jsconfig.json", "main.js", "plugin.json", "whatcode.d.ts"), folder.list()!!.sorted())
        val read = PluginFolder.read(folder)
        assertNull(read.error)
        assertEquals("com.example.plugin-template", read.pack!!.manifest.id)
    }

    @Test
    fun theTemplateShowsAPermissionOfEachModeACommandASettingAndAnEventAndPanel() {
        val m = PluginFolder.read(made()).pack!!.manifest
        assertTrue(m.permissions.any { it.mode == PermissionMode.STRICT })
        assertTrue(m.permissions.any { it.mode == PermissionMode.SLACK })
        assertEquals(listOf("template.hello"), m.commands.map { it.id })
        assertEquals(listOf("greeting"), m.settings.map { it.key })
        for (name in listOf("ui.commands", "ui.panels", "editor.events")) assertNotNull(name, m.permission(name))
        val code = File(sdk, "template/main.js").readText()
        assertTrue(code.contains("whatcode.editor.on("))
        assertTrue(code.contains("whatcode.ui.setPanel("))
        assertTrue(code.contains("whatcode.commands.register("))
    }

    @Test
    fun theTemplateAsksOnlyForWhatItUses() {
        val m = PluginFolder.read(made()).pack!!.manifest
        val code = File(sdk, "template/main.js").readText()
        for (p in m.permissions) {
            val used = when (p.name) {
                "ui.commands" -> "whatcode.commands."
                "ui.panels" -> "whatcode.ui.setPanel"
                "editor.events" -> "whatcode.editor.on"
                "editor.read" -> "whatcode.editor.getActiveFile"
                else -> null
            }
            assertNotNull("${p.name} is not one the template knows to check", used)
            assertTrue("${p.name} is asked for but not used", code.contains(used!!))
        }
        assertFalse(m.permissions.any { it.strong })
    }

    @Test
    fun theJsconfigIsJsonThatListsTheDefinitionsAndLeavesTheDomOut() {
        val config = Json.parse(File(sdk, "template/jsconfig.json").readText()) as Map<*, *>
        assertTrue((config["include"] as List<*>).contains(PluginTemplate.DEFINITIONS))
        val lib = (config["compilerOptions"] as Map<*, *>)["lib"] as List<*>
        assertTrue(lib.none { it.toString().contains("dom", ignoreCase = true) })
    }

    @Test
    fun theManifestOfTheTemplateIsReadByTheAppsOwnParser() {
        val parsed = PluginManifestFile.parse(File(sdk, "template/plugin.json").readText())
        assertNull(parsed.error)
        assertNotNull(parsed.manifest)
    }

    // ------------------------------------------------------------------ the template running

    private fun start(slackOff: Set<String> = emptySet()): PluginRunner {
        assumeTrue("The script engine does not load here.", NativeJsEngine.available)
        val store = PluginStore(File(tmp.root, "plugins"))
        val staged = PluginDev.link(store, made()).staged!!
        store.commit(staged.token, slackOff)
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

    private val id = "com.example.plugin-template"

    private fun panelTexts(r: PluginRunner): List<String> {
        val out = ArrayList<String>()
        fun walk(n: UiNode) {
            when (n) {
                is UiBox -> n.children.forEach { walk(it) }
                is UiText -> out.add(n.text)
                else -> Unit
            }
        }
        walk(r.surfaces.panels().single().item.document.body)
        return out
    }

    private fun console() = logs.entries(id).filter { it.kind == LogKind.CONSOLE }.map { it.text }

    private fun saved(name: String) = EditorEvent(EditorEvent.SAVED, PluginFile(1, name, null, "Python"), true)

    @Test
    fun theTemplateShowsItsPanelAndRegistersItsCommand() {
        val r = start()
        assertEquals("Template", r.surfaces.panels().single().item.title)
        assertTrue(panelTexts(r).contains("Saves counted: 0"))
        assertEquals(listOf("template.hello"), r.commands(id).map { it.command })
        assertTrue(logs.entries(id).none { it.kind == LogKind.ERROR || it.kind == LogKind.DENIED })
    }

    @Test
    fun theTemplateCountsSavesKeepsTheCountAndCanResetIt() {
        val r = start()
        r.editorEvent(saved("a.py"))
        r.editorEvent(saved("b.py"))
        settle(r)
        assertTrue(panelTexts(r).toString(), panelTexts(r).containsAll(listOf("Saves counted: 2", "Last saved: b.py")))
        r.action(id, "panel", "stats", "reset", null, emptyMap())
        settle(r)
        assertTrue(panelTexts(r).contains("Saves counted: 0"))
    }

    @Test
    fun theCommandWritesItsGreetingToTheLog() {
        val r = start()
        r.run(id, "template.hello")
        settle(r)
        assertEquals(listOf("Hello"), console())
    }

    @Test
    fun withTheSlackPermissionsSwitchedOffThePluginStillRunsAndSaysSo() {
        val r = start(slackOff = setOf("editor.events", "editor.read"))
        assertTrue(panelTexts(r).any { it.contains("switched off") })
        r.editorEvent(saved("a.py"))
        r.run(id, "template.hello")
        settle(r)
        assertTrue(panelTexts(r).contains("Saves counted: 0"))
        // The plugin says in its log that it is not following saves, then the command writes its greeting without a file name.
        assertEquals(
            listOf(
                "Not following saves: The permission \"editor.events\" is switched off for this plugin.",
                "Hello (reading the open file is switched off)",
            ),
            console(),
        )
    }
}
