package com.whatcode.remote

import com.whatcode.lsp.Json
import com.whatcode.settings.ValueStore

/** Locks secrets before they are saved and opens them again. On the phone the lock is a key in the Android Keystore. */
interface SecretLock {
    fun lock(plain: ByteArray): String

    /** Null when [locked] cannot be opened, for example after the app's data was moved to another phone. */
    fun open(locked: String): ByteArray?
}

/** A saved SSH key, without its private half. */
data class SavedKey(val id: String, val name: String, val publicLine: String)

/**
 * The saved connections and keys. The connections and the public halves of keys are kept in [store] (they may be part
 * of a settings backup); passwords, private keys, passphrases and the trusted identities of servers are kept in
 * [private], which is never part of one. Everything secret is locked with [lock]. No Android here (unit tested).
 */
class RemoteStore(private val store: ValueStore, private val private: ValueStore, private val lock: SecretLock) {

    fun connections(): List<RemoteConnection> = parseConnections(store.get(CONNECTIONS) as? String)

    fun connection(id: String): RemoteConnection? = connections().firstOrNull { it.id == id }

    /** Adds the connection, or replaces the one with the same id. A changed address forgets who was trusted there. */
    fun save(connection: RemoteConnection) {
        val all = connections().toMutableList()
        val at = all.indexOfFirst { it.id == connection.id }
        if (at < 0) all.add(connection) else {
            val old = all[at]
            if (old.host != connection.host || old.port != connection.port || old.protocol != connection.protocol) {
                private.put(trustName(connection.id), null)
            }
            // A password must not be sent to another server without being typed again.
            if (old.host != connection.host) setPassword(connection.id, null)
            all[at] = connection
        }
        if (connection.auth != RemoteConnection.Auth.PASSWORD) setPassword(connection.id, null)
        store.put(CONNECTIONS, writeConnections(all))
    }

    /**
     * For after an import has written the list of connections directly, past [save]: a saved password or trusted
     * identity stays only with a connection whose address is still what it was in [before].
     */
    fun forgetMoved(before: List<RemoteConnection>) {
        val after = connections()
        val kept = after.filter { now ->
            before.any { it.id == now.id && it.host == now.host && it.port == now.port && it.protocol == now.protocol }
        }.map { it.id }.toSet()
        for (id in (before + after).map { it.id }.toSet() - kept) {
            setPassword(id, null)
            private.put(trustName(id), null)
        }
    }

    fun delete(id: String) {
        store.put(CONNECTIONS, writeConnections(connections().filter { it.id != id }))
        setPassword(id, null)
        private.put(trustName(id), null)
    }

    fun setPassword(id: String, password: String?) =
        private.put("password.$id", password?.let { lock.lock(it.toByteArray(Charsets.UTF_8)) })

    fun hasPassword(id: String): Boolean = private.get("password.$id") != null

    fun password(id: String): String? = openText("password.$id")

    fun trusted(id: String): String? = private.get(trustName(id)) as? String

    fun trust(id: String, fingerprint: String?) = private.put(trustName(id), fingerprint)

    fun keys(): List<SavedKey> {
        val list = parse(store.get(KEYS) as? String)
        return list.mapNotNull { m ->
            val id = m["id"] as? String ?: return@mapNotNull null
            SavedKey(id, m["name"] as? String ?: "Key", m["public"] as? String ?: return@mapNotNull null)
        }
    }

    /** True when the private half of the key is on this phone (an imported settings backup has only public halves). */
    fun hasPrivateKey(id: String): Boolean = private.get("key.$id") != null

    fun addKey(id: String, name: String, key: SshKeys.Key) {
        private.put("key.$id", lock.lock(key.privateKey))
        private.put("passphrase.$id", key.passphrase?.let { lock.lock(it.toByteArray(Charsets.UTF_8)) })
        writeKeys(keys().filter { it.id != id } + SavedKey(id, name, key.publicLine))
    }

    fun deleteKey(id: String) {
        private.put("key.$id", null)
        private.put("passphrase.$id", null)
        writeKeys(keys().filter { it.id != id })
    }

    /** The connections that log in with the key [id]. */
    fun usersOfKey(id: String): List<RemoteConnection> =
        connections().filter { it.auth == RemoteConnection.Auth.KEY && it.keyId == id }

