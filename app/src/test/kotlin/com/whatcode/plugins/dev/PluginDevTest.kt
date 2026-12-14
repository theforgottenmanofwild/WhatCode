package com.whatcode.plugins.dev

import com.whatcode.plugins.InstalledPlugin
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.runtime.LogLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Loading a plugin from a folder, and reading the folder again after a save. */
class PluginDevTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val id = "com.example.todo-lens"
    private lateinit var store: PluginStore
    private lateinit var dir: File

    private val read = """{"name":"editor.read","scope":"active","mode":"slack","reason":"r"}"""
    private val fetch = """{"name":"net.fetch","scope":["api.github.com"],"mode":"slack","reason":"r"}"""

    @Before
    fun setUp() {
        store = PluginStore(File(tmp.root, "plugins"))
        dir = tmp.newFolder("dev")
        write(manifest = PluginTestData.manifest(permissions = "[$read]"), main = "// one\n")
    }

    private fun write(manifest: String? = null, main: String? = null) {
        manifest?.let { File(dir, "plugin.json").writeText(it) }
        main?.let { File(dir, "main.js").writeText(it) }
    }

    private fun installed(slackOff: Set<String> = emptySet()): InstalledPlugin {
        val staged = PluginDev.link(store, dir)
        assertNull(staged.error)
        return store.commit(staged.staged!!.token, slackOff)!!
    }

    @Test
    fun aLinkedFolderIsStagedForTheReviewWithItsFolderAsItsOrigin() {
        val result = PluginDev.link(store, dir)
        val staged = result.staged!!
        assertEquals(dir.absoluteFile.normalize().path, staged.origin!!.dev)
        assertNull(store.get(id))
    }

    @Test
    fun theFolderIsTheOriginOfTheInstalledPluginAndItsFilesAreTheFoldersFiles() {
        val plugin = installed()
        assertEquals(dir.absoluteFile.normalize().path, plugin.state.origin?.dev)
        assertEquals("// one\n", File(plugin.dir, "main.js").readText())
    }

    @Test
    fun aFolderThatCannotBeUsedGivesAnErrorAndStagesNothing() {
        File(dir, "plugin.json").delete()
        val result = PluginDev.link(store, dir)
        assertNull(result.staged)
        assertNotNull(result.error)
    }

    @Test
    fun theSameVersionCanBeLinkedAgainBecauseTheFilesChangeWhileTheVersionDoesNot() {
        installed()
        assertNotNull(PluginDev.link(store, dir).staged)
    }

    @Test
    fun aZipOfTheSameVersionIsStillRefused() {
        installed()
        val zip = PluginTestData.pluginZip(PluginTestData.manifest(permissions = "[$read]"))
        assertTrue(store.stage(PluginTestData.stream(zip)).error!!.contains("already installed"))
    }

    @Test
    fun aFolderThatHasNotChangedIsLeftAlone() {
        val before = installed()
        assertTrue(PluginDev.reload(store, id) is PluginDev.Reload.Unchanged)
        assertEquals(before.state.revision, store.get(id)!!.state.revision)
    }

    @Test
    fun changedFilesAreAnUpdateOfTheSameVersionAndTheDecisionsAreKept() {
        val before = installed(slackOff = setOf("editor.read"))
        write(main = "// two\n")
        val done = PluginDev.reload(store, id) as PluginDev.Reload.Done
        assertEquals("// two\n", File(done.plugin.dir, "main.js").readText())
        val now = store.get(id)!!
        assertEquals(before.state.revision + 1, now.state.revision)
        assertEquals(setOf("editor.read"), now.state.slackOff)
        assertEquals(before.state.installedAt, now.state.installedAt)
        assertEquals(dir.absoluteFile.normalize().path, now.state.origin?.dev)
        assertNull(store.pending(id))
    }

    @Test
    fun aFileAddedOrTakenAwayCountsAsAChange() {
        installed()
        File(dir, "extra.js").writeText("1")
        assertTrue(PluginDev.reload(store, id) is PluginDev.Reload.Done)
        assertTrue(File(store.get(id)!!.dir, "extra.js").isFile)
        File(dir, "extra.js").delete()
        assertTrue(PluginDev.reload(store, id) is PluginDev.Reload.Done)
        assertFalse(File(store.get(id)!!.dir, "extra.js").exists())
    }

    @Test
    fun aVersionNumberThatGoesUpIsAnUpdateToo() {
        installed()
        write(manifest = PluginTestData.manifest(version = "1.3.0", permissions = "[$read]"))
        val done = PluginDev.reload(store, id) as PluginDev.Reload.Done
        assertEquals("1.3.0", done.plugin.manifest.version)
    }

    @Test
    fun filesThatAskForMoreWaitForTheReviewWhileTheApprovedOnesStay() {
        installed()
        write(manifest = PluginTestData.manifest(permissions = "[$read,$fetch]"), main = "// two\n")
        val waiting = PluginDev.reload(store, id)
        assertTrue(waiting is PluginDev.Reload.Waiting)
        assertEquals("// one\n", File(store.get(id)!!.dir, "main.js").readText())
        assertNull(store.get(id)!!.manifest.permission("net.fetch"))
        assertNotNull(store.pending(id))
    }

    @Test
    fun askingForLessIsPutInPlaceAtOnce() {
        installed()
        write(manifest = PluginTestData.manifest(permissions = "[]"))
        assertTrue(PluginDev.reload(store, id) is PluginDev.Reload.Done)
        assertTrue(store.get(id)!!.manifest.permissions.isEmpty())
    }

    @Test
    fun aHeldReviewIsDroppedWhenTheFolderNoLongerAsksForMore() {
        installed()
        write(manifest = PluginTestData.manifest(permissions = "[$read,$fetch]"))
        assertTrue(PluginDev.reload(store, id) is PluginDev.Reload.Waiting)
        write(manifest = PluginTestData.manifest(permissions = "[$read]"))
        assertTrue(PluginDev.reload(store, id) is PluginDev.Reload.Unchanged)
        assertNull(store.pending(id))
    }

    @Test
    fun aBrokenFolderFailsInWordsAndThePluginGoesOnAsItWas() {
        installed()
        write(manifest = "{ not json")
        val failed = PluginDev.reload(store, id) as PluginDev.Reload.Failed
        assertTrue(failed.message.isNotBlank())
        assertEquals("// one\n", File(store.get(id)!!.dir, "main.js").readText())
        File(dir, "main.js").delete()
        write(manifest = PluginTestData.manifest(permissions = "[$read]"))
        assertTrue(PluginDev.reload(store, id) is PluginDev.Reload.Failed)
    }

    @Test
    fun aFolderThatHoldsAnotherPluginNowIsNotLoadedOverThisOne() {
        installed()
        write(manifest = PluginTestData.manifest(id = "com.example.other", permissions = "[$read]"))
        val failed = PluginDev.reload(store, id) as PluginDev.Reload.Failed
        assertTrue(failed.message, failed.message.contains("com.example.other"))
        assertNull(store.get("com.example.other"))
    }

    @Test
    fun aFolderThatWasDeletedFails() {
        installed()
        dir.deleteRecursively()
        assertTrue(PluginDev.reload(store, id) is PluginDev.Reload.Failed)
        assertNotNull(store.get(id))
    }

    @Test
    fun aPluginThatDidNotComeFromAFolderCannotBeReloaded() {
        val zip = PluginTestData.pluginZip(PluginTestData.manifest(permissions = "[$read]"))
        store.commit(store.stage(PluginTestData.stream(zip)).staged!!.token, emptySet())
        assertTrue(PluginDev.reload(store, id) is PluginDev.Reload.Failed)
        assertTrue(PluginDev.reload(store, "com.example.nothing") is PluginDev.Reload.Failed)
    }

    @Test
    fun stoppingTheReadingKeepsWhatIsInstalledAndDropsAWaitingReview() {
        installed()
        write(manifest = PluginTestData.manifest(permissions = "[$read,$fetch]"))
        PluginDev.reload(store, id)
        assertTrue(store.detach(id))
        val now = store.get(id)!!
        assertNull(now.state.origin)
        assertNull(store.pending(id))
        assertEquals("// one\n", File(now.dir, "main.js").readText())
        assertFalse(store.detach(id))
    }

    @Test
    fun aSaveReloadsOnlyThePluginsWhoseFolderHoldsTheFile() {
        val plugin = installed()
        val root = dir.absoluteFile.normalize().path
        val plugins = listOf(plugin)
        assertEquals(listOf(id), PluginDev.affected(plugins, "$root/main.js"))
        assertEquals(listOf(id), PluginDev.affected(plugins, "$root/src/deep/a.js"))
        assertEquals(listOf(id), PluginDev.affected(plugins, "$root/src/../main.js"))
        assertTrue(PluginDev.affected(plugins, "$root-2/main.js").isEmpty())
        assertTrue(PluginDev.affected(plugins, "$root/.git/HEAD").isEmpty())
        assertTrue(PluginDev.affected(plugins, "$root/node_modules/x/index.js").isEmpty())
        assertTrue(PluginDev.affected(plugins, root).isEmpty())
        assertTrue(PluginDev.affected(plugins, "/somewhere/else.js").isEmpty())
    }

    @Test
    fun aPluginNotLoadedFromAFolderIsNeverAffected() {
        val zip = PluginTestData.pluginZip(PluginTestData.manifest(permissions = "[$read]"))
        val plugin = store.commit(store.stage(PluginTestData.stream(zip)).staged!!.token, emptySet())!!
        assertTrue(PluginDev.affected(listOf(plugin), dir.path + "/main.js").isEmpty())
    }

    @Test
    fun whatAReloadSaysInTheLog() {
        val plugin = installed()
        val done = PluginDev.logLine(PluginDev.Reload.Done(plugin))!!
        assertEquals(LogLevel.INFO, done.first)
        assertTrue(done.second.contains(plugin.manifest.version))
        assertNull(PluginDev.logLine(PluginDev.Reload.Unchanged))
        val waiting = PluginDev.logLine(PluginDev.Reload.Waiting("1.2.0"))!!
        assertEquals(LogLevel.WARN, waiting.first)
        assertTrue(waiting.second.contains("review"))
        val failed = PluginDev.logLine(PluginDev.Reload.Failed("There is no plugin.json in this folder."))!!
        assertEquals(LogLevel.ERROR, failed.first)
        assertTrue(failed.second.contains("There is no plugin.json"))
    }
}
