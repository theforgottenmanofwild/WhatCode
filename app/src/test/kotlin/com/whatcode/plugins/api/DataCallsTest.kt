package com.whatcode.plugins.api

import com.whatcode.plugins.PluginConfig
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.data.PluginData
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataCallsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val data by lazy { PluginData.of(folder.newFolder()) }
    private val config by lazy {
        val settings = ""","settings":[{"key":"limit","type":"number","title":"Most","min":1,"max":9,"default":3}]"""
        PluginConfig(PluginTestData.parsed(PluginTestData.manifest(extra = settings)), data)
    }

    private fun call(method: String, vararg args: Pair<String, Any?>) = StorageCalls.run(method, mapOf(*args), data, config)

    private fun value(result: ApiResult) = (result as ApiResult.Ok).value
    private fun code(result: ApiResult) = (result as ApiResult.Err).code

    @Test
    fun storageCalls() {
        value(call("storage.set", "key" to "a", "value" to listOf(1L)))
        assertEquals(listOf(1L), value(call("storage.get", "key" to "a")))
        assertEquals(null, value(call("storage.get", "key" to "b")))
        assertEquals(listOf("a"), value(call("storage.keys")))
        assertEquals(true, value(call("storage.delete", "key" to "a")))
        assertEquals(0, value(call("storage.clear")))
        assertEquals(ApiError.INVALID_ARGUMENT, code(call("storage.set", "key" to "a")))
        assertEquals(ApiError.INVALID_ARGUMENT, code(call("storage.get")))
        assertEquals(ApiError.QUOTA_EXCEEDED, code(call("storage.set", "key" to "a", "value" to "x".repeat(PluginData.MAX_VALUE_BYTES))))
    }

    @Test
    fun configCalls() {
        assertEquals(3L, value(call("config.get", "key" to "limit")))
        value(call("config.set", "key" to "limit", "value" to 4L))
        assertEquals(mapOf("limit" to 4L), value(call("config.all")))
        assertEquals(ApiError.INVALID_ARGUMENT, code(call("config.set", "key" to "limit", "value" to 40L)))
        assertEquals(ApiError.NOT_DECLARED, code(call("config.get", "key" to "other")))
        assertEquals(ApiError.NOT_DECLARED, code(call("config.set", "key" to "other", "value" to 1L)))
    }

    private class Settings : AppSettingsStore {
        val files = HashMap<String, HashMap<String, Any?>>()
        var writes = 0
        override fun read(file: String): Map<String, Any?> = files[file].orEmpty()
        override fun write(file: String, key: String, value: Any?) {
            writes++
            val f = files.getOrPut(file) { HashMap() }
            if (value == null) f.remove(key) else f[key] = value
        }
    }

    @Test
    fun appSettingsAreReadAndWrittenAsABackupHoldsThem() {
        val store = Settings()
        store.files["editor"] = hashMapOf("tab_width" to 4, "not_a_setting" to "secret")
        fun app(method: String, vararg args: Pair<String, Any?>) = AppSettingsCalls.run(method, mapOf(*args), store)

        assertEquals(4, value(app("settings.get", "section" to "editor", "key" to "tab_width")))
        assertEquals(mapOf("tab_width" to 4), (value(app("settings.list")) as Map<*, *>)["editor"])
        value(app("settings.set", "section" to "editor", "key" to "word_wrap", "value" to false))
        assertEquals(false, store.files.getValue("editor")["word_wrap"])
        value(app("settings.set", "section" to "editor", "key" to "tab_width", "value" to 2L))
        assertEquals(2, store.files.getValue("editor")["tab_width"])
        // The same value again is not written.
        value(app("settings.set", "section" to "editor", "key" to "tab_width", "value" to 2L))
        assertEquals(2, store.writes)
        value(app("settings.set", "section" to "editor", "key" to "tab_width", "value" to null))
        assertEquals(null, store.files.getValue("editor")["tab_width"])

        for (bad in listOf(
            app("settings.get", "section" to "remote_private", "key" to "x"),
            app("settings.get", "section" to "editor", "key" to "not_a_setting"),
            app("settings.set", "section" to "editor", "key" to "tab_width", "value" to "wide"),
            app("settings.set", "section" to "editor", "key" to "tab_width", "value" to 9999L),
            app("settings.set", "section" to "editor", "key" to "tab_width"),
        )) assertEquals(ApiError.INVALID_ARGUMENT, code(bad))
        assertEquals("settings.write", AppSettingsCalls.permission("settings.set"))
        assertEquals("settings.read", AppSettingsCalls.permission("settings.list"))
    }
}
