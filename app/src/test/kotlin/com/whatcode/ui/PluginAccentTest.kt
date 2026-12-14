package com.whatcode.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The accents that plugins bring: moved only as far as it takes to pass the checks every accent of the app passes. */
class PluginAccentTest {

    @After
    fun forget() = AccentRegistry.setExtra(emptyList())

    private val wanted = listOf(
        0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFFFFF00.toInt(), 0xFF00FFFF.toInt(), 0xFFFF00FF.toInt(), 0xFF808080.toInt(),
        0xFF176EB5.toInt(), 0xFF65B2F7.toInt(), 0x00123456, 0xFFFF0000.toInt(),
    )

    @Test
    fun everyAccentOfTheAppPassesTheChecks() {
        for (a in AccentColor.values()) {
            assertEquals("${a.key} light", emptyList<String>(), AccentFit.problems(a.light, true))
            assertEquals("${a.key} dark", emptyList<String>(), AccentFit.problems(a.dark, false))
        }
    }

    @Test
    fun anyColourIsMovedUntilItPasses() {
        for (c in wanted) {
            val light = AccentFit.fit(c, true)
            val dark = AccentFit.fit(c, false)
            assertEquals("light %08x".format(c), emptyList<String>(), AccentFit.problems(light, true))
            assertEquals("dark %08x".format(c), emptyList<String>(), AccentFit.problems(dark, false))
            // The result is opaque, whatever the plugin gave.
            assertEquals(0xFF, light ushr 24)
            assertEquals(0xFF, dark ushr 24)
        }
    }

    @Test
    fun aColourThatPassesIsLeftAlone() {
        assertEquals(AccentColor.BLUE.light, AccentFit.fit(AccentColor.BLUE.light, true))
        assertEquals(AccentColor.BLUE.dark, AccentFit.fit(AccentColor.BLUE.dark, false))
        // The one that does not pass moves towards black on the light theme and towards white on the dark one.
        val white = AccentFit.fit(0xFFFFFFFF.toInt(), true)
        assertNotEquals(0xFFFFFFFF.toInt(), white)
        assertTrue(Contrast.luminance(white) < Contrast.luminance(0xFFFFFFFF.toInt()))
        val black = AccentFit.fit(0xFF000000.toInt(), false)
        assertNotEquals(0xFF000000.toInt(), black)
        assertTrue(Contrast.luminance(black) > 0.0)
    }

    @Test
    fun theStatusBarFillCarriesWhiteText() {
        for (c in wanted) {
            val fill = AccentFit.statusFill(AccentFit.fit(c, true))
            assertTrue(Contrast.ratio(0xFFFFFFFF.toInt(), fill) >= Contrast.TEXT)
        }
    }

    @Test
    fun aPluginAccentIsMadeFromTheColoursItWants() {
        val key = PluginAccent.keyOf("com.example.ocean", "deep")
        assertEquals("plugin:com.example.ocean:deep", key)
        val a = PluginAccent.of(key, "Deep", AccentColor.TEAL.light, AccentColor.TEAL.dark)
        assertEquals(AccentColor.TEAL.light, a.light)
        assertEquals(AccentColor.TEAL.dark, a.dark)
        assertEquals(AccentFit.statusFill(a.light), a.statusLight)
        assertEquals(AccentFit.statusFill(a.dark), a.statusDark)
        val white = PluginAccent.of(key, "White", 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt())
        assertEquals(emptyList<String>(), AccentFit.problems(white.light, true))
        assertEquals(emptyList<String>(), AccentFit.problems(white.dark, false))
    }

    @Test
    fun twoAccentsAreTheSameWhenTheyLookTheSame() {
        val a = PluginAccent.of("plugin:a:b", "B", AccentColor.TEAL.light, AccentColor.TEAL.dark)
        val b = PluginAccent.of("plugin:a:b", "B", AccentColor.TEAL.light, AccentColor.TEAL.dark)
        val c = PluginAccent.of("plugin:a:b", "B", AccentColor.GREEN.light, AccentColor.TEAL.dark)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, c)
    }

    @Test
    fun aSavedKeyFindsABuiltInAccentFirstThenAPluginsAndElseBlue() {
        val ocean = PluginAccent.of("plugin:a:ocean", "Ocean", AccentColor.TEAL.light, AccentColor.TEAL.dark)
        assertEquals(AccentColor.BLUE, AccentRegistry.from("plugin:a:ocean"))
        AccentRegistry.setExtra(listOf(ocean))
        assertSame(ocean, AccentRegistry.from("plugin:a:ocean"))
        assertEquals(AccentColor.GREEN, AccentRegistry.from("green"))
        assertEquals(AccentColor.BLUE, AccentRegistry.from(null))
        assertEquals(AccentColor.BLUE, AccentRegistry.from("plugin:a:gone"))
        assertEquals(listOf(ocean), AccentRegistry.fromPlugins())
        // The plugin is removed: a saved choice of its accent falls back to Blue.
        AccentRegistry.setExtra(emptyList())
        assertEquals(AccentColor.BLUE, AccentRegistry.from("plugin:a:ocean"))
    }

    @Test
    fun aPluginAccentBuildsReadablePalettesOfItsOwn() {
        val a = PluginAccent.of("plugin:a:x", "X", 0xFFFFFF00.toInt(), 0xFF101010.toInt())
        val light = AppTheme.buildPalette(true, a, false)
        val dark = AppTheme.buildPalette(false, a, false)
        val black = AppTheme.buildPalette(false, a, true)
        assertEquals(a.light, light.accent)
        assertEquals(a.dark, dark.accent)
        assertEquals(emptyList<String>(), AccentFit.problems(light, "light"))
        assertEquals(emptyList<String>(), AccentFit.problems(dark, "dark"))
        assertEquals(emptyList<String>(), AccentFit.problems(black, "black"))
        // A plugin's accent that changes under the same key is not served from a cache of the old one.
        val changed = PluginAccent.of("plugin:a:x", "X", AccentColor.GREEN.light, AccentColor.GREEN.dark)
        assertEquals(changed.light, AppTheme.buildPalette(true, changed, false).accent)
    }
}
