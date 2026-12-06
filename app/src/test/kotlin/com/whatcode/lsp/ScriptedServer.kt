package com.whatcode.lsp

import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A language server on the other end of two pipes, for tests of the client's side of the protocol. It remembers every
 * request it was sent and answers each by [answer], which is given the method, its parameters and how many times that
 * method was asked before. An answer that is a [Fail] is sent as an error; null is sent as a null result.
 */
internal class ScriptedServer(private val answer: (method: String, params: Map<String, Any?>?, nth: Int) -> Any?) {
    private val toServer = PipedOutputStream()
    private val serverIn = PipedInputStream(toServer, 1 shl 20)
    private val fromServer = PipedOutputStream()
    private val clientIn = PipedInputStream(fromServer, 1 shl 20)
    val requests = CopyOnWriteArrayList<Pair<String, Map<String, Any?>?>>()
    private val counts = HashMap<String, Int>()

    /** What an answer may be to say that the request failed. */
    class Fail(val message: String = "refused")

    private fun send(m: Map<String, Any?>) = synchronized(fromServer) {
        fromServer.write(Lsp.frame(Json.write(m)))
        fromServer.flush()
    }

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
                    val n = synchronized(counts) { (counts[method] ?: 0).also { counts[method] = it + 1 } }
                    val result = answer(method, params, n)
                    if (result is Fail) send(mapOf("jsonrpc" to "2.0", "id" to id, "error" to mapOf("code" to -32001, "message" to result.message)))
                    else send(mapOf("jsonrpc" to "2.0", "id" to id, "result" to result))
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true }.start()
    }

    /** The client's end of the pipes. */
    fun connect(): LspConnection = LspConnection.overStreams(clientIn, toServer) { }

    /** The methods that were sent to the server and begin with [prefix], in order. */
    fun methods(prefix: String) = requests.map { it.first }.filter { it.startsWith(prefix) }

    /** The parameters of every request of [method], in order. */
    fun paramsOf(method: String) = requests.filter { it.first == method }.map { it.second }

    companion object {
        /** A server that answers the handshake with [capabilities] and everything else by [rest]. */
        fun withCapabilities(capabilities: Map<String, Any?>, rest: (String, Map<String, Any?>?, Int) -> Any? = { _, _, _ -> null }) =
            ScriptedServer { method, params, nth ->
                when (method) {
                    "initialize" -> mapOf("capabilities" to capabilities, "serverInfo" to mapOf("name" to "scripted"))
                    "shutdown" -> null
                    else -> rest(method, params, nth)
                }
            }
    }
}
