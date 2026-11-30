package com.whatcode.remote

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** A very small FTP server that keeps its files in memory. */
private class FakeFtp : AutoCloseable {
    val files = linkedMapOf<String, ByteArray>()
    private val control = ServerSocket(0)
    val port = control.localPort

    init {
        thread(isDaemon = true) {
            while (!control.isClosed) {
                val socket = try { control.accept() } catch (_: Exception) { break }
                thread(isDaemon = true) { try { serve(socket) } catch (_: Exception) {} }
            }
        }
    }

    private fun serve(socket: Socket) = socket.use { s ->
        val input = s.getInputStream().bufferedReader()
        val output = s.getOutputStream()
        fun say(line: String) = output.write("$line\r\n".toByteArray()).also { output.flush() }
        var data: ServerSocket? = null
        var from = ""
        fun transfer(block: (Socket) -> Unit) {
            say("150 go")
            data!!.accept().use(block)
            data!!.close()
            say("226 done")
        }
        say("220 hello")
        while (true) {
            val line = input.readLine() ?: return
            val command = line.substringBefore(' ').uppercase()
            val arg = line.substringAfter(' ', "")
            when (command) {
                "USER" -> say("331 password")
                "PASS" -> if (arg == "secret") say("230 in") else say("530 no")
                "TYPE", "OPTS" -> say("200 ok")
                "FEAT" -> say("502 no")
                "SYST" -> say("215 UNIX Type: L8")
                "CWD" -> if (arg == "/") say("250 ok") else say("550 No such directory")
                "PASV" -> {
                    data = ServerSocket(0)
                    val p = data!!.localPort
                    say("227 Entering Passive Mode (127,0,0,1,${p / 256},${p % 256})")
                }
                "LIST" -> transfer { d ->
                    for ((name, bytes) in files) {
                        d.getOutputStream().write("-rw-r--r-- 1 u g ${bytes.size} Jan 01 2020 ${name.drop(1)}\r\n".toByteArray())
                    }
                }
                "RETR" -> files[arg]?.let { bytes -> transfer { it.getOutputStream().write(bytes) } } ?: say("550 No such file")
                "STOR" -> transfer { files[arg] = it.getInputStream().readBytes() }
                "RNFR" -> if (arg in files) say("350 next").also { from = arg } else say("550 No such file")
                // Like some real servers, this one does not rename over a file.
                "RNTO" -> if (arg in files) say("553 exists") else say("250 ok").also { files[arg] = files.remove(from)!! }
                "DELE" -> if (files.remove(arg) != null) say("250 ok") else say("550 No such file")
                "QUIT" -> return say("221 bye")
                else -> say("502 no")
            }
        }
    }

    override fun close() = control.close()
}

class FtpRemoteClientTest {
    private val server = FakeFtp()

    @After
    fun stop() = server.close()

    private fun client(password: String = "secret") = FtpRemoteClient(
        RemoteConnection("1", "f", RemoteConnection.Protocol.FTP, "127.0.0.1", server.port, "me"),
        Credentials(password), null,
    )

    private fun failure(job: () -> Unit): FailureKind {
        try {
            job()
        } catch (e: RemoteException) {
            return e.failure.kind
        }
        fail("It worked")
        return FailureKind.FAILED
    }

    @Test
    fun aWrongPasswordIsSaidPlainly() {
        assertEquals(FailureKind.WRONG_LOGIN, failure { client("no").connect() })
    }

    @Test
    fun filesAreListedSavedRenamedAndDeleted() {
        client().use { c ->
            c.connect()
            c.upload("/a.txt", ByteArrayInputStream("one".toByteArray()))
            c.upload("/a.txt", ByteArrayInputStream("second".toByteArray()))
            assertEquals(setOf("/a.txt"), server.files.keys)
            val out = ByteArrayOutputStream()
            c.download("/a.txt", out)
            assertEquals("second", out.toString("UTF-8"))
            assertEquals(6L, c.stat("/a.txt")!!.size)
            c.rename("/a.txt", "/b.txt")
            assertEquals(listOf("b.txt"), c.list("/").map { it.name })
            assertEquals(FailureKind.MISSING, failure { c.list("/none") })
            c.deleteFile("/b.txt")
            assertTrue(server.files.isEmpty())
            assertTrue(c.isConnected)
        }
    }

    @Test
    fun aCancelledSaveLeavesTheOldFile() {
        server.files["/a"] = "old".toByteArray()
        client().use { c ->
            c.connect()
            val stop = object : Transfer {
                override val cancelled get() = true
            }
            assertEquals(FailureKind.CANCELLED, failure { c.upload("/a", ByteArrayInputStream(ByteArray(10)), stop) })
            assertEquals("old", String(server.files["/a"]!!))
        }
    }
}
