package com.whatcode.lsp

import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The client's side of semantic tokens against a server that is scripted to answer like a real one: what the client
 * declares, how it asks for changes since the last answer, and what it does when the server forgot that answer.
 */
class LspSemanticClientTest {

    /** A server on the other end of two pipes. It remembers each request it got and answers by [answer]. */
    private class Server(private val answer: (method: String, params: Map<String, Any?>?, nth: Int) -> Any?) {
        private val toServer = PipedOutputStream()
        private val serverIn = PipedInputStream(toServer, 1 shl 20)
        private val fromServer = PipedOutputStream()
        val clientIn = PipedInputStream(fromServer, 1 shl 20)
        val clientOut: PipedOutputStream get() = toServer
        val requests = CopyOnWriteArrayList<Pair<String, Map<String, Any?>?>>()
        private val counts = HashMap<String, Int>()

        /** What a request may answer with to say it failed (the server forgot something). */
        class Fail(val message: String = "no longer known")

        private fun send(m: Map<String, Any?>) = synchronized(fromServer) { fromServer.write(Lsp.frame(Json.write(m))); fromServer.flush() }

        init {
            Thread {
                try {
                    while (true) {
                        val text = Lsp.readFrame(serverIn) ?: break
                        @Suppress("UNCHECKED_CAST")
                        val m = Json.parse(text) as Map<String, Any?>
                        val method = m["method"] as? String ?: continue
                        val id = m["id"]
                        @Suppress("UNCHECKED_CAST")
                        val params = m["params"] as? Map<String, Any?>
                        requests.add(method to params)
                        if (id == null) continue
                        if (method == "test/refresh") send(mapOf("jsonrpc" to "2.0", "id" to 77, "method" to "workspace/semanticTokens/refresh"))
                        val n = synchronized(counts) { (counts[method] ?: 0).also { counts[method] = it + 1 } }
                        val result = answer(method, params, n)
                        if (result is Fail) send(mapOf("jsonrpc" to "2.0", "id" to id, "error" to mapOf("code" to -32001, "message" to result.message)))
                        else send(mapOf("jsonrpc" to "2.0", "id" to id, "result" to result))
                    }
                } catch (_: Exception) {
                }
            }.apply { isDaemon = true }.start()
        }

        fun methods(prefix: String) = requests.map { it.first }.filter { it.startsWith(prefix) }
        fun paramsOf(method: String) = requests.filter { it.first == method }.map { it.second }
    }

    private val open = ArrayList<LspConnection>()

    @After
    fun tearDown() = open.forEach { runCatching { it.close() } }

    private val legend = mapOf("tokenTypes" to listOf("class", "function"), "tokenModifiers" to listOf("declaration"))

    private fun initialize(provider: Any?) = mapOf("capabilities" to (if (provider == null) emptyMap() else mapOf("semanticTokensProvider" to provider)))

    private fun client(server: Server): LspClient {
        val c = LspConnection.overStreams(server.clientIn, server.clientOut) { }
        open.add(c)
        return LspClient(c)
    }

    private val fullAndDelta = mapOf("legend" to legend, "full" to mapOf("delta" to true), "range" to true)

    private fun script(vararg onSemantic: (String, Map<String, Any?>?, Int) -> Any?, provider: Any? = fullAndDelta) = Server { method, params, nth ->
        when (method) {
            "initialize" -> initialize(provider)
            "shutdown" -> null
            else -> onSemantic.firstNotNullOfOrNull { f -> f(method, params, nth) } ?: null
        }
    }

    // ------------------------------------------------------------------ what the client declares and reads

