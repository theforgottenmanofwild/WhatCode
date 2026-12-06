package com.whatcode.lsp

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The client's side of inlay hints against a scripted server: what the client declares, what it reads of the server's
 * abilities, how it asks, how it reads the answer (parts, tooltips, places, changes) and that a server that is silent,
 * refuses or cannot do it is never a failure of the editor.
 */
class LspInlayClientTest {

    private val open = ArrayList<LspConnection>()

    @After
    fun tearDown() = open.forEach { runCatching { it.close() } }

    private fun client(server: ScriptedServer): LspClient {
        val c = server.connect()
        open.add(c)
        return LspClient(c)
    }

    private fun at(line: Int, character: Int) = mapOf("line" to line, "character" to character)

    private fun range(l1: Int, c1: Int, l2: Int, c2: Int) = mapOf("start" to at(l1, c1), "end" to at(l2, c2))

    // ------------------------------------------------------------------ what the client declares and reads

    @Test
    fun theClientDeclaresHintsAndTheirRefreshOrAServerSendsNothing() {
        val server = ScriptedServer.withCapabilities(emptyMap())
        client(server).initialize(rootUri = null)
        val params = server.paramsOf("initialize").single()!!
        @Suppress("UNCHECKED_CAST")
        val caps = params["capabilities"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val text = caps["textDocument"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val hint = text["inlayHint"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val resolve = (hint["resolveSupport"] as Map<String, Any?>)["properties"] as List<String>
        assertTrue("tooltip" in resolve && "textEdits" in resolve && "label.location" in resolve)
        @Suppress("UNCHECKED_CAST")
        val ws = caps["workspace"] as Map<String, Any?>
        assertEquals(mapOf("refreshSupport" to true), ws["inlayHint"])
    }

    @Test
    fun theServersAbilityToGiveAndToFillInHintsIsRead() {
        val plain = client(ScriptedServer.withCapabilities(mapOf("inlayHintProvider" to true))).initialize()
        assertTrue(plain.inlayHint)
        assertFalse(plain.inlayHintResolve)
        val full = client(ScriptedServer.withCapabilities(mapOf("inlayHintProvider" to mapOf("resolveProvider" to true)))).initialize()
        assertTrue(full.inlayHint)
        assertTrue(full.inlayHintResolve)
        val none = client(ScriptedServer.withCapabilities(emptyMap())).initialize()
        assertFalse(none.inlayHint)
        assertFalse(none.inlayHintResolve)
    }

    // ------------------------------------------------------------------ asking

    @Test
    fun theStretchAskedAboutIsSentAndEachHintKnowsItsServer() {
        val server = ScriptedServer.withCapabilities(mapOf("inlayHintProvider" to true)) { method, _, _ ->
            if (method == "textDocument/inlayHint") listOf(mapOf("position" to at(0, 7), "label" to ": number", "kind" to 1)) else null
        }
        val c = client(server).also { it.initialize() }
        val out = c.inlayHints("file:///a.ts", 2, 0, 40, 5)
        assertEquals(1, out.size)
        assertSame(c, out.single().owner)
        val sent = server.paramsOf("textDocument/inlayHint").single()!!
        // Numbers come back from the wire as longs, so what was sent is compared as JSON.
        assertEquals(Json.write(mapOf("uri" to "file:///a.ts")), Json.write(sent["textDocument"]))
        assertEquals(Json.write(range(2, 0, 40, 5)), Json.write(sent["range"]))
    }

    @Test
    fun aServerThatCannotGiveHintsIsNotAsked() {
        val server = ScriptedServer.withCapabilities(emptyMap())
        val c = client(server).also { it.initialize() }
        assertTrue(c.inlayHints("file:///a.ts", 0, 0, 1, 0).isEmpty())
        assertTrue(server.methods("textDocument/inlayHint").isEmpty())
    }

    @Test
    fun aServerWithNothingToSayGivesAnEmptyList() {
        val c = client(ScriptedServer.withCapabilities(mapOf("inlayHintProvider" to true))).also { it.initialize() }
        assertTrue(c.inlayHints("file:///a.ts", 0, 0, 1, 0).isEmpty())
    }

    @Test
    fun aServerThatRefusesFailsTheAskAndNothingMore() {
        val server = ScriptedServer.withCapabilities(mapOf("inlayHintProvider" to true)) { method, _, _ ->
            if (method == "textDocument/inlayHint") ScriptedServer.Fail("content modified") else null
        }
        val c = client(server).also { it.initialize() }
        assertTrue(runCatching { c.inlayHints("file:///a.ts", 0, 0, 1, 0) }.isFailure)
        // The connection still works for the next ask.
        assertTrue(runCatching { c.inlayHints("file:///a.ts", 0, 0, 1, 0) }.isFailure)
        assertEquals(2, server.methods("textDocument/inlayHint").size)
    }

    // ------------------------------------------------------------------ reading the answer

    @Test
    fun aHintWithAStringLabelIsRead() {
        val out = Lsp.inlayHints(listOf(mapOf("position" to at(3, 9), "label" to ": string", "kind" to 1, "tooltip" to "The name")))
        val h = out.single()
        assertEquals(3, h.line); assertEquals(9, h.character)
        assertEquals(": string", h.label)
        assertEquals(InlayHints.TYPE, h.kind)
        assertEquals("The name", h.tooltip)
        assertNull(h.place)
        assertTrue(h.edits.isEmpty())
        assertNotNull(h.raw)
    }

    @Test
    fun aLabelInPartsIsJoinedAndTheFirstPartWithAPlaceGivesWhereItLeads() {
        val parts = listOf(
            mapOf("value" to "name"),
            mapOf(
                "value" to ": ",
                "location" to mapOf("uri" to "file:///x.ts", "range" to range(2, 3, 2, 8)),
                "tooltip" to mapOf("kind" to "markdown", "value" to "the declaration"),
            ),
            mapOf("value" to "Conn", "location" to mapOf("uri" to "file:///y.ts", "range" to range(9, 9, 9, 9))),
        )
        val h = Lsp.inlayHints(listOf(mapOf("position" to at(0, 1), "label" to parts, "kind" to 2))).single()
        assertEquals("name: Conn", h.label)
        assertEquals(InlayHints.PARAMETER, h.kind)
        assertEquals("file:///x.ts", h.place!!.uri)
        assertEquals(2, h.place!!.line)
        assertEquals(3, h.place!!.character)
        assertEquals("the declaration", h.tooltip)
    }

    @Test
    fun theTooltipOfTheHintWinsOverTheOneOfAPart() {
        val parts = listOf(mapOf("value" to "a", "tooltip" to "from the part"))
        val h = Lsp.inlayHints(listOf(mapOf("position" to at(0, 0), "label" to parts, "tooltip" to "from the hint"))).single()
        assertEquals("from the hint", h.tooltip)
    }

    @Test
    fun theChangesThatWriteAHintIntoTheTextAreRead() {
        val edits = listOf(mapOf("range" to range(0, 5, 0, 5), "newText" to ": string"))
        val h = Lsp.inlayHints(listOf(mapOf("position" to at(0, 5), "label" to ": string", "textEdits" to edits))).single()
        val e = h.edits.single()
        assertEquals(": string", e.newText)
        assertEquals(0, e.startLine); assertEquals(5, e.startChar); assertEquals(5, e.endChar)
    }

    @Test
    fun whatIsNotAHintIsLeftOutAndTheRestIsKept() {
        val good = mapOf("position" to at(1, 1), "label" to "ok")
        val out = Lsp.inlayHints(
            listOf(
                "text", null, 5,
                mapOf("label" to "no place"),
                mapOf("position" to at(0, 0), "label" to "   "),
                mapOf("position" to at(0, 0), "label" to ""),
                mapOf("position" to at(0, 0), "label" to 42),
                mapOf("position" to at(0, 0)),
                good,
            ),
        )
        assertEquals(listOf("ok"), out.map { it.label })
    }

    @Test
    fun nothingOrSomethingThatIsNotAListIsNoHints() {
        assertTrue(Lsp.inlayHints(null).isEmpty())
        assertTrue(Lsp.inlayHints(emptyList<Any?>()).isEmpty())
        assertTrue(Lsp.inlayHints("nope").isEmpty())
        assertTrue(Lsp.inlayHints(mapOf("position" to at(0, 0), "label" to "x")).isEmpty())
    }

    @Test
    fun noMoreThanTheLimitAreRead() {
        val many = (0 until InlayHints.MAX_HINTS + 40).map { mapOf("position" to at(it, 0), "label" to ": T") }
        assertEquals(InlayHints.MAX_HINTS, Lsp.inlayHints(many).size)
    }

    // ------------------------------------------------------------------ filling in the one tapped

    @Test
    fun theHintAsItWasSentIsHandedBackAndTheFilledInOneIsRead() {
        val sent = mapOf("position" to at(0, 3), "label" to ": T", "data" to mapOf("id" to 7))
        val server = ScriptedServer.withCapabilities(mapOf("inlayHintProvider" to mapOf("resolveProvider" to true))) { method, params, _ ->
            when (method) {
                "textDocument/inlayHint" -> listOf(sent)
                "inlayHint/resolve" -> params!!.toMutableMap().also { it["tooltip"] = "now with words" }
                else -> null
            }
        }
        val c = client(server).also { it.initialize() }
        val hint = c.inlayHints("file:///a.ts", 0, 0, 1, 0).single()
        val resolved = c.resolveInlayHint(hint)
        assertEquals(Json.write(sent), Json.write(server.paramsOf("inlayHint/resolve").single()))
        assertEquals("now with words", resolved.tooltip)
        assertEquals(": T", resolved.label)
        assertSame(c, resolved.owner)
    }

    @Test
    fun aServerThatCannotFillInAHintIsNotAskedAndTheHintStays() {
        val server = ScriptedServer.withCapabilities(mapOf("inlayHintProvider" to true)) { method, _, _ ->
            if (method == "textDocument/inlayHint") listOf(mapOf("position" to at(0, 3), "label" to ": T")) else null
        }
        val c = client(server).also { it.initialize() }
        val hint = c.inlayHints("file:///a.ts", 0, 0, 1, 0).single()
        assertSame(hint, c.resolveInlayHint(hint))
        assertTrue(server.methods("inlayHint/resolve").isEmpty())
    }

    @Test
    fun aServerThatAnswersNothingToTheFillingInLeavesTheHintAsItIs() {
        val server = ScriptedServer.withCapabilities(mapOf("inlayHintProvider" to mapOf("resolveProvider" to true))) { method, _, _ ->
            if (method == "textDocument/inlayHint") listOf(mapOf("position" to at(0, 3), "label" to ": T")) else null
        }
        val c = client(server).also { it.initialize() }
        val hint = c.inlayHints("file:///a.ts", 0, 0, 1, 0).single()
        assertSame(hint, c.resolveInlayHint(hint))
    }
}
