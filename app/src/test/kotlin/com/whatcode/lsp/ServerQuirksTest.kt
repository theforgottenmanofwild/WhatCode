package com.whatcode.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the servers are told so that they give inlay hints, and that what the person typed always has the last word. */
class ServerQuirksTest {

    @Suppress("UNCHECKED_CAST")
    private fun Any?.map(): Map<String, Any?> = this as Map<String, Any?>

    @Test
    fun theTypeScriptServerIsToldToSendHintsOrItSendsNone() {
        val prefs = ServerQuirks.initOptions("typescript", null).map()["preferences"].map()
        assertEquals("literals", prefs["includeInlayParameterNameHints"])
        assertEquals(true, prefs["includeInlayVariableTypeHints"])
        assertEquals(true, prefs["includeInlayFunctionLikeReturnTypeHints"])
        assertEquals(false, prefs["includeInlayParameterNameHintsWhenArgumentMatchesName"])
    }

    @Test
    fun whatThePersonTypedIsJoinedWithTheHintChoicesAndWinsWhereBothSaySomething() {
        val typed = mapOf("preferences" to mapOf("includeInlayParameterNameHints" to "all"), "tsserver" to mapOf("logVerbosity" to "off"))
        val out = ServerQuirks.initOptions("typescript", typed).map()
        val prefs = out["preferences"].map()
        assertEquals("all", prefs["includeInlayParameterNameHints"])
        // What the person did not mention stays as it was chosen.
        assertEquals(true, prefs["includeInlayVariableTypeHints"])
        assertEquals(mapOf("logVerbosity" to "off"), out["tsserver"])
    }

    @Test
    fun theChoicesAreNotChangedByWhatAPersonTypedForOneStart() {
        ServerQuirks.initOptions("typescript", mapOf("preferences" to mapOf("includeInlayParameterNameHints" to "none")))
        ServerQuirks.initOptions("gopls", mapOf("hints" to mapOf("parameterNames" to false)))
        assertEquals("literals", ServerQuirks.initOptions("typescript", null).map()["preferences"].map()["includeInlayParameterNameHints"])
        assertEquals(true, ServerQuirks.initOptions("gopls", null).map()["hints"].map()["parameterNames"])
    }

    @Test
    fun goplsIsToldWhichHintsToSendWithTheOnesThatFillALineLeftOff() {
        val hints = ServerQuirks.initOptions("gopls", null).map()["hints"].map()
        assertEquals(true, hints["assignVariableTypes"])
        assertEquals(true, hints["parameterNames"])
        assertEquals(false, hints["compositeLiteralFields"])
        assertEquals(false, hints["compositeLiteralTypes"])
        val changed = ServerQuirks.initOptions("gopls", mapOf("hints" to mapOf("compositeLiteralFields" to true))).map()["hints"].map()
        assertEquals(true, changed["compositeLiteralFields"])
        assertEquals(true, changed["parameterNames"])
    }

    @Test
    fun theFormattingServersAndTheServersWithNothingToBeToldAreAsBefore() {
        assertEquals(mapOf("provideFormatter" to true), ServerQuirks.initOptions("html", null))
        assertNull(ServerQuirks.initOptions("pyright", null))
        assertEquals("typed", ServerQuirks.initOptions("pyright", "typed"))
    }

    @Test
    fun theServersThatReadTheirHintSettingsFromTheClientGetThemForTheirSection() {
        for (id in listOf("vtsls", "tsgo")) {
            for (section in listOf("typescript", "javascript")) {
                val hints = ServerQuirks.configuration(id, "/p", section).map()["inlayHints"].map()
                assertEquals(mapOf("enabled" to true), hints["parameterTypes"])
                assertEquals("literals", hints["parameterNames"].map()["enabled"])
            }
            assertEquals(emptyMap<String, Any?>(), ServerQuirks.configuration(id, "/p", "editor"))
            assertEquals(emptyMap<String, Any?>(), ServerQuirks.configuration(id, "/p", null))
        }
        assertEquals(true, ServerQuirks.configuration("lua-ls", "/p", "Lua").map()["hint"].map()["enable"])
        assertEquals(emptyMap<String, Any?>(), ServerQuirks.configuration("lua-ls", "/p", "other"))
        assertEquals("literals", ServerQuirks.configuration("luau-lsp", "/p", "luau-lsp").map()["inlayHints"].map()["parameterNames"])
        assertEquals(emptyMap<String, Any?>(), ServerQuirks.configuration("luau-lsp", "/p", "Lua"))
    }

    @Test
    fun theTypeScriptServerIsToldAfterItStartedToSendReferencesAndImplementationsButNotOnEveryFunction() {
        val pushed = ServerQuirks.pushedSettings("typescript").map()
        for (language in listOf("typescript", "javascript")) {
            val lens = pushed[language].map()
            assertEquals(true, lens["implementationsCodeLens"].map()["enabled"])
            assertEquals(true, lens["referencesCodeLens"].map()["enabled"])
            // A count on every function would fill a phone screen.
            assertEquals(false, lens["referencesCodeLens"].map()["showOnAllFunctions"])
        }
    }

    @Test
    fun aServerThatReadsItsLensChoicesFromItsStartOptionsOrItsSectionsIsNotToldAgainAfterItStarted() {
        assertNull(ServerQuirks.pushedSettings("gopls"))
        assertNull(ServerQuirks.pushedSettings("vtsls"))
        assertNull(ServerQuirks.pushedSettings("unknown"))
    }

    @Test
    fun theServersThatAskForTheirSectionsGetTheLensChoicesInTheSameAnswerAsTheHints() {
        for (id in listOf("vtsls", "tsgo")) {
            for (section in listOf("typescript", "javascript")) {
                val answer = ServerQuirks.configuration(id, "/p", section).map()
                assertEquals(true, answer["referencesCodeLens"].map()["enabled"])
                assertEquals(false, answer["referencesCodeLens"].map()["showOnAllFunctions"])
                assertEquals(true, answer["implementationsCodeLens"].map()["enabled"])
                assertTrue(answer.containsKey("inlayHints"))
            }
        }
    }

    @Test
    fun aServerWithNoSettingsOfItsOwnAnswersEverySectionWithItsDefaults() {
        assertEquals(emptyMap<String, Any?>(), ServerQuirks.configuration("css", "/p", "css"))
        assertEquals(emptyMap<String, Any?>(), ServerQuirks.configuration("gopls", "/p"))
    }

    @Test
    fun eslintKeepsItsSettingsWhateverSectionIsAskedFor() {
        for (section in listOf(null, "", "eslint")) {
            val s = ServerQuirks.configuration("eslint", "/work/app", section).map()
            assertEquals("on", s["validate"])
            assertEquals("app", s["workspaceFolder"].map()["name"])
        }
        assertTrue(ServerQuirks.pullsDiagnostics("eslint"))
    }
}
