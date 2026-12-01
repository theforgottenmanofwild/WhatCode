package com.whatcode.lsp

import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LspConnectionTest {

    /** A server on the other end of two pipes: answers every request with its method name, and echoes nothing else. */
    private class Pipes {
        val toServer = PipedOutputStream()
        val serverIn = PipedInputStream(toServer, 1 shl 16)
        val fromServer = PipedOutputStream()
        val clientIn = PipedInputStream(fromServer, 1 shl 16)
        val closedByClient = CountDownLatch(1)

        fun serve() {
            Thread {
                try {
                    while (true) {
                        val text = Lsp.readFrame(serverIn) ?: break
                        @Suppress("UNCHECKED_CAST")
                        val m = Json.parse(text) as Map<String, Any?>
                        val id = m["id"] ?: continue
                        fromServer.write(Lsp.frame(Json.write(mapOf("jsonrpc" to "2.0", "id" to id, "result" to m["method"]))))
                        fromServer.flush()
                    }
                } catch (_: Exception) {
                }
            }.apply { isDaemon = true }.start()
        }
    }

    @Test
    fun aRequestIsAnsweredOverPlainStreams() {
        val p = Pipes().also { it.serve() }
        val c = LspConnection.overStreams(p.clientIn, p.toServer) { p.closedByClient.countDown() }
        assertEquals("textDocument/hover", c.request("textDocument/hover", null, 3_000))
        assertTrue(c.alive)
        c.close()
        assertTrue(p.closedByClient.await(2, TimeUnit.SECONDS))
    }

    @Test
    fun theEndOfTheServerSideIsReportedAndFailsWaitingRequests() {
        val p = Pipes()
        val reason = AtomicReference<String?>("unset")
        val closed = CountDownLatch(1)
        val c = LspConnection.overStreams(p.clientIn, p.toServer) { }
        c.onClosed = { why -> reason.set(why); closed.countDown() }
        p.fromServer.close()
        assertTrue(closed.await(2, TimeUnit.SECONDS))
        assertEquals("The server closed the connection.", reason.get())
        assertFalse(c.alive)
        try {
            c.request("x", null, 500)
            throw AssertionError("should have failed")
        } catch (_: LspException) {
        }
    }

    @Test
    fun closingOnPurposeReportsNoReason() {
        val p = Pipes().also { it.serve() }
        val reason = AtomicReference<String?>("unset")
        val closed = CountDownLatch(1)
        val c = LspConnection.overStreams(p.clientIn, p.toServer) { p.fromServer.close() }
        c.onClosed = { why -> reason.set(why); closed.countDown() }
        c.close()
        assertTrue(closed.await(2, TimeUnit.SECONDS))
        assertNull(reason.get())
    }
}
