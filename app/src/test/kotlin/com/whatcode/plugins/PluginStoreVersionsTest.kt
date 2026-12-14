package com.whatcode.plugins

import com.whatcode.plugins.PluginTestData.manifest
import com.whatcode.plugins.PluginTestData.pluginZip
import com.whatcode.plugins.PluginTestData.stream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Where a plugin came from, staying on a version and going back. */
class PluginStoreVersionsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val id = "com.example.todo-lens"
    private lateinit var store: PluginStore

    private val perms = """[{"name":"net.fetch","scope":["a.com"],"mode":"slack","reason":"r","risky":true}]"""
    private val here = PluginOrigin(repo = "octo/todo-lens", ref = "v1.0.0")

    @Before
    fun setUp() {
        store = PluginStore(File(tmp.root, "plugins"))
    }

    private fun install(version: String, origin: PluginOrigin? = here, pin: Boolean = false): InstalledPlugin {
        val r = store.stage(stream(pluginZip(manifest(version = version, permissions = perms))), origin, pin)
        assertNull(r.error)
        return store.commit(r.staged!!.token, emptySet())!!
    }

    @Test
    fun whereItCameFromAndThePinAreKept() {
        install("1.0.0", pin = true)
        assertEquals(here, store.get(id)!!.state.origin)
        assertTrue(store.get(id)!!.state.pinned)
        store.setEnabled(id, false)
        assertEquals(here, store.get(id)!!.state.origin)
    }

    @Test
    fun anOlderVersionCanBeBroughtBackAfterItsReview() {
        install("1.0.0")
        install("1.10.0")
        install("1.2.0")
        assertEquals(listOf("1.10.0", "1.0.0"), store.kept(id))
        val staged = store.stageKept(id, "1.0.0").staged!!
        assertEquals("1.2.0", store.get(id)!!.manifest.version)
        assertTrue(staged.pin)
        store.commit(staged.token, emptySet())
        assertEquals("1.0.0", store.get(id)!!.manifest.version)
        assertTrue(store.get(id)!!.state.pinned)
        assertEquals("octo/todo-lens", store.get(id)!!.state.origin?.repo)
        assertEquals(listOf("1.10.0", "1.2.0"), store.kept(id))
    }

    @Test
    fun onlyAKeptVersionCanBeBroughtBack() {
        install("1.0.0")
        assertNotNull(store.stageKept(id, "1.0.0").error)
        assertNotNull(store.stageKept(id, "../1.0.0").error)
        assertNotNull(store.stageKept("com.example.none", "1.0.0").error)
    }

    @Test
    fun anApprovalOnFirstUseDoesNotFollowToAnotherPlace() {
        install("1.0.0")
        store.approveFirstUse(id, "net.fetch")
        assertEquals(setOf("net.fetch"), install("1.1.0", here.copy(ref = "v1.1.0")).state.firstUse)
        assertEquals(emptySet<String>(), install("1.2.0", PluginOrigin(repo = "evil/todo-lens")).state.firstUse)
    }

    @Test
    fun removingAPluginDropsTheUpdateThatWaits() {
        install("1.0.0")
        val next = store.stage(stream(pluginZip(manifest(version = "1.1.0", permissions = perms))), here).staged!!
        assertTrue(store.hold(next.token))
        assertEquals("1.1.0", store.pending(id)?.version)
        assertEquals(listOf(id), store.list().map { it.manifest.id })
        store.remove(id)
        assertNull(store.pending(id))
    }
}
