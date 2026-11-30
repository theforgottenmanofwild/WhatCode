package com.whatcode.lsp

import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LspSettingsTest {

    private class MapStore : ValueStore {
        val map = HashMap<String, Any?>()
        override fun get(key: String): Any? = map[key]
        override fun put(key: String, value: Any?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    @Test
    fun anAddressIsAHostAndAPort() {
        assertEquals(LspSettings.Address("192.168.1.5", 2087), LspSettings.parse("192.168.1.5:2087"))
        assertEquals(LspSettings.Address("my-box.local", 1), LspSettings.parse(" my-box.local:1 "))
        assertEquals(LspSettings.Address("localhost", 65535), LspSettings.parse("localhost:65535"))
        assertEquals(LspSettings.Address("::1", 7000), LspSettings.parse("[::1]:7000"))
        assertEquals("[::1]:7000", LspSettings.parse("[::1]:7000").toString())
        assertEquals("host:80", LspSettings.parse("host:80").toString())
    }

    @Test
    fun anythingElseIsNotAnAddress() {
        for (bad in listOf("", "host", "host:", ":80", "host:0", "host:65536", "host:abc", "host:123456", "http://host:80", "host:80/path", "a b:80", "a:b:80", "[::1]", "[::1]80", ".host:80", "host.:80", "ho!st:80", "[host]:80")) {
            assertNull("accepted: $bad", LspSettings.parse(bad))
        }
    }

    @Test
    fun aLanguageIsOffUntilSwitchedOnAndNeedsAGoodAddress() {
        val s = LspSettings(MapStore())
        assertFalse(s.enabled("Kotlin"))
        assertNull(s.server("Kotlin"))
        s.setEnabled("Kotlin", true)
        assertTrue(s.needsAddress("Kotlin"))
        assertNull(s.server("Kotlin"))
        assertTrue(s.setAddress("Kotlin", "10.0.0.2:5007"))
        assertFalse(s.needsAddress("Kotlin"))
        assertEquals(LspSettings.Address("10.0.0.2", 5007), s.server("Kotlin"))
        s.setEnabled("Kotlin", false)
        assertNull(s.server("Kotlin"))
        assertEquals("10.0.0.2:5007", s.addressText("Kotlin"))
    }

    @Test
    fun aBadAddressIsRefusedAndKeepsTheOldOne() {
        val s = LspSettings(MapStore())
        assertTrue(s.setAddress("Python", "host:1"))
        assertFalse(s.setAddress("Python", "nonsense"))
        assertEquals("host:1", s.addressText("Python"))
        assertTrue(s.setAddress("Python", "  "))
        assertEquals("", s.addressText("Python"))
    }

    @Test
    fun eachLanguageHasItsOwnChoices() {
        val s = LspSettings(MapStore())
        s.setEnabled("C", true)
        s.setAddress("C", "h:1")
        s.setEnabled("C++", true)
        s.setAddress("C++", "h:2")
        s.setEnabled("C#", false)
        assertEquals(1, s.server("C")!!.port)
        assertEquals(2, s.server("C++")!!.port)
        assertNull(s.server("C#"))
        assertEquals(listOf("c", "cpp", "csharp", "go_module", "json_with_comments"), listOf("C", "C++", "C#", "Go module", "JSON with comments").map { LspSettings.slug(it) })
        assertEquals(setOf("c", "cpp", "csharp"), listOf("C", "C++", "C#").map { LspSettings.slug(it) }.toSet())
    }

    @Test
    fun theLanguageIdIsWhatServersExpect() {
        assertEquals("kotlin", LspSettings.languageId("Kotlin"))
        assertEquals("cpp", LspSettings.languageId("C++"))
        assertEquals("csharp", LspSettings.languageId("C#"))
        assertEquals("shellscript", LspSettings.languageId("Shell"))
        assertEquals("jsonc", LspSettings.languageId("JSON with comments"))
    }

    @Test
    fun onlyKeysThisClassSavesAreRecognisedForBackups() {
        assertTrue(LspSettings.isOn("kotlin.on"))
        assertTrue(LspSettings.isAddressKey("cpp.address"))
        assertFalse(LspSettings.isOn(".on"))
        assertFalse(LspSettings.isOn("Kotlin.on"))
        assertFalse(LspSettings.isOn("kotlin.address"))
        assertFalse(LspSettings.isAddressKey("kotlin.on"))
        assertFalse(LspSettings.isAddressKey("a b.address"))
    }
}
