package com.whatcode.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class TerminalSessionTest {

    private val session = TerminalSession("a", "", { "" }, { null }, 100, object : TerminalSession.Listener {
        override fun screenChanged(session: TerminalSession) {}
        override fun stateChanged(session: TerminalSession) {}
        override fun titleChanged(session: TerminalSession) {}
        override fun bell(session: TerminalSession) {}
    })

    @Test
    fun aPartialReplayKeepsTheScreenAndAFullOneStartsAgain() {
        session.hello(ServerMessage.Hello(true, "full", 0, 0))
        val first = session.emulator
        session.hello(ServerMessage.Hello(false, "partial", 4, 9))
        assertSame(first, session.emulator)
        session.hello(ServerMessage.Hello(false, "full", 0, 9))
        assertNotSame(first, session.emulator)
        assertEquals(SessionState.CONNECTED, session.state)
        session.close()
        assertEquals(SessionState.CLOSED, session.state)
    }

    @Test
    fun inputGivenBeforeTheConnectionWaitsForIt() {
        val s = TerminalSession("b", "", { "" }, { null }, 100, object : TerminalSession.Listener {
            override fun screenChanged(session: TerminalSession) {}
            override fun stateChanged(session: TerminalSession) {}
            override fun titleChanged(session: TerminalSession) {}
            override fun bell(session: TerminalSession) {}
        })
        s.sendWhenConnected("ls\r".toByteArray())
        s.sendWhenConnected("pwd\r".toByteArray())
        assertEquals(2, s.queued())
        s.hello(ServerMessage.Hello(true, "full", 0, 0))
        assertEquals(0, s.queued())
        s.sendWhenConnected("echo\r".toByteArray())
        assertEquals(0, s.queued())
        s.close()
    }
}
