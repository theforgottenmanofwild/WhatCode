package com.whatcode.debug

import com.whatcode.lsp.Json
import com.whatcode.lsp.Lsp
import java.io.Closeable
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Test

class DapSessionTest {

    /** The adapter's end of a connection: what the session sent, and a way to answer. */
    private class Fake {
        private val toApp = PipedOutputStream()
        private val fromApp = PipedInputStream(1 shl 16)
        val connection = DapConnection(PipedInputStream(toApp, 1 shl 16), PipedOutputStream(fromApp), Closeable { toApp.close() })
        val sent = LinkedBlockingQueue<Map<*, *>>()

        init {
            Thread {
                runCatching {
                    while (true) sent.put(Json.parse(Lsp.readFrame(fromApp) ?: break) as Map<*, *>)
                }
            }.apply { isDaemon = true }.start()
        }

        fun next(command: String): Map<*, *> {
            val m = sent.poll(5, TimeUnit.SECONDS) ?: error("nothing sent, expected $command")
            assertEquals(command, m["command"])
            return m
        }

        private fun write(message: Map<String, Any?>) {
            toApp.write(Lsp.frame(Json.write(message)))
            toApp.flush()
        }

        fun answer(to: Map<*, *>, body: Map<String, Any?> = emptyMap(), ok: Boolean = true) =
            write(mapOf("type" to "response", "request_seq" to to["seq"], "success" to ok, "body" to body, "message" to "no"))

        fun event(name: String, body: Map<String, Any?> = emptyMap()) = write(mapOf("type" to "event", "event" to name, "body" to body))

        fun request(command: String, arguments: Map<String, Any?>) =
            write(mapOf("type" to "request", "seq" to 90, "command" to command, "arguments" to arguments))
    }

    private val changes = LinkedBlockingQueue<Unit>()
    private val output = StringBuilder()
    private val listener = object : DapSession.Listener {
        override fun changed() {
            changes.put(Unit)
        }

        override fun output(text: String) {
            synchronized(output) { output.append(text) }
        }
    }

    private fun await(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 5000
        while (!what()) {
            check(System.currentTimeMillis() < end) { "it did not happen" }
            changes.poll(20, TimeUnit.MILLISECONDS)
        }
    }

    private fun session(vararg fakes: Fake): DapSession {
        var next = 0
        return DapSession({ fakes[next++].connection }, mapOf("program" to "/p/a.py"), { mapOf("/p/a.py" to listOf(3)) }, listener)
    }

    private fun begin(session: DapSession, fake: Fake) {
        session.start()
        fake.answer(fake.next("initialize"))
        fake.next("launch")
        setUp(fake)
    }

    private fun setUp(fake: Fake) {
        fake.event("initialized")
        val set = fake.next("setBreakpoints")["arguments"] as Map<*, *>
        assertEquals("/p/a.py", (set["source"] as Map<*, *>)["path"])
        fake.next("setExceptionBreakpoints")
        fake.next("configurationDone")
    }

    private fun stop(fake: Fake) {
        fake.event("stopped", mapOf("threadId" to 0, "reason" to "breakpoint"))
        val frame = mapOf("id" to 7, "name" to "f", "line" to 3, "source" to mapOf("path" to "/p/a.py"))
        fake.answer(fake.next("stackTrace"), mapOf("stackFrames" to listOf(frame)))
    }

    @Test
    fun stopsAtABreakpointStepsAndEnds() {
        val fake = Fake()
        val session = session(fake)
        begin(session, fake)
        stop(fake)
        await { session.frame != null }
        assertEquals(DapSession.Status.STOPPED, session.status)
        assertEquals(DapFrame(7, "f", "/p/a.py", 3), session.frame)

        val watched = LinkedBlockingQueue<DapVariable>()
        session.evaluate("a*10") { watched.put(it) }
        fake.answer(fake.next("evaluate"), mapOf("result" to "20", "type" to "int"))
        assertEquals("20", watched.poll(5, TimeUnit.SECONDS)!!.value)

        session.stepOver()
        fake.next("next")
        assertEquals(DapSession.Status.RUNNING, session.status)
        fake.event("output", mapOf("category" to "stdout", "output" to "3\n"))
        fake.event("output", mapOf("category" to "telemetry", "output" to "secret"))
        fake.event("terminated")
        await { session.status == DapSession.Status.ENDED }
        assertEquals("3\n", output.toString())
    }

    @Test
    fun aFurtherConnectionIsOpenedWhenTheAdapterAsks() {
        val root = Fake()
        val child = Fake()
        val session = session(root, child)
        begin(session, root)
        root.request("startDebugging", mapOf("request" to "launch", "configuration" to mapOf("__pendingTargetId" to "x")))
        child.answer(child.next("initialize"))
        assertEquals("x", (child.next("launch")["arguments"] as Map<*, *>)["__pendingTargetId"])
        assertEquals(true, root.sent.poll(5, TimeUnit.SECONDS)!!["success"])
        setUp(child)
        stop(child)
        await { session.frame != null }
        session.resume()
        child.next("continue")
        child.event("terminated")
        root.event("terminated")
        await { session.status == DapSession.Status.ENDED }
    }

    @Test
    fun aRefusedLaunchEndsWithTheReason() {
        val fake = Fake()
        val session = session(fake)
        session.start()
        fake.answer(fake.next("initialize"))
        fake.answer(fake.next("launch"), ok = false)
        await { session.status == DapSession.Status.ENDED }
        assertEquals("no", session.failure)
    }
}
