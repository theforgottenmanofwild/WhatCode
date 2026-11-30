package com.whatcode.remote

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream

/** One file or folder on a server. [modified] is in milliseconds, 0 when the server does not say. */
data class RemoteEntry(
    val name: String,
    val path: String,
    val isFolder: Boolean,
    val size: Long,
    val modified: Long,
    val isLink: Boolean = false,
    /** Unix permission bits, or null when the server does not say. */
    val permissions: Int? = null,
)

/** What is needed to log in. It lives only as long as the connection and is never written anywhere. */
class Credentials(val password: String? = null, val privateKey: ByteArray? = null, val passphrase: String? = null) {
    override fun toString(): String = "Credentials(hidden)"
}

/** Who a server says it is: its [fingerprint] (what is remembered) and the [details] shown before trusting it. */
data class ServerIdentity(val fingerprint: String, val details: String)

/** The server has not been trusted yet: show [identity], and connect again with its fingerprint if the answer is yes. */
class UntrustedServer(val identity: ServerIdentity, kind: FailureKind) :
    RemoteException(kind, "This server has not been trusted yet.")

/** How far a transfer is, and whether to give it up. */
interface Transfer {
    fun moved(total: Long) {}
    val cancelled: Boolean get() = false

    companion object {
        val NONE = object : Transfer {}
    }
}

/**
 * A connection to a server's files. Every call blocks, so it is made off the main thread, one call at a time.
 * A failure is thrown as a [RemoteException].
 */
interface RemoteClient : Closeable {
    fun connect()
    val isConnected: Boolean

    fun list(path: String): List<RemoteEntry>

    /** What is at [path], or null when nothing is. */
    fun stat(path: String): RemoteEntry?

    fun download(path: String, out: OutputStream, transfer: Transfer = Transfer.NONE)

    /**
     * Replaces (or makes) the file at [path]. The bytes go to a part file beside it first, so a dropped connection
     * leaves the old file as it was.
     */
    fun upload(path: String, input: InputStream, transfer: Transfer = Transfer.NONE)

    fun makeFolder(path: String)
    fun rename(from: String, to: String)
    fun deleteFile(path: String)

    /** Removes an empty folder. */
    fun deleteFolder(path: String)

    companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        const val PART_SUFFIX = ".whatcode-part"

        fun create(connection: RemoteConnection, credentials: Credentials, trusted: String?): RemoteClient =
            if (connection.protocol.usesSsh) SftpRemoteClient(connection, credentials, trusted)
            else FtpRemoteClient(connection, credentials, trusted)
    }
}

/** Jobs made of several calls. */
object RemoteJobs {

    /** Deletes [entry] with everything in it. A link is removed itself, never what it leads to. */
    fun deleteTree(client: RemoteClient, entry: RemoteEntry, cancelled: () -> Boolean = { false }) {
        if (cancelled()) throw RemoteException(FailureKind.CANCELLED, "Cancelled.")
        if (entry.isFolder && !entry.isLink) {
            for (child in client.list(entry.path)) deleteTree(client, child, cancelled)
            client.deleteFolder(entry.path)
        } else {
            client.deleteFile(entry.path)
        }
    }

    /** True when the file is not as it was when it was opened, so saving over it needs a yes. */
    fun changedSince(opened: RemoteEntry, now: RemoteEntry?): Boolean =
        now == null || now.isFolder || now.size != opened.size || now.modified != opened.modified
}
