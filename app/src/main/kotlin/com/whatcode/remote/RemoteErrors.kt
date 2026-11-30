package com.whatcode.remote

import com.jcraft.jsch.JSchException
import com.jcraft.jsch.SftpException
import java.io.EOFException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

/** An FTP server answered with a code that means the job did not work. */
class FtpReplyException(val code: Int, val text: String) : Exception("$code ${text.trim()}")

/**
 * Turns what the network libraries throw into a [RemoteFailure] with words a person can act on. No Android here
 * (unit tested). The whole chain of causes is read, because the library often wraps the real reason.
 */
object RemoteErrors {

    fun map(error: Throwable, host: String = ""): RemoteFailure {
        val at = if (host.isEmpty()) "the server" else host
        // A failure we made ourselves is already in plain words.
        chain(error).firstOrNull { it is RemoteException }?.let { return (it as RemoteException).failure }
        for (e in chain(error)) {
            val text = (e.message ?: "").lowercase()
            when (e) {
                is UnknownHostException ->
                    return RemoteFailure(FailureKind.HOST_NOT_FOUND, "The address $at could not be found. Check the spelling, and that the phone is online.")
                is SocketTimeoutException ->
                    return RemoteFailure(FailureKind.TIMEOUT, "$at did not answer in time. It may be switched off, or a firewall may be in the way.")
                is NoRouteToHostException ->
                    return RemoteFailure(FailureKind.NETWORK, "There is no way to reach $at from this network.")
                is ConnectException -> return connect(text, at)
                is CertificateException -> return certificate(text)
                is SSLException -> if ("certificate" in text || "pkix" in text || "trust anchor" in text) return certificate(text)
                is FtpReplyException -> return ftp(e)
                is SftpException -> return sftp(e)
                is JSchException -> jsch(e, text, at)?.let { return it }
                is EOFException -> return dropped()
                is SocketException -> {
                    if ("refused" in text) return connect(text, at)
                    if ("unreachable" in text || "no route" in text) return RemoteFailure(FailureKind.NETWORK, "There is no way to reach $at from this network.")
                    return dropped()
                }
            }
        }
        val text = (error.message ?: "").lowercase()
        if ("timed out" in text || "timeout" in text) return RemoteFailure(FailureKind.TIMEOUT, "$at did not answer in time.")
        if ("socket closed" in text || "broken pipe" in text || "connection reset" in text || "stream closed" in text) return dropped()
        return RemoteFailure(FailureKind.FAILED, error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName)
    }

    private fun chain(e: Throwable): List<Throwable> {
        val out = arrayListOf<Throwable>()
        var at: Throwable? = e
        while (at != null && out.size < 8 && at !in out) {
            out.add(at)
            at = at.cause
        }
        return out
    }

    private fun dropped() = RemoteFailure(FailureKind.DROPPED, "The connection was lost.")

    private fun connect(text: String, at: String): RemoteFailure = when {
        "refused" in text -> RemoteFailure(FailureKind.REFUSED, "$at refused the connection. Nothing is listening on that port, or the service is off.")
        "timed out" in text || "timeout" in text -> RemoteFailure(FailureKind.TIMEOUT, "$at did not answer in time. It may be switched off, or a firewall may be in the way.")
        "unreachable" in text || "no route" in text -> RemoteFailure(FailureKind.NETWORK, "There is no way to reach $at from this network.")
        else -> RemoteFailure(FailureKind.NETWORK, "Could not connect to $at.")
    }

    private fun certificate(text: String): RemoteFailure = when {
        "changed" in text -> RemoteFailure(FailureKind.CERT_CHANGED, CERT_CHANGED_WORDS)
        "not trusted" in text || "refused" in text -> RemoteFailure(FailureKind.CERT_REFUSED, "You did not trust the certificate of the server, so nothing was sent.")
        else -> RemoteFailure(FailureKind.CERT_NOT_TRUSTED, "The certificate of the server is not trusted.")
    }

