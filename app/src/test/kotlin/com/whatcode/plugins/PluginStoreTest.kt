package com.whatcode.plugins

import com.whatcode.plugins.PluginTestData.manifest
import com.whatcode.plugins.PluginTestData.pluginZip
import com.whatcode.plugins.PluginTestData.stream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PluginStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var store: PluginStore
    private var clock = 1_700_000_000_000L

    private val id = "com.example.todo-lens"

    private val perms = """[
        {"name":"editor.read","scope":"open","mode":"strict","reason":"a"},
        {"name":"net.fetch","scope":["a.com"],"mode":"slack","reason":"b"},
        {"name":"ui.keys","mode":"slack","reason":"c"}
    ]"""

    @Before
    fun setUp() {
        root = File(tmp.root, "plugins")
        store = PluginStore(root) { clock }
    }

    private fun stage(version: String = "1.0.0", permissions: String = perms): StagedPlugin {
        val r = store.stage(stream(pluginZip(manifest(version = version, permissions = permissions))))
        assertNull(r.error)
        return r.staged!!
    }

    private fun install(version: String = "1.0.0", permissions: String = perms, slackOff: Set<String> = emptySet()): InstalledPlugin =
        store.commit(stage(version, permissions).token, slackOff)!!

    @Test
    fun nothingIsInstalledUntilTheStagedPluginIsApproved() {
        val s = stage()
        assertTrue(store.list().isEmpty())
        assertNull(store.get(id))
        assertFalse(s.isUpdate)
        assertTrue(File(s.dir, "main.js").isFile)
    }

    @Test
    fun anApprovedPluginIsInstalledAndRunsFromItsVersionFolder() {
        val p = install()
        assertEquals(id, store.get(id)!!.manifest.id)
        assertTrue(p.state.enabled)
        assertEquals("1.0.0", p.state.version)
        assertTrue(File(root, "$id/versions/1.0.0/main.js").isFile)
        assertEquals(File(root, "$id/versions/1.0.0").canonicalPath, p.dir.canonicalPath)
        assertEquals(listOf(id), store.list().map { it.manifest.id })
    }

    @Test
    fun slackPermissionsSwitchedOffAtTheReviewStayOff() {
        val p = install(slackOff = setOf("net.fetch", "editor.read", "nothing.here"))
        // Only a declared slack permission can be switched off.
        assertEquals(setOf("net.fetch"), p.state.slackOff)
        assertEquals(setOf("net.fetch"), store.get(id)!!.state.slackOff)
    }

    @Test
    fun theSameVersionIsNotInstalledTwice() {
        install()
        val r = store.stage(stream(pluginZip(manifest(version = "1.0.0", permissions = perms))))
        assertNull(r.staged)
        assertTrue(r.error!!.contains("already installed"))
    }

    @Test
    fun aNewVersionReplacesTheOldOneAndKeepsItsFiles() {
        install("1.0.0")
        val s = stage("1.1.0")
        assertTrue(s.isUpdate)
        assertEquals("1.0.0", s.replaces!!.manifest.version)
        val p = store.commit(s.token, emptySet())!!
        assertEquals("1.1.0", p.state.version)
        assertEquals("1.1.0", store.get(id)!!.manifest.version)
        assertTrue(File(root, "$id/versions/1.0.0/plugin.json").isFile)
        assertEquals(1, store.list().size)
    }

    @Test
    fun anUpdateKeepsOffAPluginThatWasSwitchedOff() {
        install("1.0.0")
        store.setEnabled(id, false)
        store.commit(stage("1.1.0").token, emptySet())
        assertFalse(store.get(id)!!.state.enabled)
    }

    @Test
    fun anUpdateTakesTheChoicesOfItsOwnReview() {
        install("1.0.0", slackOff = setOf("ui.keys"))
        val p = store.commit(stage("1.1.0").token, setOf("net.fetch"))!!
        assertEquals(setOf("net.fetch"), p.state.slackOff)
    }

    @Test
    fun approvalOnFirstUseSurvivesAnUpdateOnlyForAPermissionDeclaredAsBefore() {
        install("1.0.0")
        store.approveFirstUse(id, "net.fetch")
        store.approveFirstUse(id, "editor.read")
        // net.fetch gets another host; editor.read is declared as before.
        val changed = perms.replace("\"a.com\"", "\"a.com\",\"b.com\"")
        val p = store.commit(stage("1.1.0", changed).token, emptySet())!!
        assertEquals(setOf("editor.read"), p.state.firstUse)
    }

    @Test
    fun enablingAndDisablingIsRemembered() {
        install()
        assertTrue(store.setEnabled(id, false))
        assertFalse(PluginStore(root).get(id)!!.state.enabled)
        assertTrue(store.setEnabled(id, true))
        assertTrue(PluginStore(root).get(id)!!.state.enabled)
        assertFalse(store.setEnabled("com.example.missing", true))
    }

    @Test
    fun onlyASlackPermissionCanBeSwitched() {
        install()
        assertTrue(store.setSlack(id, "net.fetch", false))
        assertEquals(setOf("net.fetch"), store.get(id)!!.state.slackOff)
        assertTrue(store.setSlack(id, "net.fetch", true))
        assertTrue(store.get(id)!!.state.slackOff.isEmpty())
        assertFalse(store.setSlack(id, "editor.read", false))
        assertFalse(store.setSlack(id, "fs.write", false))
        assertTrue(store.get(id)!!.state.slackOff.isEmpty())
    }

    @Test
    fun approvalOnFirstUseIsRemembered() {
        install()
        assertTrue(store.approveFirstUse(id, "net.fetch"))
        assertEquals(setOf("net.fetch"), store.get(id)!!.state.firstUse)
        assertFalse(store.approveFirstUse(id, "fs.write"))
    }

    @Test
    fun removingAPluginTakesEverythingOfItAway() {
        install("1.0.0")
        install("1.1.0")
        assertTrue(store.remove(id))
        assertFalse(File(root, id).exists())
        assertNull(store.get(id))
        assertFalse(store.remove(id))
    }

    @Test
    fun aTokenThatIsNotOursReachesNothing() {
        val victim = File(tmp.root, "victim")
        victim.mkdirs()
        File(victim, "plugin.json").writeText(manifest())
        for (bad in listOf("../victim", "..", "", "x", "../../etc", "${File(root, ".staging")}/../../victim")) {
            assertNull(bad, store.staged(bad))
            assertNull(bad, store.commit(bad, emptySet()))
            store.discard(bad)
        }
        assertTrue(File(victim, "plugin.json").isFile)
    }

    @Test
    fun anIdThatIsNotAnIdReachesNothing() {
        install()
        for (bad in listOf("..", "../plugins", "a/b", ".staging", "")) {
            assertNull(bad, store.get(bad))
            assertFalse(bad, store.remove(bad))
            assertFalse(bad, store.setEnabled(bad, false))
        }
        assertNotNull(store.get(id))
    }

    @Test
    fun aDiscardedPluginIsGone() {
        val s = stage()
        store.discard(s.token)
        assertNull(store.staged(s.token))
        assertFalse(s.dir.exists())
    }

    @Test
    fun aStagedPluginThatWasNeverAnsweredIsClearedAfterAWhile() {
        val s = stage()
        s.dir.setLastModified(clock - 2 * 60 * 60 * 1000)
        val fresh = stage("1.1.0")
        store.clearOldStaging()
        assertFalse(s.dir.exists())
        assertTrue(fresh.dir.exists())
    }

    @Test
    fun aFolderThatCannotBeReadIsLeftOutOfTheList() {
        install()
        File(root, "com.example.broken/versions/1.0.0").mkdirs()
        File(root, "com.example.broken/state.json").writeText("{ not json")
        File(root, "com.example.nostate").mkdirs()
        // A folder whose manifest names another id is not trusted either.
        val other = File(root, "com.example.liar")
        File(other, "versions/1.0.0").mkdirs()
        File(other, "versions/1.0.0/plugin.json").writeText(manifest(id = id))
        File(other, "state.json").writeText("""{"version":"1.0.0"}""")
        assertEquals(listOf(id), store.list().map { it.manifest.id })
    }

    @Test
    fun theListIsSortedByName() {
        install()
        val b = manifest(id = "com.example.alpha").replace("Todo Lens", "Alpha")
        store.commit(store.stage(stream(pluginZip(b))).staged!!.token, emptySet())
        assertEquals(listOf("Alpha", "Todo Lens"), store.list().map { it.manifest.name })
    }
}
