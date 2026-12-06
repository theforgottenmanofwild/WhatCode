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
    fun semanticColoursAreOnWithALimitForBigFiles() {
        assertTrue(s.semanticColors)
        assertEquals(LspUiSettings.DEFAULT_SEMANTIC_MAX, s.semanticMax)
        s.semanticColors = false
        assertFalse(s.semanticColors)
        assertEquals(false, store.get(LspUiSettings.SEMANTIC))
        // The limit stays inside what the editor can hold (3,000,000 characters) and what is worth asking about.
        s.semanticMax = 5
        assertEquals(LspUiSettings.SEMANTIC_MAX_RANGE.first, s.semanticMax)
        s.semanticMax = 99_000_000
        assertEquals(3_000_000, s.semanticMax)
        s.semanticMax = 100_000
        assertEquals(100_000, s.semanticMax)
        store.put(LspUiSettings.SEMANTIC_MAX, 7)
        assertEquals(LspUiSettings.DEFAULT_SEMANTIC_MAX, s.semanticMax)
    }

    @Test
    fun semanticColoursAreBackedUpAndReturnToTheirDefault() {
        assertEquals(LspUiSettings.KeyInfo.Type.FLAG, LspUiSettings.kindOf(LspUiSettings.SEMANTIC)?.type)
        assertEquals(LspUiSettings.KeyInfo.Type.WHOLE, LspUiSettings.kindOf(LspUiSettings.SEMANTIC_MAX)?.type)
        assertEquals(LspUiSettings.SEMANTIC_MAX_RANGE, LspUiSettings.kindOf(LspUiSettings.SEMANTIC_MAX)?.range)
        s.semanticColors = false
        s.semanticMax = 50_000
        s.reset()
        assertTrue(s.semanticColors)
        assertEquals(LspUiSettings.DEFAULT_SEMANTIC_MAX, s.semanticMax)
        assertTrue(store.m.isEmpty())
    }

    @Test
    fun inlayHintsAreOnForTypesAndParameterNamesWithALimitForBigFiles() {
        assertTrue(s.inlayHints)
        assertTrue(s.inlayHideTyping)
        assertEquals(LspUiSettings.InlayKinds.ALL, s.inlayKinds)
        assertEquals(LspUiSettings.DEFAULT_INLAY_MAX, s.inlayMax)
        s.inlayHints = false
        assertFalse(s.inlayHints)
        assertEquals(false, store.get(LspUiSettings.INLAY))
        s.inlayKinds = LspUiSettings.InlayKinds.TYPES
        assertEquals(LspUiSettings.InlayKinds.TYPES, s.inlayKinds)
        store.put(LspUiSettings.INLAY_KINDS, "gone")
        assertEquals(LspUiSettings.InlayKinds.ALL, s.inlayKinds)
        s.inlayMax = 5
        assertEquals(LspUiSettings.INLAY_MAX_RANGE.first, s.inlayMax)
        s.inlayMax = 99_000_000
        assertEquals(3_000_000, s.inlayMax)
        store.put(LspUiSettings.INLAY_MAX, 7)
        assertEquals(LspUiSettings.DEFAULT_INLAY_MAX, s.inlayMax)
    }

    @Test
    fun theKindsOfHintSayWhichHintsTheyLetThrough() {
        val type = InlayHints.TYPE; val parameter = InlayHints.PARAMETER
        assertTrue(LspUiSettings.InlayKinds.ALL.allows(type) && LspUiSettings.InlayKinds.ALL.allows(parameter) && LspUiSettings.InlayKinds.ALL.allows(0))
        assertTrue(LspUiSettings.InlayKinds.TYPES.allows(type) && LspUiSettings.InlayKinds.TYPES.allows(0))
        assertFalse(LspUiSettings.InlayKinds.TYPES.allows(parameter))
        assertTrue(LspUiSettings.InlayKinds.PARAMETERS.allows(parameter))
        assertFalse(LspUiSettings.InlayKinds.PARAMETERS.allows(type) || LspUiSettings.InlayKinds.PARAMETERS.allows(0))
    }

    @Test
    fun inlayHintsAreBackedUpAndReturnToTheirDefault() {
        assertEquals(LspUiSettings.KeyInfo.Type.FLAG, LspUiSettings.kindOf(LspUiSettings.INLAY)?.type)
        assertEquals(LspUiSettings.KeyInfo.Type.FLAG, LspUiSettings.kindOf(LspUiSettings.INLAY_HIDE_TYPING)?.type)
        assertEquals(LspUiSettings.KeyInfo.Type.WHOLE, LspUiSettings.kindOf(LspUiSettings.INLAY_MAX)?.type)
        assertEquals(LspUiSettings.INLAY_MAX_RANGE, LspUiSettings.kindOf(LspUiSettings.INLAY_MAX)?.range)
        assertEquals(LspUiSettings.InlayKinds.values().map { it.key }.toSet(), LspUiSettings.kindOf(LspUiSettings.INLAY_KINDS)?.options)
        s.inlayHints = false
        s.inlayHideTyping = false
        s.inlayKinds = LspUiSettings.InlayKinds.PARAMETERS
        s.inlayMax = 50_000
        s.reset()
        assertTrue(s.inlayHints)
        assertTrue(s.inlayHideTyping)
        assertEquals(LspUiSettings.InlayKinds.ALL, s.inlayKinds)
        assertEquals(LspUiSettings.DEFAULT_INLAY_MAX, s.inlayMax)
        assertTrue(store.m.isEmpty())
    }

    @Test
    fun codeLensIsOnForReferencesAndCommandsWithALimitForBigFiles() {
        assertTrue(s.codeLens)
        assertEquals(LspUiSettings.LensKinds.ALL, s.lensKinds)
        assertEquals(LspUiSettings.DEFAULT_LENS_MAX, s.lensMax)
        s.codeLens = false
        assertFalse(s.codeLens)
        assertEquals(false, store.get(LspUiSettings.LENS))
        s.lensKinds = LspUiSettings.LensKinds.COMMANDS
        assertEquals(LspUiSettings.LensKinds.COMMANDS, s.lensKinds)
        store.put(LspUiSettings.LENS_KINDS, "gone")
        assertEquals(LspUiSettings.LensKinds.ALL, s.lensKinds)
        s.lensMax = 5
        assertEquals(LspUiSettings.LENS_MAX_RANGE.first, s.lensMax)
        s.lensMax = 99_000_000
        assertEquals(3_000_000, s.lensMax)
        store.put(LspUiSettings.LENS_MAX, 7)
        assertEquals(LspUiSettings.DEFAULT_LENS_MAX, s.lensMax)
    }

    @Test
    fun theKindsOfLensSayWhichLensesAreWritten() {
        val show = LspCommand("3 references", CodeLenses.SHOW_REFERENCES, emptyList())
        val run = LspCommand("Run test", "test.run", emptyList())
        assertTrue(LspUiSettings.LensKinds.ALL.allows(show) && LspUiSettings.LensKinds.ALL.allows(run))
        assertTrue(LspUiSettings.LensKinds.REFERENCES.allows(show))
        assertFalse(LspUiSettings.LensKinds.REFERENCES.allows(run))
        assertTrue(LspUiSettings.LensKinds.COMMANDS.allows(run))
        assertFalse(LspUiSettings.LensKinds.COMMANDS.allows(show))
        // A lens the server has not filled in has no command to judge it by yet, so it is let through.
        for (k in LspUiSettings.LensKinds.values()) assertTrue(k.allows(null))
    }

    @Test
    fun codeLensIsBackedUpAndReturnsToItsDefault() {
        assertEquals(LspUiSettings.KeyInfo.Type.FLAG, LspUiSettings.kindOf(LspUiSettings.LENS)?.type)
        assertEquals(LspUiSettings.KeyInfo.Type.WHOLE, LspUiSettings.kindOf(LspUiSettings.LENS_MAX)?.type)
        assertEquals(LspUiSettings.LENS_MAX_RANGE, LspUiSettings.kindOf(LspUiSettings.LENS_MAX)?.range)
        assertEquals(LspUiSettings.LensKinds.values().map { it.key }.toSet(), LspUiSettings.kindOf(LspUiSettings.LENS_KINDS)?.options)
        s.codeLens = false
        s.lensKinds = LspUiSettings.LensKinds.REFERENCES
        s.lensMax = 100_000
        s.reset()
        assertTrue(s.codeLens)
        assertEquals(LspUiSettings.LensKinds.ALL, s.lensKinds)
        assertEquals(LspUiSettings.DEFAULT_LENS_MAX, s.lensMax)
        assertTrue(store.m.isEmpty())
    }

    @Test
    fun projectSymbolsListEverythingUpToAHundredByDefault() {
        assertEquals(LspUiSettings.SymbolKinds.ALL, s.symbolKinds)
        assertEquals(LspUiSettings.DEFAULT_SYMBOL_MAX, s.symbolMax)
        assertEquals(100, s.symbolMax)
        s.symbolKinds = LspUiSettings.SymbolKinds.DECLARATIONS
        assertEquals(LspUiSettings.SymbolKinds.DECLARATIONS, s.symbolKinds)
        assertEquals("declarations", store.get(LspUiSettings.SYMBOL_KINDS))
        store.put(LspUiSettings.SYMBOL_KINDS, "gone")
        assertEquals(LspUiSettings.SymbolKinds.ALL, s.symbolKinds)
        s.symbolMax = 1
        assertEquals(LspUiSettings.SYMBOL_MAX_RANGE.first, s.symbolMax)
        s.symbolMax = 5_000
        assertEquals(LspUiSettings.SYMBOL_MAX_RANGE.last, s.symbolMax)
        store.put(LspUiSettings.SYMBOL_MAX, 3)
        assertEquals(LspUiSettings.DEFAULT_SYMBOL_MAX, s.symbolMax)
    }

    @Test
    fun theKindsOfSymbolSaySoWhichAreListed() {
        for (k in 1..26) assertTrue(LspUiSettings.SymbolKinds.ALL.allows(k))
        assertTrue(LspUiSettings.SymbolKinds.DECLARATIONS.allows(5))
        assertTrue(LspUiSettings.SymbolKinds.DECLARATIONS.allows(12))
        assertFalse(LspUiSettings.SymbolKinds.DECLARATIONS.allows(13))
        assertFalse(LspUiSettings.SymbolKinds.DECLARATIONS.allows(8))
    }

    @Test
    fun projectSymbolsAreBackedUpAndReturnToTheirDefaults() {
        assertEquals(LspUiSettings.KeyInfo.Type.WHOLE, LspUiSettings.kindOf(LspUiSettings.SYMBOL_MAX)?.type)
        assertEquals(LspUiSettings.SYMBOL_MAX_RANGE, LspUiSettings.kindOf(LspUiSettings.SYMBOL_MAX)?.range)
        assertEquals(LspUiSettings.KeyInfo.Type.CHOICE, LspUiSettings.kindOf(LspUiSettings.SYMBOL_KINDS)?.type)
        assertEquals(LspUiSettings.SymbolKinds.values().map { it.key }.toSet(), LspUiSettings.kindOf(LspUiSettings.SYMBOL_KINDS)?.options)
        s.symbolKinds = LspUiSettings.SymbolKinds.DECLARATIONS
        s.symbolMax = 300
        s.reset()
        assertEquals(LspUiSettings.SymbolKinds.ALL, s.symbolKinds)
        assertEquals(LspUiSettings.DEFAULT_SYMBOL_MAX, s.symbolMax)
        assertTrue(store.m.isEmpty())
    }

    @Test
    fun theHierarchiesAreOnWithEightLevelsAndAHundredEntriesByDefault() {
        assertTrue(s.hierarchy)
        assertEquals(8, s.hierarchyDepth)
        assertEquals(100, s.hierarchyMax)
        s.hierarchy = false
        assertFalse(s.hierarchy)
        assertEquals(false, store.get(LspUiSettings.HIERARCHY))
        s.hierarchyDepth = 0
        assertEquals(LspUiSettings.HIERARCHY_DEPTH_RANGE.first, s.hierarchyDepth)
        s.hierarchyDepth = 99
        assertEquals(LspUiSettings.HIERARCHY_DEPTH_RANGE.last, s.hierarchyDepth)
        s.hierarchyMax = 1
        assertEquals(LspUiSettings.HIERARCHY_MAX_RANGE.first, s.hierarchyMax)
        s.hierarchyMax = 9_999
        assertEquals(LspUiSettings.HIERARCHY_MAX_RANGE.last, s.hierarchyMax)
        // A saved number outside what the setting takes is as if nothing was saved.
        store.put(LspUiSettings.HIERARCHY_DEPTH, 500)
        assertEquals(Hierarchies.DEFAULT_DEPTH, s.hierarchyDepth)
        store.put(LspUiSettings.HIERARCHY_MAX, 3)
        assertEquals(Hierarchies.DEFAULT_MAX, s.hierarchyMax)
    }

    @Test
    fun theHierarchyChoicesAreBackedUpAndReturnToTheirDefaults() {
        assertEquals(LspUiSettings.KeyInfo.Type.FLAG, LspUiSettings.kindOf(LspUiSettings.HIERARCHY)?.type)
        assertEquals(LspUiSettings.KeyInfo.Type.WHOLE, LspUiSettings.kindOf(LspUiSettings.HIERARCHY_DEPTH)?.type)
        assertEquals(LspUiSettings.HIERARCHY_DEPTH_RANGE, LspUiSettings.kindOf(LspUiSettings.HIERARCHY_DEPTH)?.range)
        assertEquals(LspUiSettings.HIERARCHY_MAX_RANGE, LspUiSettings.kindOf(LspUiSettings.HIERARCHY_MAX)?.range)
        s.hierarchy = false
        s.hierarchyDepth = 12
        s.hierarchyMax = 300
        s.reset()
        assertTrue(s.hierarchy)
        assertEquals(Hierarchies.DEFAULT_DEPTH, s.hierarchyDepth)
        assertEquals(Hierarchies.DEFAULT_MAX, s.hierarchyMax)
        assertTrue(store.m.isEmpty())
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
        assertTrue(LspUiSettings.SEMANTIC_MAX_PRESETS.all { it in LspUiSettings.SEMANTIC_MAX_RANGE })
        assertTrue(LspUiSettings.DEFAULT_SEMANTIC_MAX in LspUiSettings.SEMANTIC_MAX_PRESETS)
        assertTrue(LspUiSettings.INLAY_MAX_PRESETS.all { it in LspUiSettings.INLAY_MAX_RANGE })
        assertTrue(LspUiSettings.DEFAULT_INLAY_MAX in LspUiSettings.INLAY_MAX_PRESETS)
        assertTrue(LspUiSettings.LENS_MAX_PRESETS.all { it in LspUiSettings.LENS_MAX_RANGE })
        assertTrue(LspUiSettings.DEFAULT_LENS_MAX in LspUiSettings.LENS_MAX_PRESETS)
        assertTrue(LspUiSettings.SYMBOL_MAX_PRESETS.all { it in LspUiSettings.SYMBOL_MAX_RANGE })
        assertTrue(LspUiSettings.DEFAULT_SYMBOL_MAX in LspUiSettings.SYMBOL_MAX_PRESETS)
        assertTrue(LspUiSettings.HIERARCHY_DEPTH_PRESETS.all { it in LspUiSettings.HIERARCHY_DEPTH_RANGE })
        assertTrue(Hierarchies.DEFAULT_DEPTH in LspUiSettings.HIERARCHY_DEPTH_PRESETS)
        assertTrue(LspUiSettings.HIERARCHY_MAX_PRESETS.all { it in LspUiSettings.HIERARCHY_MAX_RANGE })
        assertTrue(Hierarchies.DEFAULT_MAX in LspUiSettings.HIERARCHY_MAX_PRESETS)
    }

    @Test
    fun theServersStepsForExpandSelectionAreOnUntilChosenOtherwiseAndBackedUp() {
        assertTrue(s.selectionRanges)
        s.selectionRanges = false
        assertFalse(s.selectionRanges)
        assertEquals(false, store.get(LspUiSettings.SELECTION_RANGES))
        assertEquals(LspUiSettings.KeyInfo.Type.FLAG, LspUiSettings.kindOf(LspUiSettings.SELECTION_RANGES)?.type)
        s.reset()
        assertTrue(s.selectionRanges)
        assertTrue(store.m.isEmpty())
    }

    @Test
    fun theServersBlocksForFoldingAreOnUntilChosenOtherwiseAndBackedUp() {
        assertTrue(s.foldingRanges)
        s.foldingRanges = false
        assertFalse(s.foldingRanges)
        assertEquals(false, store.get(LspUiSettings.FOLDING_RANGES))
        assertEquals(LspUiSettings.KeyInfo.Type.FLAG, LspUiSettings.kindOf(LspUiSettings.FOLDING_RANGES)?.type)
        s.reset()
        assertTrue(s.foldingRanges)
        assertTrue(store.m.isEmpty())
    }

    @Test
    fun theServersPathToTheCursorIsOnUntilChosenOtherwiseAndBackedUp() {
        assertTrue(s.breadcrumbs)
        s.breadcrumbs = false
        assertFalse(s.breadcrumbs)
        assertEquals(false, store.get(LspUiSettings.BREADCRUMBS))
        assertEquals(LspUiSettings.KeyInfo.Type.FLAG, LspUiSettings.kindOf(LspUiSettings.BREADCRUMBS)?.type)
        s.reset()
        assertTrue(s.breadcrumbs)
        assertTrue(store.m.isEmpty())
    }

    @Test
    fun theLinksOfTheServersAreOnAndUnderlinedUntilChosenOtherwiseAndBackedUp() {
        assertTrue(s.documentLinks)
        assertTrue(s.linksMarked)
        s.documentLinks = false
        s.linksMarked = false
        assertFalse(s.documentLinks)
        assertFalse(s.linksMarked)
        assertEquals(false, store.get(LspUiSettings.DOCUMENT_LINKS))
        assertEquals(false, store.get(LspUiSettings.LINKS_MARKED))
        assertEquals(LspUiSettings.KeyInfo.Type.FLAG, LspUiSettings.kindOf(LspUiSettings.DOCUMENT_LINKS)?.type)
        assertEquals(LspUiSettings.KeyInfo.Type.FLAG, LspUiSettings.kindOf(LspUiSettings.LINKS_MARKED)?.type)
        s.reset()
        assertTrue(s.documentLinks)
        assertTrue(s.linksMarked)
        assertTrue(store.m.isEmpty())
    }
}
