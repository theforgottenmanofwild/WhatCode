package com.whatcode.lsp

import com.whatcode.lsp.LspScheduler.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The card that says which servers serve a file and what each can do ([ServerOverview]): what a server declared, what
 * the person switched off on its page, what a server that does not run says, and the words of the whole card.
 */
class ServerOverviewTest {

    /** A server that declared only the abilities given here, and nothing else. */
    private fun caps(
        completion: Boolean = false,
        hover: Boolean = false,
        definition: Boolean = false,
        formatting: Boolean = false,
        rename: Boolean = false,
    ) = LspClient.Capabilities(completion, hover, definition, formatting, rename, emptySet(), null)

    private val allOn: (LspServerSettings.Feature) -> Boolean = { true }

    private fun entry(
        c: LspClient.Capabilities?,
        phase: Phase = Phase.RUNNING,
        message: String? = null,
        isOn: (LspServerSettings.Feature) -> Boolean = allOn,
    ) = ServerOverview.entry("Example server", phase, message, c, isOn)

    // ------------------------------------------------------------------ what a server can do

    @Test
    fun aServerThatDeclaredNothingStillGivesErrorsAndWarnings() {
        assertEquals(listOf("errors and warnings"), entry(caps()).can)
        assertTrue(entry(caps()).off.isEmpty())
    }

    @Test
    fun theAbilitiesAreNamedInTheOrderOfTheSettingsPage() {
        val c = LspClient.Capabilities(
            completion = true, hover = true, definition = true, formatting = true, rename = true, triggers = emptySet(), serverName = null,
            codeAction = true, signatureHelp = true, references = true, documentSymbol = true, workspaceSymbol = true,
            semanticFull = true, inlayHint = true, codeLens = true, callHierarchy = true, selectionRange = true,
            foldingRange = true, documentLink = true,
        )
        assertEquals(
            listOf(
                "errors and warnings", "suggestions", "information on a name", "signatures", "quick fixes", "go to definition",
                "references", "symbols in the file", "symbols in the project", "renaming", "formatting", "semantic colors",
                "inlay hints", "code lens", "call and type hierarchy", "smarter expand selection", "folding blocks", "links in the text",
            ),
            entry(c).can,
        )
    }

    @Test
    fun semanticColorsCountInAnyOfTheirThreeWaysAndTheHierarchyInEitherOfItsTwo() {
        assertTrue("semantic colors" in entry(LspClient.Capabilities(false, false, false, false, false, emptySet(), null, semanticRange = true)).can!!)
        assertTrue("call and type hierarchy" in entry(LspClient.Capabilities(false, false, false, false, false, emptySet(), null, typeHierarchy = true)).can!!)
        // Said once, however many of its parts a server has.
        val both = LspClient.Capabilities(false, false, false, false, false, emptySet(), null, callHierarchy = true, typeHierarchy = true)
        assertEquals(1, entry(both).can!!.count { it == "call and type hierarchy" })
    }

    // ------------------------------------------------------------------ what is switched off

    @Test
    fun anAbilityThatIsSwitchedOffOnTheServersPageMovesToTheOtherList() {
        val c = caps(completion = true, hover = true, formatting = true)
        val e = entry(c) { it != LspServerSettings.Feature.HOVER && it != LspServerSettings.Feature.FORMATTING }
        assertEquals(listOf("errors and warnings", "suggestions"), e.can)
        assertEquals(listOf("information on a name", "formatting"), e.off)
    }

    @Test
    fun oneSwitchTakesAllTheAbilitiesItGoverns() {
        val c = LspClient.Capabilities(false, false, true, false, false, emptySet(), null, references = true, documentSymbol = true, workspaceSymbol = true)
        val e = entry(c) { it != LspServerSettings.Feature.NAVIGATION }
        assertEquals(listOf("errors and warnings"), e.can)
        assertEquals(listOf("go to definition", "references", "symbols in the file", "symbols in the project"), e.off)
    }

    @Test
    fun anAbilityThePersonCannotSwitchOffIsNeverListedAsOff() {
        // Renaming is asked for by a person and has no switch, whatever the answer for every other switch is.
        val e = entry(caps(rename = true)) { false }
        assertTrue("renaming" in e.can!!)
        assertTrue("renaming" !in e.off)
    }

