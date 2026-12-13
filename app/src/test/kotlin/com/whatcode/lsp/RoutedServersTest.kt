package com.whatcode.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutedServersTest {
    private val log = mutableListOf<String>()
    private val phone = FakeServerSet("phone", log)
    private val server = FakeServerSet("server", log)
    private val made = mutableListOf<String>()
    private val routed = RoutedServers(phone) { id -> if (id == "none") null else server.also { made.add(id) } }

    private fun take(): List<String> = log.toList().also { log.clear() }

    @Test fun aFileOfThePhoneGoesToThePhone() {
        routed.fileShown("file:///a.kt", "Kotlin", "x")
        routed.changed("file:///a.kt", "y")
        assertEquals(listOf("phone shown file:///a.kt Kotlin x", "phone changed file:///a.kt y"), take())
        assertTrue(made.isEmpty())
    }

    @Test fun aFileOnAServerGoesToThatServerAndTheSetIsMadeOnce() {
        routed.fileShown("file:///srv/a.py", "Python", "x", "c1")
        routed.fileShown("file:///srv/a.py", "Python", "xy", "c1")
        routed.saved("file:///srv/a.py", "xy")
        routed.state("file:///srv/a.py")
        assertEquals(
            listOf(
                "phone closed file:///srv/a.py", "server shown file:///srv/a.py Python x",
                "server shown file:///srv/a.py Python xy", "server saved file:///srv/a.py xy", "server state file:///srv/a.py",
            ),
            take(),
        )
        assertEquals(listOf("c1"), made)
    }

    @Test fun questionsFollowTheFile() {
        routed.fileShown("file:///srv/a.py", "Python", "x", "c1")
        take()
        var told: String? = null
        routed.ask("file:///srv/a.py", null, { true }, false, { 1 }, { it.firstOrNull() }) { _, why -> told = why }
        routed.askProject("file:///srv/a.py", null, null, { true }, { 1 }, { it.firstOrNull() }) { _, _ -> }
        assertEquals("server", told)
        assertEquals(listOf("server ask file:///srv/a.py", "server askProject file:///srv/a.py null"), take())
    }

    @Test fun aFileShownOnThePhoneLeavesTheServer() {
        routed.fileShown("file:///x/a.py", "Python", "x", "c1")
        take()
        routed.fileShown("file:///x/a.py", "Python", "x", null)
        assertEquals(listOf("server closed file:///x/a.py", "phone shown file:///x/a.py Python x"), take())
        routed.busy("file:///x/a.py")
        assertEquals(listOf("phone busy file:///x/a.py"), take())
    }

    @Test fun aConnectionWithoutServersLeavesTheFileAlone() {
        routed.fileShown("file:///srv/a.py", "Python", "x", "none")
        assertTrue(take().isEmpty())
        assertFalse(routed.handles("Python", "none"))
        routed.changed("file:///srv/a.py", "y")
        assertEquals(listOf("phone changed file:///srv/a.py y"), take())
    }

    @Test fun handlesAsksTheSetOfTheFile() {
        server.handled = false
        assertTrue(routed.handles("Kotlin", null))
        assertFalse(routed.handles("Kotlin", "c1"))
        assertEquals(listOf("phone handles Kotlin", "server handles Kotlin"), take())
    }

    @Test fun closingAndRetainingReachBothAndForgetTheRoute() {
        routed.fileShown("file:///srv/a.py", "Python", "x", "c1")
        routed.fileShown("file:///srv/b.py", "Python", "x", "c1")
        take()
        routed.fileClosed("file:///srv/a.py")
        routed.retain(setOf("file:///x"))
        routed.changed("file:///srv/b.py", "z")
        assertEquals(
            listOf(
                "server closed file:///srv/a.py", "phone retain [file:///x]", "server retain [file:///x]",
                "phone changed file:///srv/b.py z",
            ),
            take(),
        )
    }

    @Test fun everySetIsTickedChangedAndShutDown() {
        routed.fileShown("file:///srv/a.py", "Python", "x", "c1")
        take()
        routed.tick()
        routed.settingsChanged()
        routed.shutdown()
        assertEquals(
            listOf("phone tick", "server tick", "phone settings", "server settings", "phone shutdown", "server shutdown"),
            take(),
        )
    }

    @Test fun theListenerAndTheEditHandlerReachSetsMadeLater() {
        val listener = object : LspManager.Listener {
            override fun diagnostics(uri: String, list: List<Diagnostic>) {}
            override fun stateChanged() {}
        }
        val edit: (Map<String, List<RangeEdit>>) -> Boolean = { true }
        routed.listener = listener
        routed.applyEdit = edit
        routed.fileShown("file:///srv/a.py", "Python", "x", "c1")
        assertSame(listener, phone.listener)
        assertSame(listener, server.listener)
        assertSame(edit, server.applyEdit)
        assertNull(FakeServerSet().listener)
    }
}
