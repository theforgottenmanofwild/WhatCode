package com.whatcode.lsp

import com.whatcode.settings.TerminalSettings
import com.whatcode.settings.ValueStore
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagedServersTest {

    private class MapStore : ValueStore {
        val m = HashMap<String, Any?>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: Any?) { if (value == null) m.remove(key) else m[key] = value }
    }

    /** A server over two pipes that completes with its own name and reports one problem for each file it is given. */
    private class Fake(val name: String) {
        private val toServer = PipedOutputStream()
        private val serverIn = PipedInputStream(toServer, 1 shl 16)
        private val fromServer = PipedOutputStream()
        private val clientIn = PipedInputStream(fromServer, 1 shl 16)
        val seen = CopyOnWriteArrayList<String>()

        fun connect(): LspConnection {
            Thread { runCatching { serve() } }.apply { isDaemon = true }.start()
            return LspConnection.overStreams(clientIn, toServer) { fromServer.close() }
        }

        fun die() = fromServer.close()

        private fun send(m: Map<String, Any?>) {
            fromServer.write(Lsp.frame(Json.write(m + ("jsonrpc" to "2.0"))))
            fromServer.flush()
        }

        private fun serve() {
            while (true) {
                val text = Lsp.readFrame(serverIn) ?: return
                val m = Json.parse(text) as Map<*, *>
                val method = m["method"] as? String ?: continue
                seen.add(method)
                val params = m["params"] as? Map<*, *>
                if (method == "textDocument/didOpen") {
                    val uri = (params!!["textDocument"] as Map<*, *>)["uri"]
                    val range = mapOf("start" to mapOf("line" to 0, "character" to 0), "end" to mapOf("line" to 0, "character" to 1))
                    send(mapOf("method" to "textDocument/publishDiagnostics", "params" to mapOf("uri" to uri, "diagnostics" to listOf(mapOf("range" to range, "message" to name)))))
                }
                val id = m["id"] ?: continue
                val result: Any? = when (method) {
                    "initialize" -> mapOf("capabilities" to mapOf("completionProvider" to emptyMap<String, Any>(), "hoverProvider" to true))
                    "textDocument/completion" -> listOf(mapOf("label" to name), mapOf("label" to "both"))
                    else -> null
                }
                send(mapOf("id" to id, "result" to result))
            }
        }
    }

    private fun def(id: String, priority: Int, markers: List<String> = emptyList()) = ServerDef(
        ServerSpec(id, id, setOf("TypeScript"), markers, priority), binary = id, launch = listOf(id),
        sources = emptyMap<TerminalSettings.Backend, List<InstallSource>>(),
    )

    private val store = MapStore()
    private val installed = HashSet(listOf("one", "two"))
    private val fakes = CopyOnWriteArrayList<Fake>()
    private val problems = HashMap<String, List<String>>()

    private val servers = ManagedServers(
        defs = { listOf(def("one", 0), def("two", 1)) },
        settings = { LspServerSettings(store) },
        installed = { it in installed },
        roots = LspRoots({ emptySet<String>() }, "/p"),
        connect = { key, _ -> Fake(key.serverId).also { fakes.add(it) }.connect() },
        main = { it.run() },
    ).also {
        it.listener = object : LspManager.Listener {
            override fun diagnostics(uri: String, list: List<Diagnostic>) = synchronized(problems) { problems[uri] = list.map { d -> d.message } }
            override fun stateChanged() {}
        }
    }

    private val uri = Lsp.fileUri("/p/a.ts")

    @After
    fun stop() = servers.shutdown()

    private fun await(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 4000
        while (!ok()) {
            assertTrue("timed out waiting for $what", System.currentTimeMillis() < end)
            Thread.sleep(5)
        }
    }

    private fun shownProblems() = synchronized(problems) { problems[uri].orEmpty().sorted() }

    private fun complete(): List<String>? {
        var out: List<String>? = null
        var done = false
        servers.ask(
            uri, LspServerSettings.Feature.COMPLETION, { it.completion }, false, { c -> c.completion(uri, 0, 0) },
            { lists -> LspMerge.union(lists) { it.label } },
        ) { found, _ -> out = found?.map { it.label }; done = true }
        await("an answer") { done }
        return out
    }

    @Test
    fun nothingStartsForAServerThatIsNotInstalled() {
        installed.clear()
        servers.fileShown(uri, "TypeScript", "x")
        assertTrue(!servers.handles("TypeScript"))
        assertTrue(servers.statuses().isEmpty())
        assertTrue(fakes.isEmpty())
    }

    @Test
    fun aFileWithNoPathOnThePhoneIsLeftAlone() {
        servers.fileShown(Lsp.documentUri("content://x", "a.ts"), "TypeScript", "x")
        assertTrue(fakes.isEmpty())
    }

    @Test
    fun twoServersServeOneFileAndTheirAnswersAreJoinedInOrder() {
        servers.fileShown(uri, "TypeScript", "x")
        await("both problems") { shownProblems() == listOf("one", "two") }
        assertEquals(listOf("one", "both", "two"), complete())
        assertEquals(LspManager.Phase.READY, servers.state(uri).phase)
    }

    @Test
    fun switchedOffFeaturesAreNotUsed() {
        val s = LspServerSettings(store)
        s.setFeature("two", LspServerSettings.Feature.COMPLETION, false)
        s.setFeature("two", LspServerSettings.Feature.DIAGNOSTICS, false)
        servers.fileShown(uri, "TypeScript", "x")
        await("both servers") { servers.statuses().all { it.phase == LspScheduler.Phase.RUNNING } && shownProblems() == listOf("one") }
        assertEquals(listOf("one", "both"), complete())
    }

    @Test
    fun switchingAServerOffStopsItAndTakesItsProblemsAway() {
        servers.fileShown(uri, "TypeScript", "x")
        await("both problems") { shownProblems() == listOf("one", "two") }
        LspServerSettings(store).setEnabled("two", false)
        servers.settingsChanged()
        await("one server") { shownProblems() == listOf("one") && servers.statuses().size == 1 }
    }

    @Test
    fun aServerThatDiesIsStartedAgainAndToldAboutTheFile() {
        LspServerSettings(store).setEnabled("two", false)
        servers.fileShown(uri, "TypeScript", "x")
        await("the first start") { fakes.size == 1 && "textDocument/didOpen" in fakes[0].seen }
        fakes[0].die()
        await("a second start") { fakes.size == 2 && "textDocument/didOpen" in fakes[1].seen }
    }

    @Test
    fun aFailedInitializeIsExplainedWithoutTheProtocolWords() {
        val raw = "Request initialize failed with message: Could not find a valid TypeScript installation. Please ensure that the \"typescript\" dependency is installed in the workspace. Exiting."
        val says = ManagedServers.explainFailure(raw)
        assertTrue("Update" in says && "TypeScript 6" in says && "Request initialize" !in says)
        assertEquals("Out of memory", ManagedServers.explainFailure("Request initialize failed with message: Out of memory"))
        assertEquals("The server could not be started.", ManagedServers.explainFailure(null))
    }
}
