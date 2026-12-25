package com.whatcode.plugins.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsScopeTest {
    private val written = ArrayList<String>()
    private val store = object : AppSettingsStore {
        override fun read(file: String): Map<String, Any?> = emptyMap()
        override fun write(file: String, key: String, value: Any?) {
            written.add("$file/$key")
        }
    }

    private fun run(method: String, vararg args: Pair<String, Any?>) =
        AppSettingsCalls.run(method, mapOf(*args), store) { it == "appearance" }

    @Test
    fun onlyTheGrantedSectionsAreReached() {
        val listed = (run("settings.list") as ApiResult.Ok).value as Map<*, *>
        assertEquals(setOf("appearance"), listed.keys)
        assertTrue(run("settings.set", "section" to "terminal", "key" to "anything", "value" to null) is ApiResult.Err)
        assertTrue(run("settings.set", "section" to "appearance", "key" to "accent", "value" to "plugin:com.a.b:ocean") is ApiResult.Ok)
        assertEquals(listOf("appearance/accent"), written)
    }
}
