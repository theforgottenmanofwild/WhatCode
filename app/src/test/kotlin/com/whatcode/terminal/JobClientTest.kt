package com.whatcode.terminal

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JobClientTest {

    /** The server's end of a fake connection: it writes whole, unmasked frames, and reads what the app sent. */
    private class Wire {
        val fromServer = PipedOutputStream()
        private val toApp = PipedInputStream(fromServer, 1 shl 16)
        val sent = ByteArrayOutputStream()
        val ws = WebSocket(toApp, sent)

        private fun frame(op: Int, data: ByteArray) {
            fromServer.write(0x80 or op)
            fromServer.write(data.size) // every test frame is shorter than 126 bytes
            fromServer.write(data)
            fromServer.flush()
        }

        fun text(s: String) = frame(1, s.toByteArray())
        fun binary(b: ByteArray) = frame(2, b)
        fun end() = fromServer.close()
    }

    @Test
    fun theSpecIsWrittenWithEveryFieldTheServerWants() {
        val spec = JobSpec("lsp-1", "lsp", "gopls", "/work/p", listOf("/bin/gopls", "serve"), mapOf("HOME" to "/root"), "/work/p", 120)
        val json = com.whatcode.lsp.Json.parse(spec.toJson()) as Map<*, *>
        assertEquals("lsp-1", json["id"])
        assertEquals("lsp", json["kind"])
        assertEquals(listOf("/bin/gopls", "serve"), json["argv"])
        assertEquals(mapOf("HOME" to "/root"), json["env"])
        assertEquals("/work/p", json["cwd"])
        assertEquals(120L, json["leaseSeconds"])
    }

    @Test
    fun theServersMessagesAreRead() {
        val s = JobProtocol.message("""{"type":"started","id":"job:x","pid":42,"startTicks":777}""") as JobMessage.Started
        assertEquals(42, s.pid)
        assertEquals(777L, s.startTicks)
        assertEquals(137, (JobProtocol.message("""{"type":"exit","code":137}""") as JobMessage.Exit).code)
        assertEquals("nope", (JobProtocol.message("""{"type":"error","message":"nope"}""") as JobMessage.Failed).message)
        assertNull(JobProtocol.message("not json"))
        assertNull(JobProtocol.message("""{"type":"weird"}"""))
    }

    @Test
    fun theListOfProcessesIsReadAndRowsWithoutAnIdAreLeftOut() {
        val body = """{"processes":[
            {"id":"server","kind":"terminal-server","name":"Terminal server","pid":10,"startTicks":5,"startedAt":1000,"status":"running","rssKb":2048},
            {"id":"session:a","kind":"terminal","name":"Terminal a","belongsTo":"a","pid":11,"startTicks":6,"startedAt":2000,"status":"running","busy":true},
            {"kind":"job","name":"no id"}]}"""
        val rows = JobProtocol.rows(body)!!
        assertEquals(2, rows.size)
        assertEquals(2048L, rows[0].rssKb)
        assertTrue(rows[1].busy)
        assertEquals("a", rows[1].belongsTo)
        assertNull(JobProtocol.rows("""{"nope":1}"""))
    }

    @Test
    fun theTokenAndTheIdAreEncodedInPaths() {
        assertEquals("/job?token=a%2Bb%26c", JobProtocol.socketPath("a+b&c"))
        assertEquals("/jobs/stop?id=job%3Ax&force=1", JobProtocol.stopPath("job:x", true))
        assertEquals("/jobs/stop?id=job%3Ax", JobProtocol.stopPath("job:x", false))
        assertEquals("/jobs/log?id=job%3Ax&offset=5&max=100", JobProtocol.logPath("job:x", 5, 100))
    }

    @Test
    fun whatTheProgramWritesComesOutOfTheStreamAndTheEndIsTold() {
        val w = Wire()
        val pipe = JobPipe(w.ws)
        var exit: Int? = -1
        pipe.onExit = { code, _ -> exit = code }
        pipe.start()
        w.text("""{"type":"started","id":"job:x","pid":7,"startTicks":9}""")
        w.binary("Content-Length: 2\r\n\r\n{}".toByteArray())
        w.text("""{"type":"exit","code":0}""")
        w.end()
        val got = ByteArray(24)
        var n = 0
        while (n < got.size) {
            val r = pipe.input.read(got, n, got.size - n)
            if (r < 0) break
            n += r
        }
        assertEquals("Content-Length: 2\r\n\r\n{}", String(got, 0, n))
        assertEquals(-1, pipe.input.read())
        assertTrue(pipe.awaitEnd(2000))
        assertEquals(0, exit)
        assertEquals(7, pipe.started!!.pid)
    }

    @Test
    fun whatIsWrittenGoesToTheServerAsBinaryMessages() {
        val w = Wire()
        val pipe = JobPipe(w.ws)
        pipe.start()
        pipe.output.write("hi".toByteArray())
        val bytes = w.sent.toByteArray()
        assertEquals(0x82, bytes[0].toInt() and 0xFF) // a final binary frame
        assertEquals(0x80 or 2, bytes[1].toInt() and 0xFF) // masked, two bytes long
        pipe.close()
        w.end()
    }

    @Test
    fun aDroppedConnectionEndsTheProgramAndTheStream() {
        val w = Wire()
        val pipe = JobPipe(w.ws)
        var told = false
        pipe.onExit = { code, _ -> told = code == null }
        pipe.start()
        w.end()
        assertEquals(-1, pipe.input.read())
        assertTrue(pipe.awaitEnd(2000))
        assertTrue(told)
    }

    @Test
    fun aRefusedJobShowsTheServersWords() {
        val w = Wire()
        val pipe = JobPipe(w.ws)
        pipe.start()
        w.text("""{"type":"error","message":"the program is not an executable file with a full path"}""")
        w.end()
        assertTrue(pipe.awaitEnd(2000))
        assertEquals("the program is not an executable file with a full path", pipe.error)
    }

    @Test
    fun writingAfterCloseFails() {
        val w = Wire()
        val pipe = JobPipe(w.ws)
        pipe.start()
        pipe.close()
        var failed = false
        try {
            pipe.output.write(1)
        } catch (e: IOException) {
            failed = true
        }
        assertTrue(failed)
        w.end()
    }

    @Test
    fun noServerMeansANamedFailureAndNothingIsSent() {
        val client = JobClient({ null })
        var failed = false
        try {
            client.list()
        } catch (e: JobClient.NoServer) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun runStopListAndLogUseTheRightRequests() {
        val seen = ArrayList<String>()
        val client = JobClient({ Endpoint(1234, "tok") }, { port, method, path, token, body, _ ->
            seen += "$method $path $token ${body.length > 0}"
            when {
                path.startsWith("/jobs/run") -> LocalHttp.Response(200, """{"id":"job:i1","pid":5,"startTicks":1}""")
                path.startsWith("/jobs/stop") -> LocalHttp.Response(200, """{"found":true}""")
                path.startsWith("/jobs/log") -> LocalHttp.Response(200, "line\n")
                else -> LocalHttp.Response(200, """{"processes":[{"id":"server","kind":"terminal-server"}]}""")
            }
        })
        assertEquals("job:i1", client.run(JobSpec("i1", "install", "x", "", listOf("/bin/true"))))
        assertTrue(client.stop("job:i1", true))
        assertEquals("line\n", client.log("job:i1"))
        assertEquals(1, client.list().size)
        assertEquals("POST /jobs/run tok true", seen[0])
        assertEquals("POST /jobs/stop?id=job%3Ai1&force=1 tok false", seen[1])
        assertFalse(seen.any { it.contains("1234") })
    }

    @Test
    fun aLogThatIsNotThereGivesNull() {
        val client = JobClient({ Endpoint(1, "t") }, { _, _, _, _, _, _ -> LocalHttp.Response(404, "no log") })
        assertNull(client.log("job:gone"))
    }
}
