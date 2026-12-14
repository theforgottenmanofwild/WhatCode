package com.whatcode.ui

import com.whatcode.editor.SyntaxRole
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccentRegistrySyntaxTest {

    @After
    fun clear() = AccentRegistry.setExtra(emptyList())

    @Test
    fun aPluginThemeBringsItsColoursOfCode() {
        val key = PluginAccent.keyOf("p", "t")
        val accent = PluginAccent.of(key, "T", 0xFF176EB5.toInt(), 0xFF65B2F7.toInt())
        val syntax = ThemeSyntax(mapOf(SyntaxRole.KEYWORD to 0xFF0451A5.toInt()), mapOf(SyntaxRole.KEYWORD to 0xFF569CD6.toInt()))
        AccentRegistry.setExtra(listOf(accent), mapOf(key to syntax))
        assertEquals(0xFF0451A5.toInt(), AccentRegistry.syntaxOf(key)!!.forTheme(true)[SyntaxRole.KEYWORD])
        assertEquals(0xFF569CD6.toInt(), AccentRegistry.syntaxOf(key)!!.forTheme(false)[SyntaxRole.KEYWORD])
    }

    @Test
    fun theAccentsOfTheAppAndUnknownKeysBringNone() {
        AccentRegistry.setExtra(emptyList(), mapOf("blue" to ThemeSyntax(emptyMap(), emptyMap()), "plugin:x:y" to ThemeSyntax(emptyMap(), emptyMap())))
        assertNull(AccentRegistry.syntaxOf("blue"))
        // A theme that is no longer in force brings nothing, even if its colours are still held.
        assertNull(AccentRegistry.syntaxOf("plugin:x:y"))
        assertNull(AccentRegistry.syntaxOf(null))
    }

    @Test
    fun aKeyThatIsNoLongerThereFallsBackToBlue() {
        assertEquals(AccentColor.BLUE, AccentRegistry.from("plugin:gone:theme"))
    }
}
