package com.whatcode.lsp

import com.whatcode.settings.ValueStore
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A language server on the computer that answers like a small real one, and remembers what it was sent. */
private class FakeServer : Closeable {
    private val listener = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    val port: Int get() = listener.localPort
    val methods = CopyOnWriteArrayList<String>()
    val texts = CopyOnWriteArrayList<String>()
    @Volatile var configurationAsked = false
    private var socket: Socket? = null

    init {
        Thread {
            try {
                val s = listener.accept()
                socket = s
                val input = s.getInputStream()
                val output = s.getOutputStream()
                fun send(m: Map<String, Any?>) = synchronized(output) { output.write(Lsp.frame(Json.write(m))); output.flush() }
                fun reply(id: Any?, result: Any?) = send(mapOf("jsonrpc" to "2.0", "id" to id, "result" to result))
                while (true) {
                    val text = Lsp.readFrame(input) ?: break
                    @Suppress("UNCHECKED_CAST")
                    val m = Json.parse(text) as Map<String, Any?>
                    val method = m["method"] as? String
                    if (method == null) {
                        // The answer to a question this server asked.
                        if (m["id"] == 900L) configurationAsked = true
                        continue
                    }
                    val id = m["id"]
                    val params = m["params"] as? Map<String, Any?>
                    methods.add(method)
                    when (method) {
                        "initialize" -> {
                            send(mapOf("jsonrpc" to "2.0", "id" to 900, "method" to "workspace/configuration", "params" to mapOf("items" to listOf(1, 2))))
                            reply(id, mapOf(
                                "capabilities" to mapOf(
                                    "completionProvider" to mapOf("triggerCharacters" to listOf(".")),
                                    "hoverProvider" to true, "definitionProvider" to true, "documentFormattingProvider" to true, "renameProvider" to true,
                                ),
                                "serverInfo" to mapOf("name" to "fake"),
                            ))
                        }
                        "textDocument/didOpen", "textDocument/didChange" -> {
                            val doc = params!!["textDocument"] as Map<String, Any?>
                            val body = (doc["text"] ?: ((params["contentChanges"] as List<Map<String, Any?>>)[0]["text"])) as String
                            texts.add(body)
                            send(mapOf("jsonrpc" to "2.0", "method" to "textDocument/publishDiagnostics", "params" to mapOf(
                                "uri" to doc["uri"],
                                "diagnostics" to listOf(mapOf("range" to mapOf("start" to mapOf("line" to 0, "character" to 0), "end" to mapOf("line" to 0, "character" to body.length.coerceAtMost(3))), "severity" to 1, "message" to "bad ${body.length}")),
                            )))
                        }
                        "textDocument/completion" -> reply(id, mapOf("items" to listOf(mapOf("label" to "alpha"), mapOf("label" to "alps", "insertText" to "alps()"))))
                        "textDocument/hover" -> reply(id, mapOf("contents" to mapOf("kind" to "plaintext", "value" to "info")))
                        "textDocument/definition" -> reply(id, mapOf("uri" to "file:///x", "range" to mapOf("start" to mapOf("line" to 2, "character" to 1), "end" to mapOf("line" to 2, "character" to 4))))
                        "textDocument/formatting" -> reply(id, listOf(mapOf("range" to mapOf("start" to mapOf("line" to 0, "character" to 0), "end" to mapOf("line" to 0, "character" to 1)), "newText" to "X")))
                        "textDocument/rename" -> reply(id, mapOf("changes" to mapOf("file:///a" to listOf(mapOf("range" to mapOf("start" to mapOf("line" to 0, "character" to 0), "end" to mapOf("line" to 0, "character" to 1)), "newText" to params!!["newName"])))))
                        "shutdown" -> reply(id, null)
                        "exit" -> break
                        else -> if (id != null) send(mapOf("jsonrpc" to "2.0", "id" to id, "error" to mapOf("code" to -32601, "message" to "no $method")))
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { socket?.close() }
            }
        }.apply { isDaemon = true }.start()
    }

    fun waitFor(method: String, ms: Long = 5000): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (method in methods) return true
            Thread.sleep(20)
        }
        return false
    }

    override fun close() {
        runCatching { socket?.close() }
        runCatching { listener.close() }
    }
}

class LspManagerTest {

