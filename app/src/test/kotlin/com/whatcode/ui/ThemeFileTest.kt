package com.whatcode.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeFileTest {

    private val full = """{"id":"ocean","name":"Ocean","accent":"#176EB5",
        "colors":{"light":{"editor":"#F0F8FF"},"dark":{"editor":"#001020","text":"#CCDDEE"}},"syntax":{"keyword":"#569CD6"}}"""

    @Test
    fun aThemeSurvivesWritingAndReading() {
        val read = ThemeFile.read(full)
        assertNull(read.error)
        val again = ThemeFile.read(ThemeFile.write(read.themes))
        assertNull(again.error)
        assertEquals(ThemeFile.writeOne(read.themes.single()), ThemeFile.writeOne(again.themes.single()))
        assertEquals(1, ThemeFile.decodeSaved(ThemeFile.encodeSaved(read.themes)).size)
    }

    @Test
    fun badTextIsExplained() {
        assertNotNull(ThemeFile.read("{").error)
        assertNotNull(ThemeFile.read("{\"themes\":[]}").error)
        assertNotNull(ThemeFile.read("""{"id":"a","name":"A","colors":{"editor":"#000000"}}""").error)
        assertNotNull(ThemeFile.read("""{"id":"a","name":"A","colors":{"dark":{"nope":"#000000"}}}""").error)
    }

    @Test
    fun mergingReplacesById() {
        val one = ThemeFile.read(full).themes
        val merged = ThemeFile.merge(one, one)
        assertEquals(1, merged.list.size)
        assertEquals(1, merged.replaced)
        assertEquals("ocean-2", ThemeFile.freeId("Ocean", listOf("ocean")))
    }

    @Test
    fun hostileColorsStayReadable() {
        for (hex in listOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF808080.toInt(), 0xFFFF0000.toInt())) {
            val all = ThemeColor.values().associateWith { hex }
            val accent = PluginAccent.of("user:x", "X", hex, hex, all, all)
            for (light in listOf(true, false)) {
                val problems = AccentFit.problems(AppTheme.buildPalette(light, accent, false), "$hex $light")
                assertTrue(problems.joinToString(), problems.isEmpty())
            }
        }
    }
}
