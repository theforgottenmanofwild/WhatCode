package com.whatcode.lsp

import com.whatcode.settings.TerminalSettings
import com.whatcode.settings.ValueStore
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The client's side of the search for a symbol in the project against scripted servers: what the client declares, what
 * it reads of the server's abilities, how it asks and fills in a symbol's place, that a server that is silent, refuses
 * or cannot do it is never a failure of the editor, and that the servers of a whole project are asked and joined.
 */
class LspWorkspaceSymbolClientTest {

    private val open = CopyOnWriteArrayList<LspConnection>()

    @After
    fun tearDown() = open.forEach { runCatching { it.close() } }

    private fun client(server: ScriptedServer): LspClient {
        val c = server.connect()
        open.add(c)
        return LspClient(c)
    }

    private fun at(line: Int, character: Int) = mapOf("line" to line, "character" to character)

    private fun found(name: String, uri: String = "file:///p/a.ts", line: Int = 1, kind: Int = 5, extra: Map<String, Any?> = emptyMap()): Map<String, Any?> =
        mapOf("name" to name, "kind" to kind, "location" to mapOf("uri" to uri, "range" to mapOf("start" to at(line, 0), "end" to at(line, 3)))) + extra

    // ------------------------------------------------------------------ what the client declares and reads

    @Test
    fun theClientDeclaresTheSymbolKindsTheTagAndTheLateWhereOrAServerMaySendLess() {
        val server = ScriptedServer.withCapabilities(emptyMap())
        client(server).initialize()
        val params = server.paramsOf("initialize").single()!!
        @Suppress("UNCHECKED_CAST")
        val workspace = (params["capabilities"] as Map<String, Any?>)["workspace"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val symbol = workspace["symbol"] as Map<String, Any?>
        assertEquals(false, symbol["dynamicRegistration"])
        assertEquals(Json.write(mapOf("valueSet" to (1..26).toList())), Json.write(symbol["symbolKind"]))
        assertEquals(Json.write(mapOf("valueSet" to listOf(1))), Json.write(symbol["tagSupport"]))
        assertEquals(mapOf("properties" to listOf("location.range")), symbol["resolveSupport"])
    }

    @Test
    fun theServersAbilityToListAndToFillInSymbolsIsRead() {
        val plain = client(ScriptedServer.withCapabilities(mapOf("workspaceSymbolProvider" to true))).initialize()
        assertTrue(plain.workspaceSymbol)
        assertFalse(plain.workspaceSymbolResolve)
        val full = client(ScriptedServer.withCapabilities(mapOf("workspaceSymbolProvider" to mapOf("resolveProvider" to true)))).initialize()
        assertTrue(full.workspaceSymbol)
        assertTrue(full.workspaceSymbolResolve)
        val none = client(ScriptedServer.withCapabilities(emptyMap())).initialize()
        assertFalse(none.workspaceSymbol)
        assertFalse(none.workspaceSymbolResolve)
        assertFalse(client(ScriptedServer.withCapabilities(mapOf("workspaceSymbolProvider" to false))).initialize().workspaceSymbol)
    }

    // ------------------------------------------------------------------ asking

    @Test
    fun theWordsTypedAreSentAndEachSymbolKnowsItsServer() {
        val server = ScriptedServer.withCapabilities(mapOf("workspaceSymbolProvider" to true)) { method, _, _ ->
            if (method == "workspace/symbol") listOf(found("Foo"), found("FooBar", line = 7)) else null
        }
        val c = client(server).also { it.initialize() }
        val out = c.workspaceSymbols("Foo")
        assertEquals(listOf("Foo", "FooBar"), out.map { it.name })
        assertTrue(out.all { it.owner === c })
        assertEquals(mapOf("query" to "Foo"), server.paramsOf("workspace/symbol").single())
    }

    @Test
    fun aServerThatCannotListSymbolsIsNotAsked() {
        val server = ScriptedServer.withCapabilities(emptyMap())
        val c = client(server).also { it.initialize() }
        assertTrue(c.workspaceSymbols("x").isEmpty())
        assertTrue(server.methods("workspace/symbol").isEmpty())
    }

    @Test
    fun aServerWithNothingToSayGivesAnEmptyList() {
        val c = client(ScriptedServer.withCapabilities(mapOf("workspaceSymbolProvider" to true))).also { it.initialize() }
        assertTrue(c.workspaceSymbols("x").isEmpty())
    }

    @Test
    fun aServerThatRefusesFailsTheAskAndNothingMore() {
        val server = ScriptedServer.withCapabilities(mapOf("workspaceSymbolProvider" to true)) { method, _, _ ->
            if (method == "workspace/symbol") ScriptedServer.Fail("still reading the project") else null
        }
        val c = client(server).also { it.initialize() }
        assertTrue(runCatching { c.workspaceSymbols("x") }.isFailure)
        assertTrue(runCatching { c.workspaceSymbols("x") }.isFailure)
        assertEquals(2, server.methods("workspace/symbol").size)
    }

    // ------------------------------------------------------------------ filling in a place

    @Test
    fun aSymbolWithOnlyAFileIsAskedForItsPlaceByTheServerThatSentIt() {
        val bare = mapOf("name" to "Big", "kind" to 5, "location" to mapOf("uri" to "file:///p/big.ts"), "data" to 7)
        val server = ScriptedServer.withCapabilities(mapOf("workspaceSymbolProvider" to mapOf("resolveProvider" to true))) { method, _, _ ->
            when (method) {
                "workspace/symbol" -> listOf(bare)
                "workspaceSymbol/resolve" -> found("Big", "file:///p/big.ts", line = 40)
                else -> null
            }
        }
        val c = client(server).also { it.initialize() }
        val symbol = c.workspaceSymbols("Big").single()
        assertFalse(symbol.placed)
        val resolved = c.resolveWorkspaceSymbol(symbol)
        assertEquals(40, resolved.line)
        assertSame(c, resolved.owner)
        // What was sent is handed back unchanged.
        assertEquals(Json.write(bare), Json.write(server.paramsOf("workspaceSymbol/resolve").single()))
    }

    @Test
    fun aSymbolThatHasItsPlaceOrAServerThatCannotFillItInIsNotAsked() {
        val server = ScriptedServer.withCapabilities(mapOf("workspaceSymbolProvider" to mapOf("resolveProvider" to true)))
        val c = client(server).also { it.initialize() }
        val placed = Lsp.workspaceSymbols(listOf(found("A"))).single()
        assertSame(placed, c.resolveWorkspaceSymbol(placed))
        val plainServer = ScriptedServer.withCapabilities(mapOf("workspaceSymbolProvider" to true))
        val p = client(plainServer).also { it.initialize() }
        val bare = Lsp.workspaceSymbols(listOf(mapOf("name" to "B", "kind" to 5, "location" to mapOf("uri" to "file:///p/b.ts")))).single()
        assertSame(bare, p.resolveWorkspaceSymbol(bare))
        assertTrue(server.methods("workspaceSymbol/resolve").isEmpty())
        assertTrue(plainServer.methods("workspaceSymbol/resolve").isEmpty())
    }

    @Test
    fun aServerThatFillsInNothingLeavesTheSymbolAsItWas() {
        val bare = mapOf("name" to "B", "kind" to 5, "location" to mapOf("uri" to "file:///p/b.ts"))
        val server = ScriptedServer.withCapabilities(mapOf("workspaceSymbolProvider" to mapOf("resolveProvider" to true)))
        val c = client(server).also { it.initialize() }
        val symbol = Lsp.workspaceSymbols(listOf(bare)).single()
        assertSame(symbol, c.resolveWorkspaceSymbol(symbol))
        assertNull(symbol.owner)
    }

    // ------------------------------------------------------------------ the servers of a project

    private class MapStore : ValueStore {
        val m = HashMap<String, Any?>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: Any?) { if (value == null) m.remove(key) else m[key] = value }
    }