    private class MapStore : ValueStore {
        val map = HashMap<String, Any?>()
        override fun get(key: String): Any? = map[key]
        override fun put(key: String, value: Any?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    private val servers = ArrayList<Closeable>()
    private val managers = ArrayList<LspManager>()

    @After
    fun tearDown() {
        managers.forEach { it.shutdown() }
        servers.forEach { it.close() }
    }

    private fun setup(language: String = "Kotlin", withServer: Boolean = true): Triple<LspManager, FakeServer, LspSettings> {
        val server = FakeServer().also { servers.add(it) }
        val settings = LspSettings(MapStore())
        settings.setEnabled(language, true)
        settings.setAddress(language, "127.0.0.1:${if (withServer) server.port else 1}")
        val manager = LspManager({ settings }, { it.run() }).also { managers.add(it) }
        return Triple(manager, server, settings)
    }

    private fun <T> ask(m: LspManager, language: String, work: (LspClient) -> T): Pair<T?, String?> {
        val latch = CountDownLatch(1)
        var r: Pair<T?, String?> = null to null
        m.ask(language, work) { v, why ->
            r = v to why
            latch.countDown()
        }
        assertTrue("no answer", latch.await(10, TimeUnit.SECONDS))
        return r
    }

    @Test
    fun aShownFileIsOpenedOnTheServerAndItsProblemsComeBack() {
        val (m, server, _) = setup()
        val got = CountDownLatch(1)
        var seen: Pair<String, List<Diagnostic>>? = null
        m.listener = object : LspManager.Listener {
            override fun diagnostics(uri: String, list: List<Diagnostic>) {
                seen = uri to list
                got.countDown()
            }
            override fun stateChanged() {}
        }
        m.fileShown("file:///a.kt", "Kotlin", "fun main() {}")
        assertTrue("no diagnostics", got.await(10, TimeUnit.SECONDS))
        assertEquals("file:///a.kt", seen!!.first)
        assertEquals("bad 13", seen!!.second[0].message)
        assertEquals(listOf("initialize", "initialized"), server.methods.take(2).filter { it != "textDocument/didOpen" })
        assertTrue(server.waitFor("textDocument/didOpen"))
        assertEquals(LspManager.Phase.READY, m.state("Kotlin").phase)
        assertTrue(m.state("Kotlin").message!!.startsWith("fake: diagnostics, suggestions"))
    }

    @Test
    fun changesAndSavesAreSentWholeAndInOrder() {
        val (m, server, _) = setup()
        m.fileShown("file:///a.kt", "Kotlin", "one")
        assertTrue(server.waitFor("textDocument/didOpen"))
        m.changed("file:///a.kt", "two")
        m.changed("file:///a.kt", "three")
        m.saved("file:///a.kt", "three")
        assertTrue(server.waitFor("textDocument/didSave"))
        assertEquals(listOf("one", "two", "three"), server.texts.toList())
    }

    @Test
    fun theFiveQuestionsAreAnsweredAfterWhatWasSentBefore() {
        val (m, server, _) = setup()
        m.fileShown("file:///a.kt", "Kotlin", "abc")
        m.changed("file:///a.kt", "abcd")
        val c = ask(m, "Kotlin") { it.completion("file:///a.kt", 0, 4) }
        assertEquals(listOf("alpha", "alps()"), c.first!!.map { it.insert })
        assertTrue("didChange must come before the question", server.methods.indexOf("textDocument/didChange") < server.methods.indexOf("textDocument/completion"))
        assertEquals("info", ask(m, "Kotlin") { it.hover("file:///a.kt", 0, 1) }.first)
        assertEquals(2, ask(m, "Kotlin") { it.definition("file:///a.kt", 0, 1) }.first!![0].line)
        assertEquals("X", ask(m, "Kotlin") { it.formatting("file:///a.kt", 4, true) }.first!![0].newText)
        assertEquals("renamed", ask(m, "Kotlin") { it.rename("file:///a.kt", 0, 0, "renamed") }.first!!["file:///a"]!![0].newText)
        assertTrue(m.state("Kotlin").capabilities!!.rename)
    }

    @Test
    fun aServerThatIsNotThereIsReportedAndRetriedLater() {
        val (m, _, _) = setup(withServer = false)
        m.fileShown("file:///a.kt", "Kotlin", "x")
        var phase = LspManager.Phase.CONNECTING
        val end = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < end && phase == LspManager.Phase.CONNECTING) {
            Thread.sleep(50)
            phase = m.state("Kotlin").phase
        }
        assertEquals(LspManager.Phase.FAILED, phase)
        assertTrue(m.state("Kotlin").message!!.contains("127.0.0.1:1"))
        val (value, why) = ask(m, "Kotlin") { it.hover("file:///a.kt", 0, 0) }
        assertNull(value)
        assertTrue(why!!.startsWith("Not connected to 127.0.0.1:1"))
    }

