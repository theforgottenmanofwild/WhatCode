package com.whatcode.settings

import com.whatcode.bigfile.Saving
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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

    private fun settings(query: String) = SettingsIndex.searchSettings(query).map { it.page.title to it.row.title }

    private fun source(page: Class<*>) = File("src/main/kotlin/${page.name.replace('.', '/')}.kt").readText()

    @Test
    fun findsSingleSettingsByTitleAndDescription() {
        assertEquals("Git" to "Ignore whitespace", settings("ignore whitespace").first())
        assertTrue(("Appearance" to "Indent guides") in settings("indentation faint"))
        assertTrue(("Typing" to "Word wrap") in settings("typing wrap"))
        assertTrue(settings("zzz").isEmpty())
        assertTrue(settings("  ").isEmpty())
    }

    @Test
    fun aPageNameAloneDoesNotListItsSettings() {
        assertTrue(settings("completion").none { it.second == "Letters first" })
    }

    @Test
    fun languageServerSettingsSayWhichPartToOpen() {
        val found = SettingsIndex.searchSettings("format on save").first()
        assertEquals(LspActivity.Part.EDITING, found.row.part)
    }

    @Test
    fun everySettingIsOnAPageThatSearchKnows() {
        val pages = SettingsIndex.entries.map { it.page }.toSet()
        assertTrue(SettingsRows.all.all { it.page in pages })
    }

    /** A title must be on its page, so that a renamed or moved setting is noticed. */
    @Test
    fun everyListedSettingIsWrittenOnItsPage() {
        val fromEnum = Saving.entries.map { it.label }.toSet() + Tweaks.all.map { it.title }
        val missing = SettingsRows.all.filter { row ->
            row.title !in fromEnum &&
                !Regex("\"" + Regex.escape(row.title) + "[\"\\s:]", RegexOption.IGNORE_CASE).containsMatchIn(source(row.page))
        }
        assertEquals(emptyList<String>(), missing.map { "${it.page.simpleName}: ${it.title}" })
    }

    /** A switch or number row that a page adds must be added to [SettingsRows] too. */
    @Test
    fun everySwitchAndNumberRowIsListed() {
        val call = Regex("\\b(?:switchRow|toggle|numberRow|flagRow|pickRow)\\(\\s*\"([^\"$]+)\"")
        val missing = SettingsIndex.entries.map { it.page }.flatMap { page ->
            val listed = SettingsRows.all.filter { it.page == page }.map { it.title }.toSet()
            call.findAll(source(page)).map { it.groupValues[1] }.filter { it !in listed }.map { "${page.simpleName}: $it" }.toList()
        }
        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun eachPageIsListedOnce() {
        assertEquals(SettingsIndex.entries.size, SettingsIndex.entries.map { it.page }.toSet().size)
    }
}
