package com.whatcode.lsp

import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The client's side of the call hierarchy and the type hierarchy against scripted servers: what the client declares,
 * what it reads of the server's abilities, how it asks (the entry is handed back as it was sent, to the server that sent
 * it) and that a server that is silent, refuses or cannot do it is never a failure of the editor.
 */
class LspHierarchyClientTest {

    private val open = CopyOnWriteArrayList<LspConnection>()

    @After
    fun tearDown() = open.forEach { runCatching { it.close() } }

    private fun client(server: ScriptedServer): LspClient {
        val c = server.connect()
        open.add(c)
        return LspClient(c)
    }

    private fun at(line: Int, character: Int) = mapOf("line" to line, "character" to character)

    private fun entry(name: String, line: Int = 1, uri: String = "file:///p/a.ts", kind: Int = 12, data: Any? = null): Map<String, Any?> {
        val range = mapOf("start" to at(line, 0), "end" to at(line + 3, 1))
        val sel = mapOf("start" to at(line, 9), "end" to at(line, 9 + name.length))
        return mapOf("name" to name, "kind" to kind, "uri" to uri, "range" to range, "selectionRange" to sel) + (if (data != null) mapOf("data" to data) else emptyMap())
    }

    // ------------------------------------------------------------------ what the client declares and reads

    @Test
    fun theClientDeclaresBothHierarchiesAsNotRegisteredLater() {
        val server = ScriptedServer.withCapabilities(emptyMap())
        client(server).initialize()
        val params = server.paramsOf("initialize").single()!!
        @Suppress("UNCHECKED_CAST")
        val document = (params["capabilities"] as Map<String, Any?>)["textDocument"] as Map<String, Any?>
        assertEquals(mapOf("dynamicRegistration" to false), document["callHierarchy"])
        assertEquals(mapOf("dynamicRegistration" to false), document["typeHierarchy"])
    }

    @Test
    fun theServersAbilityToGiveEitherHierarchyIsRead() {
        val both = client(ScriptedServer.withCapabilities(mapOf("callHierarchyProvider" to true, "typeHierarchyProvider" to mapOf("id" to "x")))).initialize()
        assertTrue(both.callHierarchy)
        assertTrue(both.typeHierarchy)
        val calls = client(ScriptedServer.withCapabilities(mapOf("callHierarchyProvider" to true))).initialize()
        assertTrue(calls.callHierarchy)
        assertFalse(calls.typeHierarchy)
        val none = client(ScriptedServer.withCapabilities(mapOf("callHierarchyProvider" to false))).initialize()
        assertFalse(none.callHierarchy)
        assertFalse(client(ScriptedServer.withCapabilities(emptyMap())).initialize().typeHierarchy)
    }

    // ------------------------------------------------------------------ the call hierarchy

    @Test
    fun thePlaceOfTheCursorIsSentAndEachEntryKnowsItsServer() {
        val server = ScriptedServer.withCapabilities(mapOf("callHierarchyProvider" to true)) { method, _, _ ->
            if (method == "textDocument/prepareCallHierarchy") listOf(entry("run", line = 4)) else null
        }
        val c = client(server).also { it.initialize() }
        val items = c.prepareCallHierarchy("file:///p/a.ts", 4, 10)
        assertEquals(listOf("run"), items.map { it.name })
        assertEquals(4, items[0].line)
        assertEquals(9, items[0].character)
        assertSame(c, items[0].owner)
        assertEquals(
            Json.write(mapOf("textDocument" to mapOf("uri" to "file:///p/a.ts"), "position" to at(4, 10))),
            Json.write(server.paramsOf("textDocument/prepareCallHierarchy").single()),
        )
    }

    @Test
    fun theEntryIsHandedBackAsItWasSentToAskWhatCallsItAndWhatItCalls() {
        val sent = entry("run", data = mapOf("id" to 7))
        val server = ScriptedServer.withCapabilities(mapOf("callHierarchyProvider" to true)) { method, _, _ ->
            when (method) {
                "textDocument/prepareCallHierarchy" -> listOf(sent)
                "callHierarchy/incomingCalls" -> listOf(mapOf("from" to entry("main", line = 20), "fromRanges" to listOf(mapOf("start" to at(21, 2)), mapOf("start" to at(22, 2)))))
                "callHierarchy/outgoingCalls" -> listOf(mapOf("to" to entry("helper", line = 40), "fromRanges" to listOf(mapOf("start" to at(5, 4)))))
                else -> null
            }
        }
        val c = client(server).also { it.initialize() }
        val run = c.prepareCallHierarchy("file:///p/a.ts", 1, 10).single()
        val callers = c.calls(run, incoming = true)
        assertEquals(listOf("main"), callers.map { it.item.name })
        assertEquals(listOf(2), callers.map { it.calls })
        assertSame(c, callers[0].item.owner)
        val callees = c.calls(run, incoming = false)
        assertEquals(listOf("helper"), callees.map { it.item.name })
        assertEquals(1, callees[0].calls)
        // The server's own data goes back with the entry: it is how it knows which one is meant.
        assertEquals(Json.write(mapOf("item" to sent)), Json.write(server.paramsOf("callHierarchy/incomingCalls").single()))
        assertEquals(Json.write(mapOf("item" to sent)), Json.write(server.paramsOf("callHierarchy/outgoingCalls").single()))
    }

