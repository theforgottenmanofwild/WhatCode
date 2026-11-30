package com.whatcode.remote

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpException
import com.jcraft.jsch.SftpProgressMonitor
import com.jcraft.jsch.UserInfo
import java.io.InputStream
import java.io.OutputStream

/** Opens a logged-in SSH session, used for SFTP and for the shell. */
object SshConnector {

    init {
        // Not every phone has these in its own security provider, so the ones from Bouncy Castle are used.
        JSch.setConfig("ssh-ed25519", "com.jcraft.jsch.bc.SignatureEd25519")
        JSch.setConfig("ssh-ed448", "com.jcraft.jsch.bc.SignatureEd448")
        JSch.setConfig("keypairgen.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
        JSch.setConfig("keypairgen_fromprivate.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
        JSch.setConfig("xdh", "com.jcraft.jsch.bc.XDH")
    }

    /**
     * Connects to [connection]. [trusted] is the remembered host key (`type fingerprint`); without it an
     * [UntrustedServer] is thrown, and a different one is refused. Nothing is sent before the key is checked.
     */
    fun open(connection: RemoteConnection, credentials: Credentials, trusted: String?): Session {
        val jsch = JSch()
        val keys = PinnedHostKey(jsch, trusted)
        var session: Session? = null
        try {
            jsch.hostKeyRepository = keys
            credentials.privateKey?.let {
                jsch.addIdentity("key", it.copyOf(), null, credentials.passphrase?.toByteArray(Charsets.UTF_8))
            }
            val s = jsch.getSession(connection.user, connection.host.trim(), connection.port)
            session = s
            s.setConfig("StrictHostKeyChecking", "yes")
            if (credentials.privateKey != null) {
                s.setConfig("PreferredAuthentications", "publickey")
            } else {
                s.setConfig("PreferredAuthentications", "password,keyboard-interactive")
                credentials.password?.let { s.setPassword(it) }
            }
            // Ask first for the kind of host key that was trusted, so a server with several is not taken as changed.
            trusted?.substringBefore(' ')?.let { type ->
                val first = if (type == "ssh-rsa") "rsa-sha2-512,rsa-sha2-256,ssh-rsa" else type
                s.setConfig("server_host_key", (first + "," + s.getConfig("server_host_key")).split(',').distinct().joinToString(","))
            }
            s.serverAliveInterval = RemoteClient.READ_TIMEOUT_MS / 2
            s.timeout = RemoteClient.READ_TIMEOUT_MS
            s.connect(RemoteClient.CONNECT_TIMEOUT_MS)
            return s
        } catch (e: Exception) {
            session?.disconnect()
            val seen = keys.seen
            if (seen != null && seen.fingerprint != trusted) {
                if (trusted == null) throw UntrustedServer(seen, FailureKind.HOST_KEY_REFUSED)
                throw RemoteException(FailureKind.HOST_KEY_CHANGED, RemoteErrors.HOST_KEY_CHANGED_WORDS, e)
            }
            throw RemoteException(RemoteErrors.map(e, connection.host), e)
        }
    }

    /** Accepts exactly one host key, and remembers which one the server showed. */
    private class PinnedHostKey(private val jsch: JSch, private val trusted: String?) : HostKeyRepository {
        var seen: ServerIdentity? = null

        override fun check(host: String, key: ByteArray): Int {
            val hostKey = HostKey(host, key)
            val print = "${hostKey.type} ${hostKey.getFingerPrint(jsch)}"
            seen = ServerIdentity(print, "Host key (${hostKey.type})\n${hostKey.getFingerPrint(jsch)}")
            return when (trusted) {
                null -> HostKeyRepository.NOT_INCLUDED
                print -> HostKeyRepository.OK
                else -> HostKeyRepository.CHANGED
            }
        }

        override fun add(hostkey: HostKey, ui: UserInfo?) {}
        override fun remove(host: String?, type: String?) {}
        override fun remove(host: String?, type: String?, key: ByteArray?) {}
        override fun getKnownHostsRepositoryID(): String = "whatcode"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }
}

class SftpRemoteClient(
    private val connection: RemoteConnection,
    private val credentials: Credentials,
    private val trusted: String?,
) : RemoteClient {
    private var session: Session? = null
    private var channel: ChannelSftp? = null

    override val isConnected: Boolean get() = channel?.isConnected == true && session?.isConnected == true

    override fun connect() {
        close()
        val s = SshConnector.open(connection, credentials, trusted)
        session = s
        try {
            val c = s.openChannel("sftp") as ChannelSftp
            c.connect(RemoteClient.CONNECT_TIMEOUT_MS)
            channel = c
        } catch (e: Exception) {
            close()
            throw RemoteException(RemoteErrors.map(e, connection.host), e)
        }
    }

    override fun close() {
        channel?.disconnect()
        session?.disconnect()
        channel = null
        session = null
    }

    private fun <T> call(block: (ChannelSftp) -> T): T {
        val c = channel?.takeIf { isConnected } ?: throw RemoteException(FailureKind.DROPPED, "The connection was lost.")
        try {
            return block(c)
        } catch (e: RemoteException) {
            throw e
        } catch (e: Exception) {
            if (!isConnected) throw RemoteException(FailureKind.DROPPED, "The connection was lost.", e)
            throw RemoteException(RemoteErrors.map(e, connection.host), e)
        }
    }

    /** JSch reads `*`, `?` and `\` in a path as a pattern, so they are escaped to mean themselves. */
    private fun literal(path: String): String = path.replace("\\", "\\\\").replace("*", "\\*").replace("?", "\\?")

    private fun entry(path: String, a: SftpATTRS, link: Boolean) = RemoteEntry(
        RemotePaths.name(path), path, a.isDir, a.size, a.mTime.toLong() * 1000, link, a.permissions and 0xFFF,
    )

    override fun list(path: String): List<RemoteEntry> = call { c ->
        // A file would list as itself, which would look like a folder with one file in it.
        if (!c.stat(literal(path)).isDir) throw RemoteException(FailureKind.NOT_A_FOLDER, "This is not a folder.")
        val out = arrayListOf<RemoteEntry>()
        for (item in c.ls(literal(path))) {
            val found = item as ChannelSftp.LsEntry
            if (found.filename == "." || found.filename == "..") continue
            val full = RemotePaths.child(path, found.filename)
            if (found.attrs.isLink) {
                // A link to a folder is shown as a folder; a broken one as an empty file.
                val target = try { c.stat(literal(full)) } catch (_: SftpException) { null }
                out.add(entry(full, target ?: found.attrs, true))
            } else {
                out.add(entry(full, found.attrs, false))
            }
        }
        out
    }

    override fun stat(path: String): RemoteEntry? = call { c ->
        try {
            val own = c.lstat(literal(path))
            if (own.isLink) entry(path, c.stat(literal(path)), true) else entry(path, own, false)
        } catch (e: SftpException) {
            if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) null else throw e
        }
    }

    private fun monitor(transfer: Transfer) = object : SftpProgressMonitor {
        private var total = 0L
        override fun init(op: Int, src: String?, dest: String?, max: Long) {}
        override fun count(count: Long): Boolean {
            total += count
            transfer.moved(total)
            return !transfer.cancelled
        }
        override fun end() {}
    }

    /** Stops here when the person gave up. The channel may be half way through an answer, so it is not used again. */
    private fun checkCancel(transfer: Transfer) {
        if (!transfer.cancelled) return
        close()
        throw RemoteException(FailureKind.CANCELLED, "Cancelled.")
    }

    override fun download(path: String, out: OutputStream, transfer: Transfer) = call { c ->
        try {
            c.get(literal(path), out, monitor(transfer))
        } catch (e: Exception) {
            checkCancel(transfer)
            throw e
        }
        checkCancel(transfer)
    }

    override fun upload(path: String, input: InputStream, transfer: Transfer) = call { c ->
        val old = try { c.lstat(literal(path)) } catch (_: SftpException) { null }
        // Saving through a link changes the file it leads to, and leaves the link.
        val target = if (old?.isLink == true) c.realpath(literal(path)) else path
        val mode = if (old == null) null else try { c.stat(literal(target)).permissions and 0xFFF } catch (_: SftpException) { null }
        val part = target + RemoteClient.PART_SUFFIX
        try {
            c.put(input, literal(part), monitor(transfer), ChannelSftp.OVERWRITE)
            checkCancel(transfer)
            if (mode != null) try { c.chmod(mode, literal(part)) } catch (_: SftpException) {}
            replace(c, part, target)
        } catch (e: Exception) {
            if (!transfer.cancelled && isConnected) try { c.rm(literal(part)) } catch (_: SftpException) {}
            checkCancel(transfer)
            throw e
        }
    }

    /** Puts [part] in the place of [target]. A server that cannot rename over a file has the old one moved aside first. */
    private fun replace(c: ChannelSftp, part: String, target: String) {
        try {
            c.rename(literal(part), literal(target))
            return
        } catch (e: SftpException) {
            try { c.lstat(literal(target)) } catch (_: SftpException) { throw e }
        }
        val aside = "$target.whatcode-old"
        c.rename(literal(target), literal(aside))
        try {
            c.rename(literal(part), literal(target))
        } catch (e: SftpException) {
            c.rename(literal(aside), literal(target))
            throw e
        }
        c.rm(literal(aside))
    }

    override fun makeFolder(path: String) = call { c ->
        if (exists(c, path)) throw RemoteException(FailureKind.EXISTS, "Something with this name is already there.")
        c.mkdir(literal(path))
    }

    override fun rename(from: String, to: String) = call { c ->
        if (exists(c, to)) throw RemoteException(FailureKind.EXISTS, "Something with this name is already there.")
        c.rename(literal(from), literal(to))
    }

    private fun exists(c: ChannelSftp, path: String): Boolean = try {
        c.lstat(literal(path))
        true
    } catch (e: SftpException) {
        if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) false else throw e
    }

    override fun deleteFile(path: String) = call { c -> c.rm(literal(path)) }

    override fun deleteFolder(path: String) = call { c -> c.rmdir(literal(path)) }
}