    /**
     * What is needed to log in to [connection]. [typed] is a password just typed, for a connection that asks each time.
     * Throws [RemoteException] when something has to be typed or picked first.
     */
    fun credentials(connection: RemoteConnection, typed: String? = null): Credentials {
        if (connection.auth == RemoteConnection.Auth.KEY) {
            val key = private.get("key.${connection.keyId}") as? String
                ?: throw RemoteException(FailureKind.KEY_PROBLEM, "The private key of this connection is not on this phone. Pick or import a key.")
            val open = lock.open(key)
                ?: throw RemoteException(FailureKind.KEY_PROBLEM, "The saved key cannot be opened on this phone. Import it again.")
            return Credentials(privateKey = open, passphrase = openText("passphrase.${connection.keyId}"))
        }
        if (typed != null) return Credentials(typed)
        val saved = if (connection.auth == RemoteConnection.Auth.PASSWORD) password(connection.id) else null
        // Anonymous FTP needs no password.
        if (saved == null && !(connection.protocol == RemoteConnection.Protocol.FTP && connection.user.isBlank())) {
            throw RemoteException(FailureKind.NEEDS_PASSWORD, "Type the password.")
        }
        return Credentials(saved)
    }

    private fun openText(name: String): String? =
        (private.get(name) as? String)?.let { lock.open(it) }?.toString(Charsets.UTF_8)

    private fun trustName(id: String) = "trust.$id"

    private fun writeKeys(keys: List<SavedKey>) =
        store.put(KEYS, Json.write(keys.map { mapOf("id" to it.id, "name" to it.name, "public" to it.publicLine) }))

    companion object {
        /** The settings file of the connections, and of the secrets (which is left out of backups). */
        const val FILE = "remote"
        const val PRIVATE_FILE = "remote_private"
        const val CONNECTIONS = "connections"
        const val KEYS = "keys"

        private fun parse(text: String?): List<Map<*, *>> {
            if (text == null) return emptyList()
            val value = try { Json.parse(text) } catch (_: Json.ParseException) { return emptyList() }
            return (value as? List<*>)?.filterIsInstance<Map<*, *>>() ?: emptyList()
        }

        /** True when [text] is a list of connections and every one of them makes sense (checked when a backup is read). */
        fun isConnectionList(text: String): Boolean {
            val all = parse(text)
            return all.isNotEmpty() && parseConnections(text).size == all.size
        }

        /** True when [text] is a list of keys that each have an id and a public key line. */
        fun isKeyList(text: String): Boolean {
            val all = parse(text)
            return all.isNotEmpty() && all.all {
                (it["id"] as? String).orEmpty().isNotEmpty() && (it["public"] as? String).orEmpty().startsWith("ssh-")
            }
        }

        /** Reads the saved connections; one that does not make sense is left out. */
        fun parseConnections(text: String?): List<RemoteConnection> = parse(text).mapNotNull { m ->
            val protocol = RemoteConnection.Protocol.values().firstOrNull { it.name == m["protocol"] } ?: return@mapNotNull null
            val c = RemoteConnection(
                id = (m["id"] as? String)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null,
                name = m["name"] as? String ?: "",
                protocol = protocol,
                host = m["host"] as? String ?: "",
                port = (m["port"] as? Long)?.takeIf { it in 1..65535 }?.toInt() ?: return@mapNotNull null,
                user = m["user"] as? String ?: "",
                auth = RemoteConnection.Auth.values().firstOrNull { it.name == m["auth"] } ?: RemoteConnection.Auth.PASSWORD,
                keyId = m["key"] as? String ?: "",
                startFolder = m["folder"] as? String ?: "/",
                implicitTls = m["implicit"] as? Boolean ?: false,
            )
            // A key that is still to be picked is allowed, so that an imported connection is not lost.
            c.takeIf { it.problems().all { p -> p.field == RemoteConnection.Field.KEY } }
        }.distinctBy { it.id }

        fun writeConnections(list: List<RemoteConnection>): String = Json.write(
            list.map {
                mapOf(
                    "id" to it.id, "name" to it.name, "protocol" to it.protocol.name, "host" to it.host, "port" to it.port,
                    "user" to it.user, "auth" to it.auth.name, "key" to it.keyId, "folder" to it.startFolder,
                    "implicit" to it.implicitTls,
                )
            },
        )
    }
}
