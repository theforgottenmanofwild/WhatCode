package com.whatcode.plugins

import com.whatcode.plugins.data.PluginData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PluginSettingsFileTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val settings = """,
        "settings":[
          {"key":"done","type":"boolean","title":"Show finished"},
          {"key":"limit","type":"number","title":"Most","min":-5,"max":500,"default":50},
          {"key":"label","type":"text","title":"Label","maxLength":8,"default":"TODO"},
          {"key":"sort","type":"choice","title":"Sort","options":["line",{"value":"age","label":"Age"}]}
        ]"""

    private fun manifest() = PluginTestData.parsed(PluginTestData.manifest(extra = settings))

    @Test
    fun declaredSettingsAreReadWithTheirDefaults() {
        val m = manifest()
        assertEquals(listOf("done", "limit", "label", "sort"), m.settings.map { it.key })
        assertEquals(listOf<Any>(false, 50L, "TODO", "line"), m.settings.map { it.default })
        assertEquals("Age", m.setting("sort")!!.labelOf("age"))
    }

    @Test
    fun whatCannotBeUsedStopsTheManifest() {
        val bad = listOf(
            """{}""",
            """[1]""",
            """[{"key":"1x","type":"boolean","title":"t"}]""",
            """[{"key":"x","type":"colour","title":"t"}]""",
            """[{"key":"x","type":"boolean"}]""",
            """[{"key":"x","type":"boolean","title":"a\nb"}]""",
            """[{"key":"x","type":"boolean","title":"t","default":1}]""",
            """[{"key":"x","type":"number","title":"t","min":3,"max":2}]""",
            """[{"key":"x","type":"number","title":"t","max":2,"default":3}]""",
            """[{"key":"x","type":"text","title":"t","maxLength":2,"default":"abc"}]""",
            """[{"key":"x","type":"choice","title":"t","options":[]}]""",
            """[{"key":"x","type":"choice","title":"t","options":["a","a"]}]""",
            """[{"key":"x","type":"boolean","title":"t"},{"key":"x","type":"boolean","title":"u"}]""",
        )
        for (list in bad) {
            val p = PluginManifestFile.parse(PluginTestData.manifest(extra = ""","settings":$list"""))
            assertNull("accepted: $list", p.manifest)
            assertNotNull(p.error)
        }
    }

    @Test
    fun aSavedValueThatNoLongerFitsReadsAsTheDefault() {
        val data = PluginData.of(folder.newFolder())
        val config = PluginConfig(manifest(), data)
        assertNull(config.set("limit", 7L))
        assertEquals(7L, config.value("limit"))
        assertNotNull(config.set("limit", 501L))
        assertNotNull(config.set("limit", "7"))
        assertNotNull(config.set("label", "much too long"))
        assertNotNull(config.set("sort", "name"))
        assertNotNull(config.set("nothing", true))
        data.saveSetting("limit", 9000L)
        data.saveSetting("sort", "gone")
        assertEquals(50L, config.value("limit"))
        assertEquals("line", config.value("sort"))
        assertNull(config.value("nothing"))
        assertTrue(config.all().keys.containsAll(listOf("done", "limit", "label", "sort")))
        config.set("done", true)
        config.reset()
        assertEquals(false, config.value("done"))
    }
}
