package com.whatcode.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsIndexTest {
    private fun titles(query: String) = SettingsIndex.search(query).map { it.title }

    @Test
    fun `settings moved off the Tabs page are found on their new pages`() {
        assertTrue("Files and recovery" in titles("crash"))
        assertTrue("Preview and web view" in titles("javascript preview"))
        assertTrue("Layout and sidebar" in titles("split view"))
        assertTrue("Layout and sidebar" in titles("bookmarks sidebar"))
        assertTrue("Tabs" !in titles("javascript"))
    }

    @Test
    fun `settings gathered from several pages are found on their new pages`() {
        assertTrue("Appearance" in titles("pinch zoom"))
        assertTrue("Typing" !in titles("pinch"))
        assertTrue("Bars and chrome" in titles("status bar"))
        assertTrue("Git" in titles("rebase"))
        assertTrue("Archives and APKs" in titles("extract folder"))
    }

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
        assertTrue("Typing" in titles("quotes"))
        assertTrue("Appearance" in titles("dark"))
    }

    @Test
    fun eachPageIsListedOnce() {
        assertEquals(SettingsIndex.entries.size, SettingsIndex.entries.map { it.page }.toSet().size)
    }
}
