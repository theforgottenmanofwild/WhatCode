package com.whatcode.terminal

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.Socket
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionProtocolTest {

    @Test
    fun theAddressCarriesTheSessionAndEscapesTheFolder() {
        assertEquals("/ws?token=t&session=a&cols=80&rows=24", SessionProtocol.path("t", "a", 80, 24, "", "", null))
        assertEquals(
            "/ws?token=t&session=a&cols=1&rows=2&cwd=%2Fa+b%26c&shell=%2Fbin%2Fsh&offset=9",
            SessionProtocol.path("t", "a", 1, 2, "/a b&c", "/bin/sh", 9),
        )
    }

    @Test
    fun controlMessages() {
        assertEquals("""{"type":"resize","cols":10,"rows":4}""", SessionProtocol.resize(10, 4))
        assertEquals("""{"keepSeconds":5}""", SessionProtocol.keep(5))
    }

    @Test
    fun serverMessagesAreRead() {
        assertEquals(
            ServerMessage.Hello(false, "partial", 5, 12),
            SessionProtocol.parse("""{"type":"hello","session":"a","created":false,"replay":"partial","offset":5,"total":12}"""),
        )
        assertEquals(ServerMessage.Exit(2), SessionProtocol.parse("""{"type":"exit","code":2}"""))
        assertEquals(ServerMessage.Failed("no"), SessionProtocol.parse("""{"type":"error","message":"no"}"""))
        assertEquals(ServerMessage.Pong, SessionProtocol.parse("""{"type":"pong"}"""))
        assertNull(SessionProtocol.parse("nonsense"))
        assertEquals(
            SessionProtocol.Status("1", 2),
            SessionProtocol.status("""{"keepSeconds":0,"sessions":2,"uptimeSeconds":1,"version":"1"}""" + "\n"),
        )
    }

    @Test
    fun theWaitDoublesUpToALimit() {
        val b = Backoff(500, 3000)
        assertEquals(listOf(500L, 1000L, 2000L, 3000L, 3000L), List(5) { b.delay() })
        b.reset()
        assertEquals(500L, b.delay())
    }

    @Test
    fun framesGoOutMaskedAndComeBackWhole() {
        val sent = ByteArrayOutputStream()
        val payload = ByteArray(70_000) { it.toByte() }
        WebSocket(ByteArrayInputStream(ByteArray(0)), sent, null as Socket?).sendBinary(payload)
        val bytes = sent.toByteArray()
        assertEquals(0x82, bytes[0].toInt() and 0xFF)
        assertEquals(0xFF, bytes[1].toInt() and 0xFF)
        val back = WebSocket(ByteArrayInputStream(bytes), ByteArrayOutputStream()).read()!!
        assertArrayEquals(payload, back.data)
    }

    @Test
    fun fragmentsJoinAndPingsAreAnswered() {
        val input = byteArrayOf(0x01, 1, 'a'.code.toByte(), 0x89.toByte(), 0, 0x80.toByte(), 1, 'b'.code.toByte(), 0x88.toByte(), 0)
        val out = ByteArrayOutputStream()
        val socket = WebSocket(ByteArrayInputStream(input), out)
        val message = socket.read()!!
        assertEquals("ab", message.data.toString(Charsets.UTF_8))
        assertEquals(false, message.binary)
        assertEquals(0x8A, out.toByteArray()[0].toInt() and 0xFF)
        assertNull(socket.read())
    }

    @Test
    fun anHttpAnswerIsSplit() {
        val r = LocalHttp.parse("HTTP/1.1 200 OK\r\nA: b\r\n\r\nbody")
        assertEquals(200, r.status)
        assertEquals("body", r.body)
    }

    @Test
    fun foldersForNewTabs() {
        val choice = com.whatcode.settings.TerminalSettings.NewTab.values()
        assertEquals("/c", TerminalFolders.pick(choice[0], "/c", "/p"))
        assertEquals("/p", TerminalFolders.pick(choice[1], "/c", "/p"))
        assertEquals("/c", TerminalFolders.pick(choice[1], "/c", null))
        assertEquals("", TerminalFolders.pick(choice[2], "/c", "/p"))
        assertEquals("/storage/emulated/0/a/b", TerminalFolders.fromDocumentId("primary:a/b"))
        assertEquals("/storage/1A2B-3C4D", TerminalFolders.fromDocumentId("1A2B-3C4D:"))
        assertNull(TerminalFolders.fromDocumentId("msf:12"))
    }

    @Test
    fun thePanelStaysWithinItsLimits() {
        assertEquals(40, PanelSize.percent(400, 1000))
        assertEquals(80, PanelSize.percent(999, 1000))
        assertEquals(15, PanelSize.percent(0, 1000))
        assertEquals(500, PanelSize.height(50, 1000))
    }
}
