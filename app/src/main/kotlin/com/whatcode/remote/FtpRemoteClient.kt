package com.whatcode.remote

import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.time.Duration
import javax.net.ssl.X509TrustManager

/**
 * FTP, and FTP over TLS. With TLS exactly one certificate is accepted: the one that was trusted ([trusted] is its
 * SHA-256 fingerprint). Both the commands and the files are encrypted.
 */
class FtpRemoteClient(
    private val connection: RemoteConnection,
    private val credentials: Credentials,
    private val trusted: String?,
) : RemoteClient {
    private var ftp: FTPClient? = null
    private var hasMlst = false

    override val isConnected: Boolean get() = ftp?.isConnected == true

    override fun connect() {
        close()
        val pin = if (connection.protocol == RemoteConnection.Protocol.FTPS) PinnedCertificate(trusted) else null
        val client = if (pin == null) FTPClient() else FTPSClient(connection.implicitTls).apply { trustManager = pin }
        try {
            client.connectTimeout = RemoteClient.CONNECT_TIMEOUT_MS
            client.defaultTimeout = RemoteClient.READ_TIMEOUT_MS
            client.dataTimeout = Duration.ofMillis(RemoteClient.READ_TIMEOUT_MS.toLong())
            client.controlEncoding = "UTF-8"
            client.listHiddenFiles = true
            client.connect(connection.host.trim(), connection.port)
            ftp = client
            client.soTimeout = RemoteClient.READ_TIMEOUT_MS
            if (!FTPReply.isPositiveCompletion(client.replyCode)) throw reply(client)
            val user = connection.user.ifBlank { "anonymous" }
            if (!client.login(user, credentials.password ?: "")) {
                throw RemoteException(FailureKind.WRONG_LOGIN, "The server did not accept the user name or password.")
            }
            if (client is FTPSClient) {
                client.execPBSZ(0)
                client.execPROT("P")
                // Without this the files would travel unencrypted.
                if (!FTPReply.isPositiveCompletion(client.replyCode)) throw reply(client)
            }
            client.enterLocalPassiveMode()
            if (!client.setFileType(FTP.BINARY_FILE_TYPE)) throw reply(client)
            hasMlst = client.hasFeature("MLST")
            if (client.hasFeature("UTF8")) client.sendCommand("OPTS", "UTF8 ON")
        } catch (e: Exception) {
            close()
            val seen = pin?.seen
            if (seen != null && seen.fingerprint != trusted) {
                if (trusted == null) throw UntrustedServer(seen, FailureKind.CERT_REFUSED)
                throw RemoteException(FailureKind.CERT_CHANGED, RemoteErrors.CERT_CHANGED_WORDS, e)
            }
            throw e as? RemoteException ?: RemoteException(RemoteErrors.map(e, connection.host), e)
        }
    }

    override fun close() {
        val client = ftp ?: return
        ftp = null
        try { if (client.isConnected) client.logout() } catch (_: Exception) {}
        try { client.disconnect() } catch (_: Exception) {}
    }

    /** Drops the connection at once, without saying goodbye: used when an answer may be half read. */
    private fun abandon() {
        val client = ftp ?: return
        ftp = null
        try { client.disconnect() } catch (_: Exception) {}
    }

    private fun reply(client: FTPClient): RemoteException =
        RemoteException(RemoteErrors.map(FtpReplyException(client.replyCode, client.replyString ?: ""), connection.host))

    private fun <T> call(block: (FTPClient) -> T): T {
        val client = ftp ?: throw RemoteException(FailureKind.DROPPED, "The connection was lost.")
        try {
            return block(client)
        } catch (e: RemoteException) {
            if (e.failure.kind == FailureKind.DROPPED) abandon()
            throw e
        } catch (e: Exception) {
            abandon()
            throw RemoteException(RemoteErrors.map(e, connection.host), e)
        }
    }

    private fun check(client: FTPClient, ok: Boolean) {
        if (!ok) throw reply(client)
    }

    private fun entry(path: String, f: FTPFile) = RemoteEntry(
        RemotePaths.name(path), path, f.isDirectory, f.size.coerceAtLeast(0), f.timestamp?.timeInMillis ?: 0,
        f.isSymbolicLink,
    )

    override fun list(path: String): List<RemoteEntry> = call { client ->
        // The folder is entered first: it says clearly when it is not there, and names with spaces then work with LIST.
        check(client, client.changeWorkingDirectory(path))
        val files = if (hasMlst) client.mlistDir() else client.listFiles()
        check(client, FTPReply.isPositiveCompletion(client.replyCode))
        files.filterNotNull().mapNotNull { f ->
            val name = f.name.substringAfterLast('/')
            if (name.isEmpty() || name == "." || name == "..") null else entry(RemotePaths.child(path, name), f)
        }
    }

    override fun stat(path: String): RemoteEntry? {
        if (path == "/") return RemoteEntry("/", "/", true, 0, 0)
        if (hasMlst) {
            return call { client ->
                val f = client.mlistFile(path)
                if (f != null) entry(path, f)
                else if (client.replyCode == FTPReply.FILE_UNAVAILABLE) null
                else throw reply(client)
            }
        }
        val parent = RemotePaths.parent(path) ?: return null
        return list(parent).firstOrNull { it.name == RemotePaths.name(path) }
    }

    private fun copy(from: InputStream, to: OutputStream, transfer: Transfer) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            if (transfer.cancelled) {
                abandon()
                throw RemoteException(FailureKind.CANCELLED, "Cancelled.")
            }
            val n = from.read(buffer)
            if (n < 0) return
            to.write(buffer, 0, n)
            total += n
            transfer.moved(total)
        }
    }

    override fun download(path: String, out: OutputStream, transfer: Transfer) = call { client ->
        val stream = client.retrieveFileStream(path) ?: throw reply(client)
        stream.use { copy(it, out, transfer) }
        // A short file is only known to be whole when the server says the transfer finished.
        check(client, client.completePendingCommand())
    }

    override fun upload(path: String, input: InputStream, transfer: Transfer) = call { client ->
        val part = path + RemoteClient.PART_SUFFIX
        val stream = client.storeFileStream(part) ?: throw reply(client)
        stream.use { copy(input, it, transfer) }
        check(client, client.completePendingCommand())
        if (client.rename(part, path)) return@call
        // Some servers do not rename over a file: move the old one aside, so that it is never simply deleted.
        val aside = "$path.whatcode-old"
        if (!client.rename(path, aside)) {
            val failure = reply(client)
            client.deleteFile(part)
            throw failure
        }
        if (!client.rename(part, path)) {
            val failure = reply(client)
            client.rename(aside, path)
            throw failure
        }
        client.deleteFile(aside)
    }

    private fun mustBeFree(path: String) {
        if (stat(path) != null) throw RemoteException(FailureKind.EXISTS, "Something with this name is already there.")
    }

    override fun makeFolder(path: String) {
        mustBeFree(path)
        call { check(it, it.makeDirectory(path)) }
    }

    override fun rename(from: String, to: String) {
        mustBeFree(to)
        call { check(it, it.rename(from, to)) }
    }

    override fun deleteFile(path: String) = call { check(it, it.deleteFile(path)) }

    override fun deleteFolder(path: String) = call { client ->
        // A server may refuse to remove the folder it is standing in.
        client.changeWorkingDirectory("/")
        check(client, client.removeDirectory(path))
    }

    /** Accepts exactly one certificate, and remembers which one the server showed. */
    private class PinnedCertificate(private val trusted: String?) : X509TrustManager {
        var seen: ServerIdentity? = null

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val cert = chain?.firstOrNull() ?: throw CertificateException("certificate not trusted")
            val identity = describe(cert)
            seen = identity
            if (identity.fingerprint != trusted) throw CertificateException("certificate not trusted")
        }

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            throw CertificateException("certificate not trusted")
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    companion object {
        fun describe(cert: X509Certificate): ServerIdentity {
            val print = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
                .joinToString(":") { "%02X".format(it.toInt() and 0xFF) }
            val details = "Issued to: ${cert.subjectX500Principal.name}\n" +
                "Issued by: ${cert.issuerX500Principal.name}\n" +
                "Valid from: ${cert.notBefore}\nValid until: ${cert.notAfter}\n" +
                "SHA-256: $print"
            return ServerIdentity(print, details)
        }
    }
}
