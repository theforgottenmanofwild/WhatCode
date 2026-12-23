package com.whatcode.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsIndexTest {
    private fun titles(query: String) = SettingsIndex.search(query).map { it.title }

    @Test
    fun blankQueryFindsNothing() {
        assertTrue(SettingsIndex.search("   ").isEmpty())
    }

    @Test
    fun everyWordMustMatchWhateverTheCase() {
        assertEquals(listOf("Autosave", "Code editor"), titles("AUTOSAVE"))
        assertEquals(listOf("Row menu"), titles("row  actions"))
        assertTrue(titles("autosave zzz").isEmpty())
    }

    @Test
    fun titleMatchesComeFirst() {
        assertEquals("Terminal", titles("terminal").first())
    }

    @Test
    fun findsPagesByWhatIsOnThem() {
        assertTrue("Typing" in titles("pinch"))
        assertTrue("Appearance" in titles("dark"))
    }

    @Test
    fun eachPageIsListedOnce() {
        assertEquals(SettingsIndex.entries.size, SettingsIndex.entries.map { it.page }.toSet().size)
    }
}
