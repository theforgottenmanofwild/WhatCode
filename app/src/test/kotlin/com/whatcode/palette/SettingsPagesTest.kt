package com.whatcode.palette

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPagesTest {

    /** Gradle runs unit tests in the module folder; the repository folder is the fallback. */
    private val manifest: String = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml")
        .map(::File).first { it.isFile }.readText()

    private val declared: Set<String> = Regex("""<activity\b[^>]*?android:name="([^"]+)"""")
        .findAll(manifest).map { it.groupValues[1] }.toSet()

    private val listed = SettingsPages.ALL.map { it.first }

    @Test
    fun theManifestWasRead() {
        assertTrue(declared.contains(".MainActivity"))
    }

    @Test
    fun everyListedPageIsInTheManifest() {
        assertEquals(emptyList<String>(), listed.filter { it !in declared })
    }

    @Test
    fun everyPageNotListedIsInTheManifest() {
        assertEquals(emptyList<String>(), SettingsPages.NOT_LISTED.filter { it !in declared })
    }

    @Test
    fun everySettingsScreenOfTheManifestIsListedOrLeftOutOnPurpose() {
        val missing = declared.filter { it.startsWith(".settings.") && it !in listed && it !in SettingsPages.NOT_LISTED }
        assertEquals("add these to SettingsPages.ALL or NOT_LISTED", emptyList<String>(), missing)
    }

    @Test
    fun aPageIsNotBothListedAndLeftOut() {
        assertEquals(emptyList<String>(), listed.filter { it in SettingsPages.NOT_LISTED })
    }

    @Test
    fun noPageOrTitleIsListedTwice() {
        assertEquals(listed.size, listed.toSet().size)
        val titles = SettingsPages.ALL.map { it.second }
        assertEquals(titles.size, titles.toSet().size)
        assertTrue(titles.none { it.isBlank() })
    }
}
