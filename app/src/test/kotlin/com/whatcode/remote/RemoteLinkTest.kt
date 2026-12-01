package com.whatcode.remote

import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.InputStream
import java.io.OutputStream

private class Memory : ValueStore {
    val m = HashMap<String, Any?>()
    override fun get(key: String): Any? = m[key]
    override fun put(key: String, value: Any?) { if (value == null) m.remove(key) else m[key] = value }
}

private class PlainLock : SecretLock {
    override fun lock(plain: ByteArray) = String(plain)
    override fun open(locked: String) = locked.toByteArray()
}

private class Dummy : RemoteClient {
    override var isConnected = false
    var closed = false
    override fun connect() { isConnected = true }
    override fun close() { closed = true; isConnected = false }
    override fun list(path: String) = emptyList<RemoteEntry>()
    override fun stat(path: String): RemoteEntry? = null
    override fun download(path: String, out: OutputStream, transfer: Transfer) {}
    override fun upload(path: String, input: InputStream, transfer: Transfer) {}
    override fun makeFolder(path: String) {}
    override fun rename(from: String, to: String) {}
    override fun deleteFile(path: String) {}
    override fun deleteFolder(path: String) {}
}

class RemoteLinkTest {
    private val store = RemoteStore(Memory(), Memory(), PlainLock())
    private val seen = mutableListOf<Credentials>()
    private val made = mutableListOf<Dummy>()
    private val link = RemoteLink(store) { _, c, _ -> seen.add(c); Dummy().also { made.add(it) } }
    private val ask = RemoteConnection("c1", "Box", RemoteConnection.Protocol.SFTP, "h", 22, "me", RemoteConnection.Auth.ASK_EACH_TIME)

    @Test fun sameConnectionSameSession() {
        assertSame(link.session(ask), link.session(ask))
    }

    @Test fun editedConnectionGetsANewSession() {
        val a = link.session(ask)
        assertNotSame(a, link.session(ask.copy(host = "other")))
    }

    @Test fun askingEachTimeNeedsAPasswordFirst() {
        val s = link.session(ask)
        try { s.run { it.list("/") }; throw AssertionError("should ask") } catch (e: RemoteException) {
            assertEquals(FailureKind.NEEDS_PASSWORD, e.failure.kind)
        }
        link.typePassword(ask, "pw")
        s.run { it.list("/") }
        assertEquals("pw", seen.last().password)
    }

    @Test fun forgetHangsUp() {
        link.typePassword(ask, "pw")
        link.session(ask).run { it.list("/") }
        assertTrue(link.isOpen("c1"))
        link.forget("c1")
        assertTrue(made.last().closed)
        assertFalse(link.isOpen("c1"))
    }
}
