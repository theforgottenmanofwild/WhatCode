package com.whatcode.plugins

import com.whatcode.plugins.data.PluginSaved
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What happens to saved data when plugins are installed, updated, removed and restored. */
class PluginStoreDataTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val id = "com.example.todo-lens"
    private val store by lazy { PluginStore(folder.newFolder()) }

    private fun install(version: String = "1.0.0") {
        val zip = PluginTestData.pluginZip(PluginTestData.manifest(version = version))
        store.commit(store.stage(PluginTestData.stream(zip)).staged!!.token, emptySet())
    }

    private fun saved(value: String) = mapOf(id to PluginSaved(mapOf("limit" to 3L), mapOf("k" to "\"$value\"")))

    @Test
    fun anUpdateKeepsTheData() {
        install()
        store.data(id).set("k", "v")
        store.data(id).flush()
        install("1.1.0")
        assertEquals("v", store.data(id).get("k"))
    }

    @Test
    fun removingAPluginDeletesItsData() {
        install()
        store.data(id).set("k", "v")
        store.data(id).flush()
        store.remove(id)
        assertTrue(store.saved().isEmpty())
        install()
        assertEquals(0, store.data(id).keyCount())
    }

    @Test
    fun aRestoreReplacesWhatAnInstalledPluginHas() {
        install()
        store.data(id).set("old", 1L)
        store.restore(saved("new"))
        assertEquals(listOf("k"), store.data(id).keys())
        assertEquals(3L, store.data(id).savedSetting("limit"))
        store.restore(mapOf(id to PluginSaved(emptyMap(), emptyMap())))
        assertEquals(0, store.data(id).keyCount())
        // An installed plugin is in every backup, so that a restore can clear it.
        assertTrue(store.saved().getValue(id).isEmpty)
    }

    @Test
    fun dataForAPluginThatIsNotInstalledWaitsForIt() {
        store.restore(saved("waiting"))
        assertTrue(store.list().isEmpty())
        assertEquals("\"waiting\"", store.saved().getValue(id).data["k"])
        install()
        assertEquals("waiting", store.data(id).get("k"))
        assertEquals(3L, store.data(id).savedSetting("limit"))
    }

    @Test
    fun syncedDataIsNotHandedToAPluginThatCanRunPrograms() {
        val runs = """[{"name":"terminal.run","scope":["git"],"mode":"strict","reason":"r"}]"""
        for ((fromSync, keys) in listOf(true to 0, false to 1)) {
            val store = PluginStore(folder.newFolder())
            store.restore(saved("waiting"), fromSync)
            val zip = PluginTestData.pluginZip(PluginTestData.manifest(permissions = runs))
            store.commit(store.stage(PluginTestData.stream(zip)).staged!!.token, emptySet())
            assertEquals(keys, store.data(id).keyCount())
        }
        // One that cannot run programs takes what was synced.
        store.restore(saved("waiting"), fromSync = true)
        install()
        assertEquals("waiting", store.data(id).get("k"))
    }

    @Test
    fun aRestoreWithAnIdThatIsNotOneIsIgnored() {
        store.restore(mapOf("../x" to PluginSaved(emptyMap(), mapOf("k" to "1"))))
        assertFalse(store.saved().containsKey("../x"))
    }
}