    private fun def(id: String, language: String, priority: Int) = ServerDef(
        ServerSpec(id, id, setOf(language), emptyList(), priority), binary = id, launch = listOf(id),
        sources = emptyMap<TerminalSettings.Backend, List<InstallSource>>(),
    )

    private val store = MapStore()
    private val scripted = HashMap<String, ScriptedServer>()

    private fun serverFor(id: String, symbol: String) = ScriptedServer.withCapabilities(mapOf("workspaceSymbolProvider" to true)) { method, _, _ ->
        if (method == "workspace/symbol") listOf(found(symbol, "file:///p/$id.txt")) else null
    }.also { scripted[id] = it }

    private val servers = ManagedServers(
        defs = { listOf(def("ts", "TypeScript", 0), def("css", "CSS", 1)) },
        settings = { LspServerSettings(store) },
        installed = { true },
        roots = LspRoots({ emptySet<String>() }, "/p"),
        connect = { key, _ -> serverFor(key.serverId, if (key.serverId == "ts") "Widget" else ".widget").connect().also { open.add(it) } },
        main = { it.run() },
    )

    private val tsFile = Lsp.fileUri("/p/a.ts")
    private val cssFile = Lsp.fileUri("/p/b.css")

    private fun await(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 4000
        while (!ok()) {
            assertTrue("timed out waiting for $what", System.currentTimeMillis() < end)
            Thread.sleep(5)
        }
    }

