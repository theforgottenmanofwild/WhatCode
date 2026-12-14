package com.whatcode.plugins.web

import com.whatcode.plugins.PluginOrigin
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.PluginTestData.manifest
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PluginUpdaterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val id = "com.example.todo-lens"
    private val github = FakeGitHub()
    private lateinit var store: PluginStore
    private lateinit var updater: PluginUpdater

    private val one = """[{"name":"editor.read","scope":"open","mode":"strict","reason":"r"}]"""
    private val two = """[{"name":"editor.read","scope":"open","mode":"strict","reason":"r"},{"name":"ui.keys","mode":"slack","reason":"r"}]"""

    @Before
    fun setUp() {
        store = PluginStore(File(tmp.root, "plugins"))
        updater = PluginUpdater(store, RepoClient(github))
        github.release("v1.0.0", manifest(version = "1.0.0", permissions = one))
        val client = RepoClient(github)
        val staged = PluginFetch.stage(client, store, github.repo, RepoVersion("v1.0.0", assetUrl = github.asset("v1.0.0")), pin = false)
        store.commit(staged.staged!!.token, emptySet())
    }

    private fun publish(version: String, permissions: String = one, extra: String = "") {
        github.release("v$version", manifest(version = version, permissions = permissions, extra = extra))
        github.lists(listOf("v1.0.0", "v$version"), assets = setOf("v1.0.0", "v$version"))
    }

    private fun installed() = store.get(id)!!

    @Test
    fun aDownloadedPluginKeepsWhereItCameFrom() {
        assertEquals(PluginOrigin(repo = "octo/todo-lens", ref = "v1.0.0"), installed().state.origin)
    }

    @Test
    fun nothingHappensWithoutANewerVersion() {
        github.lists(listOf("v1.0.0"), assets = setOf("v1.0.0"))
        assertNull(updater.check(id))
    }

    @Test
    fun anUpdateThatAsksForNothingMoreIsInstalled() {
        publish("1.1.0")
        assertEquals(UpdateOutcome.Kind.UPDATED, updater.check(id)?.kind)
        assertEquals("1.1.0", installed().manifest.version)
        assertEquals("v1.1.0", installed().state.origin?.ref)
        assertEquals(listOf("1.0.0"), store.kept(id))
        assertNull(updater.check(id))
    }

    @Test
    fun anUpdateThatAsksForMoreWaitsWhileTheOldOneRuns() {
        publish("1.1.0", two)
        assertEquals(UpdateOutcome.Kind.WAITING, updater.check(id)?.kind)
        assertEquals("1.0.0", installed().manifest.version)
        assertEquals("1.1.0", store.pending(id)?.version)
        // It is told once, and not downloaded again.
        assertNull(updater.check(id))

        val token = store.openPending(id)!!
        store.discard(token)
        assertEquals("1.1.0", store.pending(id)?.version)
        store.commit(store.openPending(id)!!, emptySet())
        assertEquals("1.1.0", installed().manifest.version)
        assertNull(store.pending(id))
    }

    @Test
    fun aVersionThatWasTurnedDownIsNotOfferedAgain() {
        publish("1.1.0", two)
        updater.check(id)
        store.skip(id, "1.1.0")
        assertNull(store.pending(id))
        assertNull(updater.check(id))
        publish("1.2.0", two)
        assertEquals("1.2.0", updater.check(id)?.detail)
    }

    @Test
    fun aPinnedPluginIsLeftAlone() {
        publish("1.1.0")
        store.setPinned(id, true)
        github.asked.clear()
        assertNull(updater.check(id))
        assertEquals(emptyList<String>(), github.asked)
    }

    @Test
    fun aBuiltPluginIsOnlyReported() {
        publish("1.1.0", extra = ""","source":{"kind":"build","build":"make"}""")
        assertEquals(UpdateOutcome.Kind.AVAILABLE, updater.check(id)?.kind)
        assertEquals("1.0.0", installed().manifest.version)
        assertEquals("v1.1.0", installed().state.available)
        assertNull(updater.check(id))
    }

    @Test
    fun aPluginThatTurnedUpdatingOffIsOnlyToldAbout() {
        // The installed version's own word counts.
        github.release("v1.0.1", manifest(version = "1.0.1", permissions = one, extra = ""","autoUpdate":false"""))
        store.commit(PluginFetch.stage(RepoClient(github), store, github.repo, RepoVersion("v1.0.1", assetUrl = github.asset("v1.0.1")), false).staged!!.token, emptySet())
        publish("1.1.0")
        assertEquals(UpdateOutcome.Kind.AVAILABLE, updater.check(id)?.kind)
        assertEquals("1.0.1", installed().manifest.version)
    }

    @Test
    fun aRepositoryThatNowHoldsAnotherPluginOrCannotBeReachedChangesNothing() {
        github.release("v1.1.0", manifest(id = "com.example.other", version = "1.1.0", permissions = one))
        github.lists(listOf("v1.1.0"), assets = setOf("v1.1.0"))
        assertEquals(UpdateOutcome.Kind.FAILED, updater.check(id)?.kind)
        github.offline = true
        assertEquals("No network.", updater.check(id)?.detail)
        assertEquals("1.0.0", installed().manifest.version)
    }

    @Test
    fun aDownloadThatDisagreesWithTheRepositoryIsRefused() {
        github.manifestAt("v1.1.0", manifest(version = "1.1.0", permissions = one))
        github.put(github.asset("v1.1.0"), com.whatcode.plugins.PluginTestData.pluginZip(manifest(id = "com.example.other", version = "1.1.0")))
        github.lists(listOf("v1.1.0"), assets = setOf("v1.1.0"))
        assertEquals(UpdateOutcome.Kind.FAILED, updater.check(id)?.kind)
        assertNull(store.get("com.example.other"))
    }
}
