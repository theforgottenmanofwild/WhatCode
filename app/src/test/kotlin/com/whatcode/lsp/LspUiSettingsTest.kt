package com.whatcode.lsp

import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LspUiSettingsTest {

    private class MapStore : ValueStore {
        val m = HashMap<String, Any?>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: Any?) { if (value == null) m.remove(key) else m[key] = value }
    }

    private val store = MapStore()
    private val s = LspUiSettings(store)

    @Test
    fun theDefaultsShowWhatIsWrongAndHowToFixIt() {
        assertEquals(LspUiSettings.Tap.NAMES, s.tap)
        assertEquals(LspUiSettings.Shown.INFO, s.shown)
        assertEquals(LspUiSettings.Inline.ERRORS, s.inline)
        assertEquals(3, s.popupLines)
        assertTrue(s.markdown)
        assertTrue(s.popupActions)
        assertTrue(s.fixesInPopup)
        assertTrue(s.edgeMarks)
        assertTrue(s.statusChip)
        assertTrue(s.signature)
        assertTrue(s.completionImports)
        assertTrue(s.offerSetup)
        assertFalse(s.formatOnSave)
    }

    @Test
    fun numbersStayInsideTheirLimits() {
        s.popupLines = 0
        assertEquals(1, s.popupLines)
        s.popupHeight = 500
        assertEquals(80, s.popupHeight)
        s.completionMax = 1
        assertEquals(5, s.completionMax)
    }

    @Test
    fun aSavedValueOutsideTheLimitsFallsBackToTheDefault() {
        store.put(LspUiSettings.POPUP_LINES, 999)
        assertEquals(LspUiSettings.DEFAULT_POPUP_LINES, s.popupLines)
        store.put(LspUiSettings.TAP, "nonsense")
        assertEquals(LspUiSettings.Tap.NAMES, s.tap)
    }

    @Test
    fun choicesAreSavedByTheirKey() {
        s.shown = LspUiSettings.Shown.ERRORS
        s.inline = LspUiSettings.Inline.OFF
        assertEquals("errors", store.get(LspUiSettings.SHOWN))
        assertEquals(LspUiSettings.Shown.ERRORS, s.shown)
        assertEquals(LspUiSettings.Inline.OFF, s.inline)
        assertEquals(0, s.inline.worst)
    }

    @Test
    fun resetPutsEverythingBack() {
        s.tap = LspUiSettings.Tap.OFF
        s.popupSeconds = 0
        s.markdown = false
        s.formatOnSave = true
        s.offerSetup = false
        s.reset()
        assertTrue(s.offerSetup)
        assertEquals(LspUiSettings.Tap.NAMES, s.tap)
        assertEquals(LspUiSettings.DEFAULT_POPUP_SECONDS, s.popupSeconds)
        assertTrue(s.markdown)
        assertFalse(s.formatOnSave)
        assertTrue(store.m.isEmpty())
    }

    @Test
    fun theBackupKnowsEveryNameOfTheClass() {
        for (k in LspUiSettings.FLAGS.keys) assertEquals(LspUiSettings.KeyInfo.Type.FLAG, LspUiSettings.kindOf(k)?.type)
        for ((k, r) in LspUiSettings.WHOLES) {
            assertEquals(LspUiSettings.KeyInfo.Type.WHOLE, LspUiSettings.kindOf(k)?.type)
            assertEquals(r, LspUiSettings.kindOf(k)?.range)
        }
        for ((k, options) in LspUiSettings.CHOICES) assertEquals(options, LspUiSettings.kindOf(k)?.options)
        assertNotNull(LspUiSettings.kindOf(LspUiSettings.TAP))
        assertNull(LspUiSettings.kindOf("ui.unknown"))
        assertNull(LspUiSettings.kindOf("server.gopls.on"))
    }

    @Test
    fun everyPresetFitsItsRange() {
        assertTrue(LspUiSettings.POPUP_LINES_PRESETS.all { it in LspUiSettings.POPUP_LINES_RANGE })
        assertTrue(LspUiSettings.POPUP_HEIGHT_PRESETS.all { it in LspUiSettings.POPUP_HEIGHT_RANGE })
        assertTrue(LspUiSettings.POPUP_SECONDS_PRESETS.all { it in LspUiSettings.POPUP_SECONDS_RANGE })
        assertTrue(LspUiSettings.HOVER_DELAY_PRESETS.all { it in LspUiSettings.HOVER_DELAY_RANGE })
        assertTrue(LspUiSettings.COMPLETION_MAX_PRESETS.all { it in LspUiSettings.COMPLETION_MAX_RANGE })
        assertTrue(LspUiSettings.COMPLETION_ROWS_PRESETS.all { it in LspUiSettings.COMPLETION_ROWS_RANGE })
    }
}
