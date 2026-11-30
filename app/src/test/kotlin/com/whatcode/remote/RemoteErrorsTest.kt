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
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteErrorsTest {

    private fun kind(e: Throwable, host: String = "example.org") = RemoteErrors.map(e, host).kind

    @Test fun unknownHostIsHostNotFound() {
        val f = RemoteErrors.map(UnknownHostException("nope.invalid"), "nope.invalid")
        assertEquals(FailureKind.HOST_NOT_FOUND, f.kind)
        assertTrue("nope.invalid" in f.message)
    }

    @Test fun refusedConnection() {
        assertEquals(FailureKind.REFUSED, kind(ConnectException("Connection refused")))
        assertEquals(FailureKind.REFUSED, kind(SocketException("Connection refused (Connection refused)")))
    }

    @Test fun timeouts() {
        assertEquals(FailureKind.TIMEOUT, kind(SocketTimeoutException("Read timed out")))
        assertEquals(FailureKind.TIMEOUT, kind(ConnectException("connect timed out")))
        assertEquals(FailureKind.TIMEOUT, kind(JSchException("timeout: socket is not established")))
    }

    @Test fun noRoute() {
        assertEquals(FailureKind.NETWORK, kind(NoRouteToHostException("No route to host")))
        assertEquals(FailureKind.NETWORK, kind(ConnectException("Network is unreachable")))
    }

    @Test fun wrongLoginSsh() {
        assertEquals(FailureKind.WRONG_LOGIN, kind(JSchException("Auth fail")))
        assertEquals(FailureKind.WRONG_LOGIN, kind(JSchException("Auth fail for methods 'publickey,password'")))
    }

    @Test fun wrongLoginFtp() {
        assertEquals(FailureKind.WRONG_LOGIN, kind(FtpReplyException(530, "Login incorrect.")))
        assertEquals(FailureKind.WRONG_LOGIN, kind(FtpReplyException(331, "Need password")))
    }

    @Test fun hostKeyChanged() {
        val f = RemoteErrors.map(JSchException("HostKey has been changed: example.org"))
        assertEquals(FailureKind.HOST_KEY_CHANGED, f.kind)
        assertTrue("CHANGED" in f.message)
    }

    @Test fun hostKeyRefused() {
        assertEquals(FailureKind.HOST_KEY_REFUSED, kind(JSchException("UnknownHostKey: example.org. RSA key fingerprint is x")))
    }

    @Test fun badPrivateKey() {
        assertEquals(FailureKind.KEY_PROBLEM, kind(JSchException("invalid privatekey: [B@1234")))
        assertEquals(FailureKind.KEY_PROBLEM, kind(JSchException("USERAUTH fail: passphrase needed")))
    }

    @Test fun certificateProblems() {
        assertEquals(FailureKind.CERT_NOT_TRUSTED, kind(CertificateException("PKIX path building failed")))
        assertEquals(FailureKind.CERT_NOT_TRUSTED, kind(SSLHandshakeException("unable to find valid certification path to requested target; trust anchor for certification path not found")))
        assertEquals(FailureKind.CERT_CHANGED, kind(CertificateException("The certificate has changed")))
        assertEquals(FailureKind.CERT_REFUSED, kind(CertificateException("certificate not trusted by the person")))
    }

    @Test fun certificateFoundInsideAWrapper() {
        val wrapped = RuntimeException("login failed", SSLHandshakeException("bad").apply { initCause(CertificateException("not trusted")) })
        assertEquals(FailureKind.CERT_REFUSED, kind(wrapped))
    }

    @Test fun ftpFileErrors() {
        assertEquals(FailureKind.MISSING, kind(FtpReplyException(550, "No such file or directory.")))
        assertEquals(FailureKind.DENIED, kind(FtpReplyException(550, "Permission denied.")))
        assertEquals(FailureKind.EXISTS, kind(FtpReplyException(550, "File exists")))
        assertEquals(FailureKind.NOT_EMPTY, kind(FtpReplyException(550, "Directory not empty")))
        assertEquals(FailureKind.DENIED, kind(FtpReplyException(553, "Could not create file.")))
        assertEquals(FailureKind.DROPPED, kind(FtpReplyException(421, "Timeout.")))
    }

    @Test fun sftpFileErrors() {
        assertEquals(FailureKind.MISSING, kind(SftpException(2, "No such file")))
        assertEquals(FailureKind.DENIED, kind(SftpException(3, "Permission denied")))
        assertEquals(FailureKind.EXISTS, kind(SftpException(4, "file already exists")))
        assertEquals(FailureKind.FAILED, kind(SftpException(4, "Failure")))
    }

    @Test fun droppedConnections() {
        assertEquals(FailureKind.DROPPED, kind(EOFException()))
        assertEquals(FailureKind.DROPPED, kind(SocketException("Broken pipe")))
        assertEquals(FailureKind.DROPPED, kind(JSchException("session is down")))
        assertTrue(RemoteErrors.map(EOFException()).canRetry)
    }

    @Test fun ourOwnFailureWinsAndSurvivesWrapping() {
        val own = RemoteException(FailureKind.CHANGED, "The file changed on the server.")
        assertEquals(FailureKind.CHANGED, kind(RuntimeException("wrapper", own)))
    }

    @Test fun unknownThingsKeepTheirWords() {
        val f = RemoteErrors.map(IllegalStateException("something odd"))
        assertEquals(FailureKind.FAILED, f.kind)
        assertEquals("something odd", f.message)
        assertFalse(f.canRetry)
    }

    @Test fun hostNameIsUsedInTheWords() {
        assertTrue("files.example.org" in RemoteErrors.map(ConnectException("Connection refused"), "files.example.org").message)
    }
}
