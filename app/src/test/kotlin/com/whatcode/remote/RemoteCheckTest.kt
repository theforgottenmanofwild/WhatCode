package com.whatcode.remote

import com.whatcode.settings.ValueStore
import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteCheckTest {

    private class Memory : ValueStore {
        val values = HashMap<String, Any?>()
        override fun get(key: String): Any? = values[key]
        override fun put(key: String, value: Any?) { if (value == null) values.remove(key) else values[key] = value }
    }

    private object PlainLock : SecretLock {
        override fun lock(plain: ByteArray) = String(plain)
        override fun open(locked: String) = locked.toByteArray()
    }

    /** A client that does what [onConnect] says and lists [items]. */
    private class Fake(val items: List<RemoteEntry> = emptyList(), val onConnect: () -> Unit = {}) : RemoteClient {
        var closed = false
        var listed: String? = null
        override fun connect() = onConnect()
        override val isConnected = true
        override fun list(path: String): List<RemoteEntry> { listed = path; return items }
        override fun stat(path: String): RemoteEntry? = null
        override fun download(path: String, out: OutputStream, transfer: Transfer) {}
        override fun upload(path: String, input: InputStream, transfer: Transfer) {}
        override fun makeFolder(path: String) {}
        override fun rename(from: String, to: String) {}
        override fun deleteFile(path: String) {}
        override fun deleteFolder(path: String) {}
        override fun close() { closed = true }
    }

    private fun entry(name: String, folder: Boolean) = RemoteEntry(name, "/$name", folder, 0, 0)

    private val sftp = RemoteConnection("a", "Box", RemoteConnection.Protocol.SFTP, "example.org", 22, "me", startFolder = "/home/me")

    private fun check(fake: Fake, saved: String? = "secret"): Pair<RemoteCheck, RemoteStore> {
        val store = RemoteStore(Memory(), Memory(), PlainLock)
        store.save(sftp)
        if (saved != null) store.setPassword("a", saved)
        return RemoteCheck(store) { _, _, _ -> fake } to store
    }

    @Test
    fun aWorkingConnectionSaysWhatIsInTheStartFolder() {
        val fake = Fake(listOf(entry("src", true), entry("a.txt", false), entry("b.txt", false)))
        val result = check(fake).first.run(sftp) as CheckResult.Connected
        assertEquals("Connected. /home/me has 1 folder and 2 files.", result.summary)
        assertEquals("/home/me", fake.listed)
        assertTrue(fake.closed)
    }

    @Test
    fun aNewServerAsksForTrustAndIsStillHungUpOn() {
        val identity = ServerIdentity("SHA256:abc", "ssh-ed25519 256 SHA256:abc")
        val fake = Fake(onConnect = { throw UntrustedServer(identity, FailureKind.HOST_KEY_REFUSED) })
        val result = check(fake).first.run(sftp) as CheckResult.NeedsTrust
        assertEquals("SHA256:abc", result.identity.fingerprint)
        assertTrue(result.ssh)
        assertTrue(fake.closed)
    }

    @Test
    fun aWrongLoginIsReportedAsOne() {
        val fake = Fake(onConnect = { throw RemoteException(FailureKind.WRONG_LOGIN, "The user name or password is wrong.") })
        val result = check(fake).first.run(sftp) as CheckResult.Failed
        assertEquals(FailureKind.WRONG_LOGIN, result.failure.kind)
    }

    @Test
    fun anErrorThatIsNotOurOwnIsMappedToWords() {
        val fake = Fake(onConnect = { throw java.net.UnknownHostException("example.org") })
        val result = check(fake).first.run(sftp) as CheckResult.Failed
        assertEquals(FailureKind.HOST_NOT_FOUND, result.failure.kind)
        assertTrue(fake.closed)
    }

    @Test
    fun withoutAPasswordItAsksForOneAndNeverConnects() {
        var made = false
        val store = RemoteStore(Memory(), Memory(), PlainLock)
        store.save(sftp)
        val result = RemoteCheck(store) { _, _, _ -> made = true; Fake() }.run(sftp) as CheckResult.Failed
        assertEquals(FailureKind.NEEDS_PASSWORD, result.failure.kind)
        assertEquals(false, made)
    }

    @Test
    fun aTypedPasswordIsUsedAndTheTrustedIdentityIsPassedOn() {
        var seenPassword: String? = null
        var seenTrusted: String? = "unset"
        val store = RemoteStore(Memory(), Memory(), PlainLock)
        store.save(sftp)
        val result = RemoteCheck(store) { _, credentials, trusted ->
            seenPassword = credentials.password
            seenTrusted = trusted
            Fake()
        }.run(sftp, typedPassword = "typed", trusted = "SHA256:abc")
        assertTrue(result is CheckResult.Connected)
        assertEquals("typed", seenPassword)
        assertEquals("SHA256:abc", seenTrusted)
        assertNull(store.password("a"))
    }
}
