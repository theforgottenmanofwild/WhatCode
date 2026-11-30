package com.whatcode.remote

import com.whatcode.remote.RemoteConnection.Auth
import com.whatcode.remote.RemoteConnection.Field
import com.whatcode.remote.RemoteConnection.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteConnectionTest {

    private fun sftp() = RemoteConnection("1", "Server", Protocol.SFTP, "example.com", 22, "me")

    @Test
    fun aGoodConnectionHasNoProblems() {
        assertTrue(sftp().problems().isEmpty())
    }

    @Test
    fun findsEachProblemByField() {
        fun fields(c: RemoteConnection) = c.problems().map { it.field }
        assertEquals(listOf(Field.NAME), fields(sftp().copy(name = " ")))
        assertEquals(listOf(Field.HOST), fields(sftp().copy(host = "")))
        assertEquals(listOf(Field.HOST), fields(sftp().copy(host = "ftp://x")))
        assertEquals(listOf(Field.PORT), fields(sftp().copy(port = 0)))
        assertEquals(listOf(Field.PORT), fields(sftp().copy(port = 70000)))
        assertEquals(listOf(Field.USER), fields(sftp().copy(user = "")))
        assertEquals(listOf(Field.START_FOLDER), fields(sftp().copy(startFolder = "home")))
        assertEquals(listOf(Field.KEY), fields(sftp().copy(auth = Auth.KEY)))
        assertTrue(fields(sftp().copy(auth = Auth.KEY, keyId = "k")).isEmpty())
    }

    @Test
    fun ftpMayHaveNoUserButNotUseKeys() {
        val ftp = RemoteConnection("2", "Old", Protocol.FTP, "1.2.3.4", 21, "")
        assertTrue(ftp.problems().isEmpty())
        assertEquals(listOf(Field.AUTH), ftp.copy(auth = Auth.KEY, keyId = "k").problems().map { it.field })
    }

    @Test
    fun implicitTlsBelongsToFtpsOnly() {
        assertEquals(listOf(Field.AUTH), sftp().copy(implicitTls = true).problems().map { it.field })
        val ftps = RemoteConnection("3", "S", Protocol.FTPS, "h.example", 990, "me", implicitTls = true)
        assertTrue(ftps.problems().isEmpty())
    }

    @Test
    fun checksHosts() {
        assertTrue(RemoteConnection.validHost("example.com"))
        assertTrue(RemoteConnection.validHost("192.168.0.5"))
        assertTrue(RemoteConnection.validHost("fe80::1"))
        assertFalse(RemoteConnection.validHost("a b"))
        assertFalse(RemoteConnection.validHost("a..b"))
        assertFalse(RemoteConnection.validHost("-a.com"))
        assertFalse(RemoteConnection.validHost("host/path"))
    }

    @Test
    fun usualPorts() {
        assertEquals(21, RemoteConnection.defaultPort(Protocol.FTP))
        assertEquals(21, RemoteConnection.defaultPort(Protocol.FTPS))
        assertEquals(990, RemoteConnection.defaultPort(Protocol.FTPS, implicitTls = true))
        assertEquals(22, RemoteConnection.defaultPort(Protocol.SSH))
        assertTrue(RemoteConnection.isUsualPort(990))
        assertFalse(RemoteConnection.isUsualPort(2222))
    }

    @Test
    fun warnsAboutPlainFtpOnly() {
        assertNotNull(RemoteConnection.plainWarning(sftp().copy(protocol = Protocol.FTP)))
        assertNull(RemoteConnection.plainWarning(sftp()))
    }

    @Test
    fun summarizes() {
        assertEquals("SFTP me@example.com:22", RemoteConnection.summary(sftp()))
        assertEquals("FTP [fe80::1]:21", RemoteConnection.summary(sftp().copy(protocol = Protocol.FTP, host = "fe80::1", user = "", port = 21)))
    }
}