    private fun bothRunning() {
        servers.fileShown(tsFile, "TypeScript", "x")
        servers.fileShown(cssFile, "CSS", "y")
        await("both servers") { servers.statuses().count { it.phase == LspScheduler.Phase.RUNNING } == 2 }
    }

    private fun searchProject(workspace: String? = "/p"): Pair<List<String>?, String?> {
        var out: List<String>? = null
        var why: String? = null
        var done = false
        servers.askProject(
            tsFile, workspace, LspServerSettings.Feature.NAVIGATION, { it.workspaceSymbol }, { c -> c.workspaceSymbols("w") },
            { WorkspaceSymbols.join(it) },
        ) { symbols, reason -> out = symbols?.map { it.name }; why = reason; done = true }
        await("an answer") { done }
        return out to why
    }

    @After
    fun stop() = servers.shutdown()

    @Test
    fun everyServerOfTheProjectIsAskedTheOnesOfTheFileFirstAndTheAnswersAreJoined() {
        bothRunning()
        assertEquals(listOf("Widget", ".widget"), searchProject().first)
        assertEquals(1, scripted.getValue("ts").methods("workspace/symbol").size)
        assertEquals(1, scripted.getValue("css").methods("workspace/symbol").size)
    }

    @Test
    fun theStateOfAFileSaysProjectSymbolsAreThereWhenItsServerCanDoThem() {
        servers.fileShown(tsFile, "TypeScript", "x")
        await("the server") { servers.state(tsFile).phase == LspManager.Phase.READY }
        assertTrue(servers.state(tsFile).capabilities!!.workspaceSymbol)
        // Switched off for the server on its page (navigation), the file no longer offers it.
        LspServerSettings(store).setFeature("ts", LspServerSettings.Feature.NAVIGATION, false)
        assertFalse(servers.state(tsFile).capabilities!!.workspaceSymbol)
    }

    @Test
    fun aServerWithNavigationSwitchedOffIsLeftOutOfTheSearch() {
        bothRunning()
        LspServerSettings(store).setFeature("css", LspServerSettings.Feature.NAVIGATION, false)
        assertEquals(listOf("Widget"), searchProject().first)
    }

    @Test
    fun withNoServerReadyTheAnswerSaysSoInsteadOfFailing() {
        val (symbols, why) = searchProject()
        assertNull(symbols)
        assertEquals("No language server is ready for this.", why)
    }

    @Test
    fun aServerOfAnotherProjectIsOnlyAskedWhenItsFolderIsTheOneOpen() {
        servers.fileShown(tsFile, "TypeScript", "x")
        servers.fileShown(Lsp.fileUri("/q/c.css"), "CSS", "y")
        await("both servers") { servers.statuses().count { it.phase == LspScheduler.Phase.RUNNING } == 2 }
        // The CSS server's root is /q: not the root of the file, and not under /p.
        assertEquals(listOf("Widget"), searchProject("/p").first)
        assertEquals(listOf("Widget"), searchProject(null).first)
        // With /q the open folder it belongs to the project that is being looked at.
        assertEquals(listOf("Widget", ".widget"), searchProject("/q").first)
    }
}