    @Test
    fun theClientDeclaresWhatItCanColourOrAServerSendsNothing() {
        val server = script()
        client(server).initialize(rootUri = null)
        val params = server.paramsOf("initialize").single()!!
        @Suppress("UNCHECKED_CAST")
        val text = (params["capabilities"] as Map<String, Any?>)["textDocument"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val st = text["semanticTokens"] as Map<String, Any?>
        assertEquals(SemanticTokens.TYPES, st["tokenTypes"])
        assertEquals(SemanticTokens.MODIFIERS, st["tokenModifiers"])
        assertEquals(listOf("relative"), st["formats"])
        @Suppress("UNCHECKED_CAST")
        val requests = st["requests"] as Map<String, Any?>
        assertEquals(true, requests["range"])
        assertEquals(mapOf("delta" to true), requests["full"])
        assertEquals(false, st["multilineTokenSupport"])
        assertEquals(false, st["overlappingTokenSupport"])
        @Suppress("UNCHECKED_CAST")
        val ws = (params["capabilities"] as Map<String, Any?>)["workspace"] as Map<String, Any?>
        assertEquals(mapOf("refreshSupport" to true), ws["semanticTokens"])
    }

    @Test
    fun theServersAbilitiesAndItsLegendAreRead() {
        val caps = client(script()).initialize()
        assertTrue(caps.semanticFull)
        assertTrue(caps.semanticDelta)
        assertTrue(caps.semanticRange)
        assertTrue(caps.semanticTokens)
        assertEquals(listOf("class", "function"), caps.semanticLegend!!.types)
        assertEquals(listOf("declaration"), caps.semanticLegend!!.modifiers)
    }

    @Test
    fun aServerThatOnlyKnowsRangesOrOnlyWholeFilesIsReadAsThat() {
        val onlyFull = client(script(provider = mapOf("legend" to legend, "full" to true))).initialize()
        assertTrue(onlyFull.semanticFull); assertFalse(onlyFull.semanticDelta); assertFalse(onlyFull.semanticRange)
        val onlyRange = client(script(provider = mapOf("legend" to legend, "range" to true))).initialize()
        assertFalse(onlyRange.semanticFull); assertTrue(onlyRange.semanticRange); assertTrue(onlyRange.semanticTokens)
        val none = client(script(provider = null)).initialize()
        assertFalse(none.semanticTokens); assertNull(none.semanticLegend)
        val fullFalse = client(script(provider = mapOf("legend" to legend, "full" to false, "range" to false))).initialize()
        assertFalse(fullFalse.semanticTokens)
    }

    // ------------------------------------------------------------------ asking

    private val whole: (String, Map<String, Any?>?, Int) -> Any? = { m, _, _ ->
        if (m == "textDocument/semanticTokens/full") mapOf("resultId" to "1", "data" to listOf(0, 0, 3, 0, 0, 0, 4, 3, 1, 0)) else null
    }

    @Test
    fun theFirstAskIsForTheWholeFileAndComesWithTheLegend() {
        val server = script(whole)
        val c = client(server).also { it.initialize() }
        val r = c.semanticTokens("file:///a.kt")!!
        assertArrayEquals(intArrayOf(0, 0, 3, 0, 0, 0, 4, 3, 1, 0), r.data)
        assertEquals(listOf("class", "function"), r.legend.types)
        assertEquals(listOf("textDocument/semanticTokens/full"), server.methods("textDocument/semanticTokens"))
    }

    @Test
    fun theNextAskIsForWhatChangedAndTheListIsMadeUpFromIt() {
        val server = script(whole, { m, _, _ ->
            if (m == "textDocument/semanticTokens/full/delta") {
                // The id each ask goes on from is checked below, from what the server was sent.
                mapOf("resultId" to "2", "edits" to listOf(mapOf("start" to 5, "deleteCount" to 5, "data" to listOf(0, 8, 2, 0, 0))))
            } else null
        })
        val c = client(server).also { it.initialize() }
        c.semanticTokens("file:///a.kt")
        val r = c.semanticTokens("file:///a.kt")!!
        assertArrayEquals(intArrayOf(0, 0, 3, 0, 0, 0, 8, 2, 0, 0), r.data)
        assertEquals(
            listOf("textDocument/semanticTokens/full", "textDocument/semanticTokens/full/delta"),
            server.methods("textDocument/semanticTokens"),
        )
        // And the third ask goes on from the second answer's id.
        val ids = ArrayList<Any?>()
        c.semanticTokens("file:///a.kt")
        server.paramsOf("textDocument/semanticTokens/full/delta").forEach { ids.add(it!!["previousResultId"]) }
        assertEquals(listOf<Any?>("1", "2"), ids)
    }

    @Test
    fun aServerThatSendsTheWholeListAgainForChangesIsTakenAtItsWord() {
        val server = script(whole, { m, _, _ ->
            if (m == "textDocument/semanticTokens/full/delta") mapOf("resultId" to "2", "data" to listOf(0, 1, 1, 1, 0)) else null
        })
        val c = client(server).also { it.initialize() }
        c.semanticTokens("file:///a.kt")
        assertArrayEquals(intArrayOf(0, 1, 1, 1, 0), c.semanticTokens("file:///a.kt")!!.data)
    }

    @Test
    fun whenTheServerForgotTheLastAnswerTheWholeFileIsAskedForAgain() {
        val full = AtomicInteger()
        val server = script({ m, _, _ ->
            when (m) {
                "textDocument/semanticTokens/full" -> mapOf("resultId" to "r${full.incrementAndGet()}", "data" to listOf(0, 0, 1, 0, 0))
                "textDocument/semanticTokens/full/delta" -> Server.Fail()
                else -> null
            }
        })
        val c = client(server).also { it.initialize() }
        c.semanticTokens("file:///a.kt")
        val r = c.semanticTokens("file:///a.kt")!!
        assertArrayEquals(intArrayOf(0, 0, 1, 0, 0), r.data)
        assertEquals(
            listOf("textDocument/semanticTokens/full", "textDocument/semanticTokens/full/delta", "textDocument/semanticTokens/full"),
            server.methods("textDocument/semanticTokens"),
        )
    }

    @Test
    fun editsThatDoNotFitTheListAlsoMeanAskingForAllOfItAgain() {
        val server = script(whole, { m, _, _ ->
            if (m == "textDocument/semanticTokens/full/delta") mapOf("resultId" to "2", "edits" to listOf(mapOf("start" to 500, "deleteCount" to 5, "data" to listOf(1)))) else null
        })
        val c = client(server).also { it.initialize() }
        c.semanticTokens("file:///a.kt")
        val r = c.semanticTokens("file:///a.kt")!!
        assertEquals(10, r.data.size)
        assertEquals("textDocument/semanticTokens/full", server.methods("textDocument/semanticTokens").last())
    }

    @Test
    fun eachFileHasItsOwnLastAnswerAndAClosedFileIsForgotten() {
        val server = script(whole, { m, _, _ -> if (m == "textDocument/semanticTokens/full/delta") mapOf("resultId" to "2", "edits" to emptyList<Any>()) else null })
        val c = client(server).also { it.initialize() }
        c.semanticTokens("file:///a.kt")
        c.semanticTokens("file:///b.kt") // another file: asked for whole, not for changes
        assertEquals(2, server.methods("textDocument/semanticTokens").count { it.endsWith("/full") })
        c.close("file:///a.kt")
        c.semanticTokens("file:///a.kt") // closed and shown again: whole
        assertEquals(3, server.methods("textDocument/semanticTokens").count { it.endsWith("/full") })
        assertEquals(0, server.methods("textDocument/semanticTokens").count { it.endsWith("/delta") })
    }

    @Test
    fun aServerWithNothingForTheFileAnswersNullAndThatIsQuietNotAnError() {
        val server = script()
        val c = client(server).also { it.initialize() }
        assertNull(c.semanticTokens("file:///a.kt"))
    }

    @Test
    fun aClientIsNotAskedForWhatTheServerCannotDo() {
        val server = script(whole, provider = null)
        val c = client(server).also { it.initialize() }
        assertNull(c.semanticTokens("file:///a.kt"))
        assertNull(c.semanticTokensRange("file:///a.kt", 0, 0, 10, 0))
        assertTrue(server.methods("textDocument/semanticTokens").isEmpty())
    }

    @Test
    fun aRangeIsAskedForByItsPlaceAndNotRemembered() {
        val server = script({ m, _, _ ->
            if (m == "textDocument/semanticTokens/range") mapOf("data" to listOf(0, 2, 3, 1, 0)) else null
        })
        val c = client(server).also { it.initialize() }
        val r = c.semanticTokensRange("file:///a.kt", 10, 0, 40, 5)!!
        assertArrayEquals(intArrayOf(0, 2, 3, 1, 0), r.data)
        @Suppress("UNCHECKED_CAST")
        val range = server.paramsOf("textDocument/semanticTokens/range").single()!!["range"] as Map<String, Any?>
        assertEquals(mapOf("line" to 10L, "character" to 0L), range["start"])
        assertEquals(mapOf("line" to 40L, "character" to 5L), range["end"])
        // A whole-file ask afterwards does not try to go on from a range.
        assertTrue(server.methods("textDocument/semanticTokens").none { it.endsWith("/delta") })
    }

    @Test
    fun aFailedAskIsAnErrorTheCallerCanTellFromNothing() {
        val server = script({ m, _, _ -> if (m == "textDocument/semanticTokens/full") Server.Fail("busy") else null })
        val c = client(server).also { it.initialize() }
        try {
            c.semanticTokens("file:///a.kt")
            throw AssertionError("should have failed")
        } catch (e: LspException) {
            assertTrue(e.message!!.contains("busy"))
        }
    }

    // ------------------------------------------------------------------ the server says its answers are out of date

    @Test
    fun aRefreshMakesTheClientForgetTheLastAnswerAndTellWhoShowsIt() {
        val server = script(whole, { m, _, _ ->
            when (m) {
                "textDocument/semanticTokens/full/delta" -> mapOf("resultId" to "2", "edits" to emptyList<Any>())
                "test/refresh" -> null
                else -> null
            }
        })
        val c = client(server)
        val told = AtomicReference<String?>(null)
        val latch = CountDownLatch(1)
        c.onRefresh = { told.set(it); latch.countDown() }
        c.initialize()
        c.semanticTokens("file:///a.kt")
        // The server sends its refresh request while it answers this one.
        val connection = open.single()
        connection.request("test/refresh", null, 5_000)
        assertTrue("no refresh", latch.await(5, TimeUnit.SECONDS))
        assertEquals("semanticTokens", told.get())
        c.semanticTokens("file:///a.kt")
        // Asked for whole again, not for changes on top of an answer the server has called out of date.
        assertEquals(listOf("textDocument/semanticTokens/full", "textDocument/semanticTokens/full"), server.methods("textDocument/semanticTokens"))
        assertNotNull(c.capabilities)
    }

    @Test
    fun inlayAndLensRefreshesAreReportedByTheirKind() {
        val kinds = CopyOnWriteArrayList<String>()
        val server = script()
        val c = client(server)
        c.onRefresh = { kinds.add(it) }
        c.initialize()
        val connection = open.single()
        connection.onRequest("workspace/inlayHint/refresh", null).let { assertNull(it) }
        connection.onRequest("workspace/codeLens/refresh", null).let { assertNull(it) }
        assertEquals(listOf("inlayHint", "codeLens"), kinds.toList())
    }
}