    @Test
    fun anAbilityTheServerDoesNotHaveIsNotListedAsOffWhenItsSwitchIsOff() {
        val e = entry(caps(completion = true)) { it != LspServerSettings.Feature.INLAY_HINTS }
        assertTrue(e.off.isEmpty())
        assertTrue("inlay hints" !in e.can!!)
    }

    @Test
    fun aServerWhoseErrorsAreSwitchedOffSaysSo() {
        val e = entry(caps()) { it != LspServerSettings.Feature.DIAGNOSTICS }
        assertTrue(e.can!!.isEmpty())
        assertEquals(listOf("errors and warnings"), e.off)
    }

    // ------------------------------------------------------------------ a server that does not run

    @Test
    fun aServerThatDoesNotRunHasNoListOfWhatItCanDo() {
        val e = entry(null, phase = Phase.STARTING)
        assertNull(e.can)
        assertTrue(e.off.isEmpty())
    }

    @Test
    fun theWordsForWhatAServerIsDoing() {
        assertEquals("running", ServerOverview.status(entry(caps(), phase = Phase.RUNNING)))
        assertEquals("starting", ServerOverview.status(entry(null, phase = Phase.STARTING)))
        assertEquals("waiting for a free place", ServerOverview.status(entry(null, phase = Phase.QUEUED)))
        assertEquals("stopped", ServerOverview.status(entry(null, phase = Phase.STOPPED)))
        assertEquals("did not start", ServerOverview.status(entry(null, phase = Phase.FAILED)))
        assertEquals("did not start", ServerOverview.status(entry(null, phase = Phase.FAILED, message = "   ")))
    }

    @Test
    fun aFailureIsGivenByItsFirstLineAndCutShort() {
        val one = ServerOverview.status(entry(null, phase = Phase.FAILED, message = "Cannot find node\nat line 2\nat line 3"))
        assertEquals("did not start: Cannot find node", one)
        val long = ServerOverview.status(entry(null, phase = Phase.FAILED, message = "x".repeat(500)))
        assertTrue(long.endsWith("\u2026"))
        assertEquals("did not start: ".length + 120, long.length)
    }

    // ------------------------------------------------------------------ the card

    @Test
    fun aFileWithoutServersSaysSo() {
        assertEquals("No language server serves this file.", ServerOverview.text(emptyList()))
    }

    @Test
    fun theCardHasABlockForEachServerSeparatedByABlankLine() {
        val a = ServerOverview.entry("TypeScript", Phase.RUNNING, null, caps(completion = true)) { it != LspServerSettings.Feature.HOVER }
        val b = ServerOverview.entry("ESLint", Phase.STARTING, null, null) { true }
        assertEquals(
            "TypeScript: running\nCan: errors and warnings, suggestions\n\nESLint: starting",
            ServerOverview.text(listOf(a, b)),
        )
    }

    @Test
    fun whatIsSwitchedOffIsSaidOnALineOfItsOwn() {
        val c = caps(completion = true, hover = true)
        val e = ServerOverview.entry("TypeScript", Phase.RUNNING, null, c) { it != LspServerSettings.Feature.HOVER }
        assertEquals(
            "TypeScript: running\nCan: errors and warnings, suggestions\nSwitched off on its page: information on a name",
            ServerOverview.text(listOf(e)),
        )
    }

    @Test
    fun aRunningServerThatHasNotSaidWhatItCanDoSaysItOnlyWhileItRuns() {
        val running = Entry("A", Phase.RUNNING, null, null, emptyList())
        assertEquals("A: running\nIt has not said what it can do yet.", ServerOverview.text(listOf(running)))
        val failed = Entry("B", Phase.FAILED, "boom", null, emptyList())
        assertEquals("B: did not start: boom", ServerOverview.text(listOf(failed)))
    }

    @Test
    fun aServerWithEverythingSwitchedOffSaysNothingIsOn() {
        val e = ServerOverview.entry("A", Phase.RUNNING, null, caps()) { false }
        assertEquals("A: running\nNothing is switched on for it.\nSwitched off on its page: errors and warnings", ServerOverview.text(listOf(e)))
    }

    private fun Entry(name: String, phase: Phase, message: String?, can: List<String>?, off: List<String>) =
        ServerOverview.Entry(name, phase, message, can, off)
}