    private fun ftp(e: FtpReplyException): RemoteFailure {
        val t = e.text.lowercase()
        return when (e.code) {
            530, 331, 332, 430, 534 -> RemoteFailure(FailureKind.WRONG_LOGIN, "The server did not accept the user name or password.")
            421 -> RemoteFailure(FailureKind.DROPPED, "The server closed the connection: ${e.text.trim()}")
            550, 450 -> when {
                "permission" in t || "denied" in t || "not allowed" in t -> RemoteFailure(FailureKind.DENIED, "The server does not allow this.")
                "exist" in t && "not" !in t -> RemoteFailure(FailureKind.EXISTS, "Something with this name is already there.")
                "not empty" in t || "directory not empty" in t -> RemoteFailure(FailureKind.NOT_EMPTY, "This folder is not empty.")
                "not a directory" in t -> RemoteFailure(FailureKind.NOT_A_FOLDER, "This is not a folder.")
                else -> RemoteFailure(FailureKind.MISSING, "This is not there any more.")
            }
            553 -> RemoteFailure(FailureKind.DENIED, "The server does not allow this name or place.")
            452, 552 -> RemoteFailure(FailureKind.FAILED, "The server has no room left.")
            else -> RemoteFailure(FailureKind.FAILED, "The server answered ${e.code} ${e.text.trim()}")
        }
    }

    private fun sftp(e: SftpException): RemoteFailure = when (e.id) {
        2 -> RemoteFailure(FailureKind.MISSING, "This is not there any more.")
        3 -> RemoteFailure(FailureKind.DENIED, "The server does not allow this.")
        4 -> {
            val t = (e.message ?: "").lowercase()
            when {
                "exist" in t -> RemoteFailure(FailureKind.EXISTS, "Something with this name is already there.")
                "not empty" in t -> RemoteFailure(FailureKind.NOT_EMPTY, "This folder is not empty.")
                else -> RemoteFailure(FailureKind.FAILED, "The server could not do this.${if (t.isNotBlank() && t != "failure") " (${e.message})" else ""}")
            }
        }
        6, 7 -> dropped()
        else -> RemoteFailure(FailureKind.FAILED, "The server could not do this. (${e.message})")
    }

    private fun jsch(e: JSchException, text: String, at: String): RemoteFailure? = when {
        "invalid privatekey" in text || "passphrase" in text || "privatekey" in text ->
            RemoteFailure(FailureKind.KEY_PROBLEM, "The private key could not be read, or its passphrase is wrong.")
        "auth fail" in text || "auth cancel" in text || "userauth fail" in text || "no more authentication" in text ->
            RemoteFailure(FailureKind.WRONG_LOGIN, "The server did not accept the login. Check the user name and the password or key.")
        "hostkey has been changed" in text || "host key has been changed" in text ->
            RemoteFailure(FailureKind.HOST_KEY_CHANGED, HOST_KEY_CHANGED_WORDS)
        "unknownhostkey" in text -> RemoteFailure(FailureKind.HOST_KEY_REFUSED, "You did not trust the host key of the server, so nothing was sent.")
        "algorithm negotiation fail" in text ->
            RemoteFailure(FailureKind.FAILED, "The server and the app share no way to encrypt the connection (algorithm negotiation failed).")
        "connection refused" in text -> connect(text, at)
        "timeout" in text || "timed out" in text -> RemoteFailure(FailureKind.TIMEOUT, "$at did not answer in time. It may be switched off, or a firewall may be in the way.")
        "unresolved" in text || "unknownhost" in text -> RemoteFailure(FailureKind.HOST_NOT_FOUND, "The address $at could not be found.")
        "session is down" in text || "channel is not opened" in text || "socket is not established" in text || "connection is closed" in text ->
            dropped()
        else -> null
    }

    const val HOST_KEY_CHANGED_WORDS =
        "WARNING: the host key of this server has CHANGED since you trusted it. Someone may be pretending to be the server, " +
            "or the server was set up again. Nothing was sent. If you know why, forget the old key in the connection's settings."
    const val CERT_CHANGED_WORDS =
        "WARNING: the certificate of this server has CHANGED since you trusted it. Someone may be pretending to be the server, " +
            "or it was renewed. Nothing was sent. If you know why, forget the old certificate in the connection's settings."
}
