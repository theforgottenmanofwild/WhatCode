package com.whatcode.lsp

import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LspServerSettingsTest {

    private class MapStore : ValueStore {
        val m = HashMap<String, Any?>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: Any?) { if (value == null) m.remove(key) else m[key] = value }
    }

    private val store = MapStore()
    private val s = LspServerSettings(store)

    @Test
    fun theDefaultsSuitAPhone() {
        assertEquals(2, s.maxRunning)
        assertEquals(300, s.idleSeconds)
        assertTrue(s.onlyWhenNeeded)
        assertEquals(30, s.startTimeoutSeconds("gopls"))
        assertTrue(s.enabled("gopls", true))
        assertFalse(s.enabled("ty", false))
        assertTrue(s.feature("gopls", LspServerSettings.Feature.HOVER))
        // Inlay hints and semantic colours are on wherever a server can do them.
        assertTrue(s.feature("gopls", LspServerSettings.Feature.INLAY_HINTS))
        assertTrue(s.feature("gopls", LspServerSettings.Feature.SEMANTIC_TOKENS))
        assertTrue(s.feature("gopls", LspServerSettings.Feature.CODE_LENS))
    }

    @Test
    fun codeLensCanBeSwitchedOffForOneServerOnlyAndIsBackedUp() {
        s.setFeature("gopls", LspServerSettings.Feature.CODE_LENS, false)
        assertFalse(s.feature("gopls", LspServerSettings.Feature.CODE_LENS))
        assertTrue(s.feature("typescript", LspServerSettings.Feature.CODE_LENS))
        assertEquals(LspServerSettings.KeyKind.FLAG, LspServerSettings.kindOf("server.gopls.codelens"))
        s.setFeature("gopls", LspServerSettings.Feature.CODE_LENS, true)
        assertTrue(s.feature("gopls", LspServerSettings.Feature.CODE_LENS))
    }

    @Test
    fun inlayHintsCanBeSwitchedOffForOneServerOnlyAndAreBackedUp() {
        s.setFeature("gopls", LspServerSettings.Feature.INLAY_HINTS, false)
        assertFalse(s.feature("gopls", LspServerSettings.Feature.INLAY_HINTS))
        assertTrue(s.feature("typescript", LspServerSettings.Feature.INLAY_HINTS))
        assertEquals(LspServerSettings.KeyKind.FLAG, LspServerSettings.kindOf("server.gopls.inlay"))
        s.setFeature("gopls", LspServerSettings.Feature.INLAY_HINTS, true)
        assertTrue(s.feature("gopls", LspServerSettings.Feature.INLAY_HINTS))
    }

    @Test
    fun semanticColoursCanBeSwitchedOffForOneServerOnly() {
        s.setFeature("pyright", LspServerSettings.Feature.SEMANTIC_TOKENS, false)
        assertFalse(s.feature("pyright", LspServerSettings.Feature.SEMANTIC_TOKENS))
        assertTrue(s.feature("gopls", LspServerSettings.Feature.SEMANTIC_TOKENS))
        assertEquals(LspServerSettings.KeyKind.FLAG, LspServerSettings.kindOf("server.pyright.semantic"))
        s.setFeature("pyright", LspServerSettings.Feature.SEMANTIC_TOKENS, true)
        assertTrue(s.feature("pyright", LspServerSettings.Feature.SEMANTIC_TOKENS))
    }

    @Test
    fun theHierarchySwitchIsOnForEveryServerUntilItIsChosenOtherwise() {
        assertTrue(s.feature("vtsls", LspServerSettings.Feature.HIERARCHY))
        s.setFeature("vtsls", LspServerSettings.Feature.HIERARCHY, false)
        assertFalse(s.feature("vtsls", LspServerSettings.Feature.HIERARCHY))
        assertTrue(s.feature("gopls", LspServerSettings.Feature.HIERARCHY))
        assertEquals("server.vtsls.hierarchy", LspServerSettings.key("vtsls", LspServerSettings.Feature.HIERARCHY.key))
        assertEquals(LspServerSettings.KeyKind.FLAG, LspServerSettings.kindOf("server.vtsls.hierarchy"))
    }

    @Test
    fun everyFeatureSwitchHasItsOwnKeyInTheBackup() {
        val keys = LspServerSettings.Feature.values().map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        for (f in LspServerSettings.Feature.values()) {
            assertEquals(f.key, LspServerSettings.KeyKind.FLAG, LspServerSettings.kindOf("server.gopls.${f.key}"))
        }
    }

    @Test
    fun valuesAreKeptInsideTheirLimits() {
        s.maxRunning = 0
        assertEquals(1, s.maxRunning)
        s.setStartTimeoutSeconds("gopls", 1)
        assertEquals(5, s.startTimeoutSeconds("gopls"))
        s.idleSeconds = LspServerSettings.NEVER
        assertEquals(-1L, s.limits().idleMs)
        s.idleSeconds = 60
        assertEquals(60_000L, s.limits().idleMs)
    }

    @Test
    fun initializationOptionsMustBeAJsonObject() {
        assertTrue(s.setInitOptions("gopls", " {\n \"staticcheck\": true } "))
        assertFalse(s.setInitOptions("gopls", "[1]"))
        assertFalse(s.setInitOptions("gopls", "{oops"))
        assertTrue(s.initOptions("gopls").startsWith("{"))
        assertTrue(s.setInitOptions("gopls", "  "))
        assertEquals("", s.initOptions("gopls"))
    }

    @Test
    fun theBackupKnowsItsOwnNamesAndNoOthers() {
        assertEquals(LspServerSettings.KeyKind.FLAG, LspServerSettings.kindOf("server.rust-analyzer.on"))
        assertEquals(LspServerSettings.KeyKind.FLAG, LspServerSettings.kindOf("server.gopls.inlay"))
        assertEquals(LspServerSettings.KeyKind.OPTIONS, LspServerSettings.kindOf("server.gopls.options"))
        assertEquals(LspServerSettings.KeyKind.MAX, LspServerSettings.kindOf("global.max"))
        assertNull(LspServerSettings.kindOf("server..on"))
        assertNull(LspServerSettings.kindOf("server.gopls.other"))
        assertNull(LspServerSettings.kindOf("kotlin.on"))
        assertFalse(LspSettings.isOn("server.gopls.on"))
    }

    @Test
    fun theExpandSelectionSwitchIsOnForEveryServerUntilItIsChosenOtherwise() {
        assertTrue(s.feature("vtsls", LspServerSettings.Feature.SELECTION_RANGES))
        s.setFeature("vtsls", LspServerSettings.Feature.SELECTION_RANGES, false)
        assertFalse(s.feature("vtsls", LspServerSettings.Feature.SELECTION_RANGES))
        assertTrue(s.feature("gopls", LspServerSettings.Feature.SELECTION_RANGES))
        assertEquals("server.vtsls.selection", LspServerSettings.key("vtsls", LspServerSettings.Feature.SELECTION_RANGES.key))
        assertEquals(LspServerSettings.KeyKind.FLAG, LspServerSettings.kindOf("server.vtsls.selection"))
    }

    @Test
    fun theFoldingSwitchIsOnForEveryServerUntilItIsChosenOtherwise() {
        assertTrue(s.feature("vtsls", LspServerSettings.Feature.FOLDING))
        s.setFeature("vtsls", LspServerSettings.Feature.FOLDING, false)
        assertFalse(s.feature("vtsls", LspServerSettings.Feature.FOLDING))
        assertTrue(s.feature("gopls", LspServerSettings.Feature.FOLDING))
        assertEquals("server.vtsls.folding", LspServerSettings.key("vtsls", LspServerSettings.Feature.FOLDING.key))
        assertEquals(LspServerSettings.KeyKind.FLAG, LspServerSettings.kindOf("server.vtsls.folding"))
    }

    @Test
    fun theLinksSwitchIsOnForEveryServerUntilItIsChosenOtherwise() {
        assertTrue(s.feature("html", LspServerSettings.Feature.LINKS))
        s.setFeature("html", LspServerSettings.Feature.LINKS, false)
        assertFalse(s.feature("html", LspServerSettings.Feature.LINKS))
        assertTrue(s.feature("css", LspServerSettings.Feature.LINKS))
        assertEquals("server.html.links", LspServerSettings.key("html", LspServerSettings.Feature.LINKS.key))
        assertEquals(LspServerSettings.KeyKind.FLAG, LspServerSettings.kindOf("server.html.links"))
    }
}