    @Test
    fun aLanguageThatIsOffIsNeverConnected() {
        val (m, server, settings) = setup()
        settings.setEnabled("Kotlin", false)
        m.fileShown("file:///a.kt", "Kotlin", "x")
        assertEquals(LspManager.Phase.OFF, m.state("Kotlin").phase)
        val (value, why) = ask(m, "Kotlin") { it.hover("file:///a.kt", 0, 0) }
        assertNull(value)
        assertNotNull(why)
        Thread.sleep(200)
        assertTrue(server.methods.isEmpty())
    }

    @Test
    fun closingTheLastFileSaysGoodbyeToTheServer() {
        val (m, server, _) = setup()
        m.fileShown("file:///a.kt", "Kotlin", "x")
        assertTrue(server.waitFor("textDocument/didOpen"))
        m.fileClosed("file:///a.kt")
        assertTrue(server.waitFor("textDocument/didClose"))
        assertTrue(server.waitFor("shutdown"))
    }

    @Test
    fun theTestButtonShowsWhatTheServerOffersAndDisconnects() {
        val server = FakeServer().also { servers.add(it) }
        val m = LspManager({ LspSettings(MapStore()) }, { it.run() }).also { managers.add(it) }
        val latch = CountDownLatch(1)
        var summary: String? = null
        m.probe(LspSettings.Address("127.0.0.1", server.port)) { s, _ ->
            summary = s
            latch.countDown()
        }
        assertTrue(latch.await(10, TimeUnit.SECONDS))
        assertEquals("fake: diagnostics, suggestions, information, go to definition, formatting, renaming", summary)
        assertTrue(server.waitFor("exit") || server.waitFor("shutdown"))
    }

    @Test
    fun theServerIsAnsweredWhenItAsksForConfiguration() {
        val (m, server, _) = setup()
        m.fileShown("file:///a.kt", "Kotlin", "x")
        assertTrue(server.waitFor("textDocument/didOpen"))
        assertEquals(LspManager.Phase.READY, m.state("Kotlin").phase)
        val end = System.currentTimeMillis() + 5000
        while (!server.configurationAsked && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue("the answer to workspace/configuration never came", server.configurationAsked)
    }

    private fun waitUntil(ms: Long = 5000, condition: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (condition()) return true
            Thread.sleep(20)
        }
        return condition()
    }

    @Test
    fun filesThatAreNoLongerOpenAreClosedAndTheLastOneEndsTheConnection() {
        val (m, server, _) = setup()
        m.fileShown("file:///a.kt", "Kotlin", "a")
        m.fileShown("file:///b.kt", "Kotlin", "b")
        assertTrue(waitUntil { server.methods.count { it == "textDocument/didOpen" } == 2 })
        m.retain(setOf("file:///a.kt", "file:///elsewhere.txt"))
        assertTrue(server.waitFor("textDocument/didClose"))
        assertEquals(1, server.methods.count { it == "textDocument/didClose" })
        assertFalse("a file is still open", "shutdown" in server.methods)
        m.retain(emptySet())
        assertTrue(server.waitFor("shutdown"))
    }

    @Test
    fun aKnownFileShownWithOtherTextIsSentAgainAndWithTheSameTextIsNot() {
        val (m, server, _) = setup()
        m.fileShown("file:///a.kt", "Kotlin", "one")
        assertTrue(server.waitFor("textDocument/didOpen"))
        m.fileShown("file:///a.kt", "Kotlin", "one")
        m.fileShown("file:///a.kt", "Kotlin", "two")
        assertTrue(waitUntil { server.texts.size >= 2 })
        Thread.sleep(150)
        assertEquals(listOf("one", "two"), server.texts.toList())
        assertEquals(1, server.methods.count { it == "textDocument/didOpen" })
    }

    @Test
    fun aFileOfALanguageThatIsSwitchedOffIsTakenOffItsServer() {
        val (m, server, settings) = setup()
        m.fileShown("file:///a.kt", "Kotlin", "x")
        assertTrue(server.waitFor("textDocument/didOpen"))
        settings.setEnabled("Kotlin", false)
        m.fileShown("file:///a.kt", "Kotlin", "x")
        assertTrue(server.waitFor("textDocument/didClose"))
        assertTrue(server.waitFor("shutdown"))
    }
}
