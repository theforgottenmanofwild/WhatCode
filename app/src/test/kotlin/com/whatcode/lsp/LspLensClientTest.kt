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
 * The client's side of code lens against a scripted server: what the client declares, what it reads of the server's
 * abilities, how it asks, how it reads the answer (lenses with and without words, the places a lens lists), how a lens
 * is filled in and run, and that a server that is silent, refuses or cannot do it is never a failure of the editor.
 */
class LspLensClientTest {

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

    private fun lens(line: Int, title: String? = null, name: String = "test.run", extra: Map<String, Any?> = emptyMap()): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        m["range"] = range(line, 0, line, 9)
        if (title != null) m["command"] = mapOf("title" to title, "command" to name, "arguments" to listOf("a", 1))
        m.putAll(extra)
        return m
    }

    // ------------------------------------------------------------------ what the client declares and reads

    @Test
    fun theClientDeclaresCodeLensAndItsRefreshOrAServerSendsNothing() {
        val server = ScriptedServer.withCapabilities(emptyMap())
        client(server).initialize(rootUri = null)
        val params = server.paramsOf("initialize").single()!!
        @Suppress("UNCHECKED_CAST")
        val caps = params["capabilities"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val text = caps["textDocument"] as Map<String, Any?>
        assertEquals(mapOf("dynamicRegistration" to false), text["codeLens"])
        @Suppress("UNCHECKED_CAST")
        val ws = caps["workspace"] as Map<String, Any?>
        assertEquals(mapOf("refreshSupport" to true), ws["codeLens"])
        assertEquals(mapOf("dynamicRegistration" to false), ws["executeCommand"])
    }

    @Test
    fun theServersAbilityToGiveAndToFillInLensesIsRead() {
        val plain = client(ScriptedServer.withCapabilities(mapOf("codeLensProvider" to emptyMap<String, Any?>()))).initialize()
        assertTrue(plain.codeLens)
        assertFalse(plain.codeLensResolve)
        val full = client(ScriptedServer.withCapabilities(mapOf("codeLensProvider" to mapOf("resolveProvider" to true)))).initialize()
        assertTrue(full.codeLens)
        assertTrue(full.codeLensResolve)
        val none = client(ScriptedServer.withCapabilities(emptyMap())).initialize()
        assertFalse(none.codeLens)
        assertFalse(none.codeLensResolve)
    }

    // ------------------------------------------------------------------ asking

    @Test
    fun theFileAskedAboutIsSentAndEachLensKnowsItsServer() {
        val server = ScriptedServer.withCapabilities(mapOf("codeLensProvider" to mapOf("resolveProvider" to true))) { method, _, _ ->
            if (method == "textDocument/codeLens") listOf(lens(0, "2 references"), lens(4)) else null
        }
        val c = client(server).also { it.initialize() }
        val out = c.codeLenses("file:///a.ts")
        assertEquals(2, out.size)
        assertTrue(out.all { it.owner === c })
        val sent = server.paramsOf("textDocument/codeLens").single()!!
        assertEquals(Json.write(mapOf("uri" to "file:///a.ts")), Json.write(sent["textDocument"]))
    }

    @Test
    fun aServerThatCannotGiveLensesIsNotAsked() {
        val server = ScriptedServer.withCapabilities(emptyMap())
        val c = client(server).also { it.initialize() }
        assertTrue(c.codeLenses("file:///a.ts").isEmpty())
        assertTrue(server.methods("textDocument/codeLens").isEmpty())
    }

    @Test
    fun aServerWithNothingToSayGivesAnEmptyList() {
        val c = client(ScriptedServer.withCapabilities(mapOf("codeLensProvider" to emptyMap<String, Any?>()))).also { it.initialize() }
        assertTrue(c.codeLenses("file:///a.ts").isEmpty())
    }

    @Test
    fun aServerThatRefusesFailsTheAskAndNothingMore() {
        val server = ScriptedServer.withCapabilities(mapOf("codeLensProvider" to emptyMap<String, Any?>())) { method, _, _ ->
            if (method == "textDocument/codeLens") ScriptedServer.Fail("content modified") else null
        }
        val c = client(server).also { it.initialize() }
        assertTrue(runCatching { c.codeLenses("file:///a.ts") }.isFailure)
        // The connection still works for the next ask.
        assertTrue(runCatching { c.codeLenses("file:///a.ts") }.isFailure)
        assertEquals(2, server.methods("textDocument/codeLens").size)
    }

    // ------------------------------------------------------------------ reading the answer

    @Test
    fun aLensWithWordsIsReadWithItsPlaceItsCommandAndWhatItWasSent() {
        val sent = lens(3, "Run test", "gopls.run_tests", mapOf("data" to mapOf("id" to 5)))
        val l = Lsp.codeLenses(listOf(sent)).single()
        assertEquals(3, l.line); assertEquals(0, l.character)
        assertEquals(3, l.endLine); assertEquals(9, l.endChar)
        assertEquals("Run test", l.command?.title)
        assertEquals("gopls.run_tests", l.command?.command)
        assertEquals(listOf<Any?>("a", 1), l.command?.arguments)
        assertFalse(l.stale)
        assertSame(sent, l.raw)
    }

    @Test
    fun aLensWithNoWordsIsKeptBecauseTheServerMayFillItInWhenAsked() {
        val l = Lsp.codeLenses(listOf(lens(2, null, extra = mapOf("data" to "x")))).single()
        assertNull(l.command)
        assertNotNull(l.raw)
    }

    @Test
    fun aLensWithOnlyAStartIsReadAsAnEmptyRange() {
        val m = mapOf("range" to mapOf("start" to at(7, 2)))
        val l = Lsp.codeLenses(listOf(m)).single()
        assertEquals(7, l.line); assertEquals(2, l.character)
        assertEquals(7, l.endLine); assertEquals(2, l.endChar)
    }

    @Test
    fun whatIsNotALensIsLeftOutAndTheRestIsKept() {
        val out = Lsp.codeLenses(
            listOf(
                "text", null, 5,
                mapOf("command" to mapOf("title" to "no range", "command" to "x")),
                mapOf("range" to "wrong"),
                mapOf("range" to mapOf("end" to at(0, 0))),
                lens(1, "ok"),
            ),
        )
        assertEquals(listOf("ok"), out.map { it.command?.title })
    }

    @Test
    fun aCommandWithNoNameIsNoCommandButTheLensStays() {
        val m = mapOf("range" to range(0, 0, 0, 1), "command" to mapOf("title" to "nameless"))
        val l = Lsp.codeLenses(listOf(m)).single()
        assertNull(l.command)
    }

    @Test
    fun nothingOrSomethingThatIsNotAListIsNoLenses() {
        assertTrue(Lsp.codeLenses(null).isEmpty())
        assertTrue(Lsp.codeLenses(emptyList<Any?>()).isEmpty())
        assertTrue(Lsp.codeLenses("nope").isEmpty())
        assertTrue(Lsp.codeLenses(lens(0, "x")).isEmpty())
    }

    @Test
    fun noMoreThanTheLimitAreRead() {
        val many = (0 until CodeLenses.MAX_LENSES + 40).map { lens(it, "n") }
        assertEquals(CodeLenses.MAX_LENSES, Lsp.codeLenses(many).size)
    }

    @Test
    fun theWordsOfALensThatListsPlacesLeadToThePlacesItGave() {
        val places = listOf(mapOf("uri" to "file:///b.ts", "range" to range(8, 1, 8, 4)))
        val cmd = mapOf(
            "title" to "1 reference", "command" to "editor.action.showReferences",
            "arguments" to listOf("file:///a.ts", at(0, 6), places),
        )
        val l = Lsp.codeLenses(listOf(mapOf("range" to range(0, 0, 0, 5), "command" to cmd))).single()
        val action = CodeLenses.actionOf(l.command!!) as CodeLenses.Action.ShowReferences
        assertEquals("file:///b.ts", action.places.single().uri)
        assertEquals(8, action.places.single().line)
        assertEquals(1, action.places.single().character)
    }

    // ------------------------------------------------------------------ filling in the one that has no words

    @Test
    fun theLensAsItWasSentIsHandedBackAndTheFilledInOneIsRead() {
        val sent = lens(0, null, extra = mapOf("data" to mapOf("id" to 7)))
        val server = ScriptedServer.withCapabilities(mapOf("codeLensProvider" to mapOf("resolveProvider" to true))) { method, params, _ ->
            when (method) {
                "textDocument/codeLens" -> listOf(sent)
                "codeLens/resolve" -> params!!.toMutableMap().also {
                    it["command"] = mapOf("title" to "3 references", "command" to "editor.action.showReferences", "arguments" to emptyList<Any?>())
                }
                else -> null
            }
        }
        val c = client(server).also { it.initialize() }
        val lensWithNoWords = c.codeLenses("file:///a.ts").single()
        val resolved = c.resolveCodeLens(lensWithNoWords)
        assertEquals(Json.write(sent), Json.write(server.paramsOf("codeLens/resolve").single()))
        assertEquals("3 references", resolved.command?.title)
        assertSame(c, resolved.owner)
        assertFalse(resolved.stale)
    }

    @Test
    fun aLensThatShowsWordsOfAnEarlierAnswerIsFilledInAgainButOneThatIsFilledInIsNotAsked() {
        val server = ScriptedServer.withCapabilities(mapOf("codeLensProvider" to mapOf("resolveProvider" to true))) { method, params, _ ->
            if (method == "codeLens/resolve") params!!.toMutableMap().also { it["command"] = mapOf("title" to "new", "command" to "x") } else null
        }
        val c = client(server).also { it.initialize() }
        val raw = lens(0, null)
        val stale = CodeLens(0, 0, 0, 9, LspCommand("old", "x", emptyList()), raw, stale = true)
        assertEquals("new", c.resolveCodeLens(stale).command?.title)
        val current = CodeLens(0, 0, 0, 9, LspCommand("fine", "x", emptyList()), raw, stale = false)
        assertSame(current, c.resolveCodeLens(current))
        assertEquals(1, server.methods("codeLens/resolve").size)
    }

    @Test
    fun aServerThatCannotFillInALensIsNotAskedAndTheLensStays() {
        val server = ScriptedServer.withCapabilities(mapOf("codeLensProvider" to emptyMap<String, Any?>())) { method, _, _ ->
            if (method == "textDocument/codeLens") listOf(lens(0)) else null
        }
        val c = client(server).also { it.initialize() }
        val l = c.codeLenses("file:///a.ts").single()
        assertSame(l, c.resolveCodeLens(l))
        assertTrue(server.methods("codeLens/resolve").isEmpty())
    }

    @Test
    fun aServerThatAnswersNothingToTheFillingInLeavesTheLensAsItIs() {
        val server = ScriptedServer.withCapabilities(mapOf("codeLensProvider" to mapOf("resolveProvider" to true))) { method, _, _ ->
            if (method == "textDocument/codeLens") listOf(lens(0)) else null
        }
        val c = client(server).also { it.initialize() }
        val l = c.codeLenses("file:///a.ts").single()
        assertSame(l, c.resolveCodeLens(l))
    }

    @Test
    fun aServerThatRefusesToFillInALensFailsThatAskOnly() {
        val server = ScriptedServer.withCapabilities(mapOf("codeLensProvider" to mapOf("resolveProvider" to true))) { method, _, _ ->
            when (method) {
                "textDocument/codeLens" -> listOf(lens(0), lens(1))
                "codeLens/resolve" -> ScriptedServer.Fail("cancelled")
                else -> null
            }
        }
        val c = client(server).also { it.initialize() }
        val both = c.codeLenses("file:///a.ts")
        assertTrue(runCatching { c.resolveCodeLens(both[0]) }.isFailure)
        // The next lens can still be asked about on the same connection.
        assertTrue(runCatching { c.resolveCodeLens(both[1]) }.isFailure)
        assertEquals(2, server.methods("codeLens/resolve").size)
    }

    // ------------------------------------------------------------------ running a lens, and settings pushed after start

    @Test
    fun aLensCommandIsRunByTheServerWithItsArguments() {
        val server = ScriptedServer.withCapabilities(mapOf("executeCommandProvider" to mapOf("commands" to listOf("test.run"))))
        val c = client(server).also { it.initialize() }
        c.executeCommand(LspCommand("Run test", "test.run", listOf("a", 1)))
        val sent = server.paramsOf("workspace/executeCommand").single()!!
        assertEquals("test.run", sent["command"])
        assertEquals(Json.write(listOf("a", 1)), Json.write(sent["arguments"]))
    }

    @Test
    fun aCommandTheServerRefusesFailsThatRunOnly() {
        val server = ScriptedServer.withCapabilities(emptyMap()) { method, _, _ ->
            if (method == "workspace/executeCommand") ScriptedServer.Fail("unknown command") else null
        }
        val c = client(server).also { it.initialize() }
        val failure = runCatching { c.executeCommand(LspCommand("x", "nope", emptyList())) }.exceptionOrNull()
        assertNotNull(failure)
        assertTrue(failure!!.message!!.contains("unknown command"))
    }

    @Test
    fun settingsAServerReadsFromTheClientAreSentAsAChangeOfConfigurationAndNotAskedFor() {
        val server = ScriptedServer.withCapabilities(emptyMap())
        val c = client(server).also { it.initialize() }
        c.changeConfiguration(mapOf("typescript" to mapOf("referencesCodeLens" to mapOf("enabled" to true))))
        // A notification has no answer, so a request after it is what shows that the server has read it (they arrive in order).
        c.executeCommand(LspCommand("x", "y", emptyList()))
        val sent = server.paramsOf("workspace/didChangeConfiguration").single()!!
        assertEquals(
            Json.write(mapOf("typescript" to mapOf("referencesCodeLens" to mapOf("enabled" to true)))),
            Json.write(sent["settings"]),
        )
    }
}
