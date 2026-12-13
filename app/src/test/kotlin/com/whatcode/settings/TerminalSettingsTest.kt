package com.whatcode.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalSettingsTest {

    private val saved = HashMap<String, Any>()
    private val s = TerminalSettings(object : ValueStore {
        override fun get(key: String): Any? = saved[key]
        override fun put(key: String, value: Any?) {
            if (value == null) saved.remove(key) else saved[key] = value
        }
    })

    @Test
    fun defaults() {
        assertTrue(s.enabled)
        assertTrue(s.shouldAsk)
        assertEquals(1800, s.keepSeconds)
        assertTrue(s.keepAlive)
        assertEquals("", s.shell)
        assertEquals(13, s.fontSize)
        assertEquals(2000, s.scrollback)
        assertEquals(TerminalSettings.DEFAULT_KEYS, s.keys)
        assertEquals(40, s.openingPanelHeight)
    }

    @Test
    fun theQuestionComesBackAfterNotNowButNotAfterNever() {
        s.ask = TerminalSettings.Ask.LATER
        assertTrue(s.shouldAsk)
        s.ask = TerminalSettings.Ask.NEVER
        assertFalse(s.shouldAsk)
        s.askAgain()
        assertTrue(s.shouldAsk)
        s.ask = TerminalSettings.Ask.YES
        assertFalse(s.shouldAsk)
    }

    @Test
    fun customValuesAreKeptWithinTheLimits() {
        s.fontSize = 17
        assertEquals(17, s.fontSize)
        assertFalse(17 in TerminalSettings.FONT_PRESETS)
        s.fontSize = 500
        assertEquals(40, s.fontSize)
        s.scrollback = -4
        assertEquals(0, s.scrollback)
        saved["keep_seconds"] = -1
        assertEquals(1800, s.keepSeconds)
        s.shell = "zsh"
        assertEquals("", s.shell)
        s.shell = " /bin/zsh "
        assertEquals("/bin/zsh", s.shell)
        s.keys = listOf("TAB", "nope", "ESC")
        assertEquals(listOf("ESC", "TAB"), s.keys)
        s.keys = emptyList()
        assertTrue(s.keys.isEmpty())
    }

    @Test
    fun presetsAreAllowedValues() {
        assertTrue(TerminalSettings.KEEP_PRESETS.all { it in TerminalSettings.KEEP_RANGE })
        assertTrue(TerminalSettings.FONT_PRESETS.all { it in TerminalSettings.FONT_RANGE })
        assertTrue(TerminalSettings.SCROLLBACK_PRESETS.all { it in TerminalSettings.SCROLLBACK_RANGE })
        assertTrue(TerminalSettings.PANEL_PRESETS.all { it in TerminalSettings.PANEL_RANGE })
        assertEquals(listOf("5 min", "30 min", "2 h", "Never end them"), TerminalSettings.KEEP_PRESETS.map(TerminalSettings::keepLabel))
        assertEquals("90 s", TerminalSettings.keepLabel(90))
    }

    @Test
    fun thePanelReopensWhereItWasUnlessTurnedOff() {
        s.panelLastHeight = 60
        assertEquals(60, s.openingPanelHeight)
        s.panelReopen = false
        assertEquals(40, s.openingPanelHeight)
        s.panelReopen = true
        s.setPanelDefault(25)
        assertEquals(25, s.openingPanelHeight)
    }

    @Test
    fun resetPutsTheDefaultsBackButKeepsTheAnswer() {
        s.ask = TerminalSettings.Ask.NEVER
        s.fontSize = 20
        s.enabled = false
        s.panelLastOpen = true
        s.reset()
        assertEquals(13, s.fontSize)
        assertTrue(s.enabled)
        assertFalse(s.panelLastOpen)
        assertEquals(TerminalSettings.Ask.NEVER, s.ask)
    }

    @Test
    fun keepingAliveCanBeTurnedOffAndComesBackOnReset() {
        s.keepAlive = false
        assertFalse(s.keepAlive)
        s.reset()
        assertTrue(s.keepAlive)
    }

    @Test
    fun everySettingIsInTheBackup() {
        val section = SettingsBackup.section(TerminalSettings.FILE)!!
        assertTrue(TerminalSettings.SETTING_KEYS.all { section.kindOf(it) != null })
        assertEquals(null, section.kindOf("panel_last_open"))
    }
}
