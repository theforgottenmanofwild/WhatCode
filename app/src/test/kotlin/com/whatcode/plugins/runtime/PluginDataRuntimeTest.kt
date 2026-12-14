package com.whatcode.plugins.runtime

import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.PluginConfig
import com.whatcode.plugins.PluginManifest
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.AppSettingsStore
import com.whatcode.plugins.api.PluginApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Storage and settings from a plugin's side, with the real engine (so only where its library loads). */
class PluginDataRuntimeTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val logs = PluginLogs()
    private var runner: PluginRunner? = null
    private var allow: Boolean? = true
    private var asked = 0
    private val values = HashMap<String, Any?>()

    private val app = object : PluginApp {
        override fun activeFile(reply: (ActiveFile?) -> Unit) = reply(null)
        override fun appSettings() = object : AppSettingsStore {
            override fun read(file: String): Map<String, Any?> = if (file == "editor") values else emptyMap()
            override fun write(file: String, key: String, value: Any?) {
                values[key] = value
            }
        }

        override fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit) {
            asked++
            reply(allow)
        }
    }

    private val id = "com.example.todo-lens"

    @After
    fun tearDown() {
        runner?.close()
    }

    private fun start(code: String, permissions: String = "[]"): Pair<PluginStore, PluginRunner> {
        assumeTrue("The script engine does not load here.", NativeJsEngine.available)
        val store = PluginStore(folder.newFolder())
        val extra = ""","settings":[{"key":"limit","type":"number","title":"Most","min":1,"max":9,"default":3}]"""
        val manifest = PluginTestData.manifest(permissions = permissions, extra = extra)
        store.commit(store.stage(PluginTestData.stream(PluginTestData.zip("plugin.json" to manifest, "main.js" to code))).staged!!.token, emptySet())
        val r = PluginRunner(store, { File("src/main/assets/plugins/prelude.js").readText() }, NativeJsEngine, app, logs, clock = TestClock())
        runner = r
        r.appStarted()
        settle(r)
        return store to r
    }

    private fun settle(r: PluginRunner) = repeat(8) { r.await() }

    private fun console() = logs.entries(id).filter { it.kind == LogKind.CONSOLE }.map { it.text }

    @Test
    fun whatAPluginStoresIsWrittenToItsFolder() {
        val (store, _) = start(
            """
            (async () => {
              await whatcode.storage.set('seen', [1, 2]);
              const r = await whatcode.storage.get('seen');
              console.log(JSON.stringify(r.value));
              console.log((await whatcode.storage.set('k', undefined)).error.code);
            })();
            """,
        )
        assertEquals(listOf("[1,2]", "invalid_argument"), console())
        assertEquals("""{"format":1,"data":{"seen":[1,2]},"settings":{}}""", File(store.data(id).let { folderOf(store) }, "data.json").readText())
    }

    private fun folderOf(store: PluginStore): File = store.get(id)!!.dir.parentFile!!.parentFile!!

    @Test
    fun aPluginReadsItsSettingsAndHearsOfAChange() {
        val (store, r) = start(
            """
            whatcode.config.onChange((v) => console.log('now ' + v.limit));
            (async () => console.log('at ' + (await whatcode.config.get('limit')).value))();
            """,
        )
        PluginConfig(store.get(id)!!.manifest, store.data(id)).set("limit", 7L)
        r.configChanged(id)
        settle(r)
        assertEquals(listOf("at 3", "now 7"), console())
    }

    @Test
    fun theAppsSettingsNeedTheirPermissions() {
        start(
            """
            (async () => {
              const r = await whatcode.settings.set('editor', 'tab_width', 2);
              console.log(r.error.code + ' ' + r.error.permission);
            })();
            """,
        )
        assertEquals(listOf("permission_denied settings.write"), console())
        assertEquals(null, values["tab_width"])
    }

    @Test
    fun writingASettingIsAskedAboutOnFirstUse() {
        start(
            """
            (async () => {
              console.log((await whatcode.settings.set('editor', 'tab_width', 2)).ok);
              console.log((await whatcode.settings.get('editor', 'tab_width')).value);
            })();
            """,
            """[{"name":"settings.read","mode":"strict","reason":"r"},{"name":"settings.write","mode":"slack","reason":"r"}]""",
        )
        assertEquals(1, asked)
        assertEquals(listOf("true", "2"), console())
    }
}
