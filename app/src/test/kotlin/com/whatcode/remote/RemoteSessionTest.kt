package com.whatcode.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.io.OutputStream

private class DroppingClient(private val log: MutableList<String>) : RemoteClient {
    override var isConnected = false
    var drops = false

    override fun connect() {
        isConnected = true
        log.add("connect")
    }

    override fun close() {
        isConnected = false
    }

    override fun list(path: String): List<RemoteEntry> {
        if (drops) throw RemoteException(FailureKind.DROPPED, "lost")
        return emptyList()
    }

    override fun stat(path: String): RemoteEntry? = null
    override fun download(path: String, out: OutputStream, transfer: Transfer) {}
    override fun upload(path: String, input: InputStream, transfer: Transfer) {}
    override fun makeFolder(path: String) {}
    override fun rename(from: String, to: String) {}
    override fun deleteFile(path: String) {}
    override fun deleteFolder(path: String) {}
}

class RemoteSessionTest {
    private val log = mutableListOf<String>()
    private val made = mutableListOf<DroppingClient>()
    private val session = RemoteSession { DroppingClient(log).also { made.add(it) } }

    @Test
    fun aDroppedConnectionIsMadeAgainForAJobThatCanRepeat() {
        session.run { it.list("/") }
        made[0].drops = true
        session.run(retry = true) { it.list("/") }
        assertEquals(listOf("connect", "connect"), log)
    }

    @Test
    fun otherJobsAreNotRepeatedButTheNextOneConnectsAgain() {
        session.run { it.list("/") }
        made[0].drops = true
        assertTrue(runCatching { session.run { it.list("/") } }.isFailure)
        session.run { it.list("/") }
        assertEquals(2, made.size)
    }

    @Test
    fun changesAreNoticed() {
        val opened = RemoteEntry("a", "/a", false, 3, 1000)
        assertTrue(!RemoteJobs.changedSince(opened, opened.copy()))
        assertTrue(RemoteJobs.changedSince(opened, null))
        assertTrue(RemoteJobs.changedSince(opened, opened.copy(size = 4)))
        assertTrue(RemoteJobs.changedSince(opened, opened.copy(modified = 2000)))
    }
}