    @Test
    fun aServerThatCannotGiveACallHierarchyIsNotAsked() {
        val server = ScriptedServer.withCapabilities(emptyMap())
        val c = client(server).also { it.initialize() }
        assertTrue(c.prepareCallHierarchy("file:///p/a.ts", 0, 0).isEmpty())
        assertTrue(server.methods("textDocument/prepare").isEmpty())
    }

    @Test
    fun aCursorOnNothingGivesNoEntries() {
        val c = client(ScriptedServer.withCapabilities(mapOf("callHierarchyProvider" to true))).also { it.initialize() }
        assertTrue(c.prepareCallHierarchy("file:///p/a.ts", 0, 0).isEmpty())
    }

    @Test
    fun anEntryThatDidNotComeFromAServerHasNothingToAsk() {
        val server = ScriptedServer.withCapabilities(mapOf("callHierarchyProvider" to true))
        val c = client(server).also { it.initialize() }
        val plain = HierarchyItem("x", null, 12, "file:///p/a.ts", 0, 0)
        assertTrue(c.calls(plain, incoming = true).isEmpty())
        assertTrue(c.types(plain, supertypes = true).isEmpty())
        assertTrue(server.methods("callHierarchy/").isEmpty())
    }

    @Test
    fun aServerThatRefusesFailsTheAskAndNothingMore() {
        val server = ScriptedServer.withCapabilities(mapOf("callHierarchyProvider" to true)) { method, _, _ ->
            when (method) {
                "textDocument/prepareCallHierarchy" -> listOf(entry("run"))
                "callHierarchy/incomingCalls" -> ScriptedServer.Fail("still reading the project")
                else -> null
            }
        }
        val c = client(server).also { it.initialize() }
        val run = c.prepareCallHierarchy("file:///p/a.ts", 1, 10).single()
        assertTrue(runCatching { c.calls(run, incoming = true) }.isFailure)
        // It can be asked again, and the other direction is its own question.
        assertTrue(runCatching { c.calls(run, incoming = true) }.isFailure)
        assertTrue(c.calls(run, incoming = false).isEmpty())
        assertEquals(2, server.methods("callHierarchy/incomingCalls").size)
    }

    // ------------------------------------------------------------------ the type hierarchy

    @Test
    fun theParentsAndTheChildrenOfATypeAreAskedWithTheEntryAsItWasSent() {
        val sent = entry("Dog", kind = 5, data = "d")
        val server = ScriptedServer.withCapabilities(mapOf("typeHierarchyProvider" to true)) { method, _, _ ->
            when (method) {
                "textDocument/prepareTypeHierarchy" -> listOf(sent)
                "typeHierarchy/supertypes" -> listOf(entry("Animal", line = 2, kind = 11))
                "typeHierarchy/subtypes" -> listOf(entry("Puppy", line = 30, kind = 5), entry("Hound", line = 50, kind = 5))
                else -> null
            }
        }
        val c = client(server).also { it.initialize() }
        val dog = c.prepareTypeHierarchy("file:///p/a.ts", 1, 10).single()
        assertSame(c, dog.owner)
        val parents = c.types(dog, supertypes = true)
        assertEquals(listOf("Animal"), parents.map { it.item.name })
        assertSame(c, parents[0].item.owner)
        assertEquals(listOf("Puppy", "Hound"), c.types(dog, supertypes = false).map { it.item.name })
        assertEquals(Json.write(mapOf("item" to sent)), Json.write(server.paramsOf("typeHierarchy/supertypes").single()))
        assertEquals(Json.write(mapOf("item" to sent)), Json.write(server.paramsOf("typeHierarchy/subtypes").single()))
    }

    @Test
    fun aServerThatCannotGiveATypeHierarchyIsNotAsked() {
        val server = ScriptedServer.withCapabilities(mapOf("callHierarchyProvider" to true))
        val c = client(server).also { it.initialize() }
        assertTrue(c.prepareTypeHierarchy("file:///p/a.ts", 0, 0).isEmpty())
        assertTrue(server.methods("textDocument/prepareType").isEmpty())
    }
}
