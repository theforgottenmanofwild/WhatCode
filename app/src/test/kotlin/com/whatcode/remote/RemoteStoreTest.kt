package com.whatcode.remote

import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteStoreTest {

    private class Memory : ValueStore {
        val map = linkedMapOf<String, Any>()
        override fun get(key: String): Any? = map[key]
        override fun put(key: String, value: Any?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    private object Reverse : SecretLock {
        override fun lock(plain: ByteArray) = "locked:" + String(plain).reversed()
        override fun open(locked: String) = locked.removePrefix("locked:").reversed().toByteArray()
    }

    private val open = Memory()
    private val secret = Memory()
    private val store = RemoteStore(open, secret, Reverse)
    private val server = RemoteConnection("1", "home", RemoteConnection.Protocol.SFTP, "pi.local", 22, "me")

    @Test
    fun connectionsAreSavedWithoutAnySecret() {
        store.save(server)
        store.setPassword("1", "hunter2")
        store.trust("1", "ssh-ed25519 SHA256:abc")
        assertEquals(listOf(server), store.connections())
        assertEquals("hunter2", store.credentials(server).password)
        assertFalse(open.map.toString().contains("hunter2"))
        assertFalse(open.map.toString().contains("SHA256"))
        assertFalse(secret.map.toString().contains("hunter2"))
    }

    @Test
    fun anotherServerForgetsThePasswordAndTrust() {
        store.save(server)
        store.setPassword("1", "p")
        store.trust("1", "t")
        store.save(server.copy(name = "new name"))
        assertEquals("t", store.trusted("1"))
        store.save(server.copy(host = "other.local"))
        assertNull(store.trusted("1"))
        assertFalse(store.hasPassword("1"))
    }

    @Test
    fun aListWrittenByAnImportForgetsTheSecretsOfMovedConnections() {
        val other = server.copy(id = "2", host = "nas.local")
        store.save(server)
        store.save(other)
        for (id in listOf("1", "2")) {
            store.setPassword(id, "p$id")
            store.trust(id, "t$id")
        }
        val before = store.connections()
        val moved = listOf(server.copy(name = "renamed"), other.copy(host = "elsewhere.example"))
        open.put(RemoteStore.CONNECTIONS, RemoteStore.writeConnections(moved))
        store.forgetMoved(before)
        assertEquals("p1", store.password("1"))
        assertEquals("t1", store.trusted("1"))
        assertFalse(store.hasPassword("2"))
        assertNull(store.trusted("2"))
    }

    @Test
    fun askEachTimeKeepsNoPassword() {
        store.save(server)
        store.setPassword("1", "p")
        val asking = server.copy(auth = RemoteConnection.Auth.ASK_EACH_TIME)
        store.save(asking)
        assertFalse(store.hasPassword("1"))
        val failed = runCatching { store.credentials(asking) }.exceptionOrNull() as RemoteException
        assertEquals(FailureKind.NEEDS_PASSWORD, failed.failure.kind)
        assertEquals("typed", store.credentials(asking, "typed").password)
    }

    @Test
    fun keysAreKeptAndDeleted() {
        store.addKey("k", "phone", SshKeys.Key("PRIVATE".toByteArray(), "ssh-ed25519 AAAA", "pp"))
        val withKey = server.copy(auth = RemoteConnection.Auth.KEY, keyId = "k")
        store.save(withKey)
        assertEquals("pp", store.credentials(withKey).passphrase)
        assertEquals(listOf(withKey), store.usersOfKey("k"))
        assertFalse(open.map.toString().contains("PRIVATE"))
        store.deleteKey("k")
        assertTrue(store.keys().isEmpty())
        assertTrue(secret.map.isEmpty())
    }

    @Test
    fun deletingAConnectionRemovesEverythingAndBadTextIsIgnored() {
        store.save(server)
        store.setPassword("1", "p")
        store.trust("1", "t")
        store.delete("1")
        assertTrue(secret.map.isEmpty())
        assertTrue(RemoteStore.parseConnections("nonsense").isEmpty())
        assertTrue(RemoteStore.parseConnections("[{\"id\":\"x\",\"protocol\":\"FTP\",\"port\":0}]").isEmpty())
    }
}
