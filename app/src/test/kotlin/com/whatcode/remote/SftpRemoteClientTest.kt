package com.whatcode.remote

import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files

/** Talks to a real OpenSSH server started for the test. Skipped on a computer without one. */
class SftpRemoteClientTest {

    companion object {
        private var server: Process? = null
        private lateinit var dir: File
        private var port = 0

        private fun find(name: String): String? =
            (System.getenv("PATH").orEmpty().split(':') + listOf("/usr/sbin", "/data/data/com.termux/files/usr/bin"))
                .map { File(it, name) }.firstOrNull { it.canExecute() }?.absolutePath

        private fun keygen(tool: String, file: File) {
            ProcessBuilder(tool, "-q", "-t", "ed25519", "-N", "", "-f", file.path).inheritIO().start().waitFor()
        }

        @BeforeClass @JvmStatic
        fun start() {
            val sshd = find("sshd") ?: return
            val tool = find("ssh-keygen") ?: return
            dir = Files.createTempDirectory("sftp").toFile()
            keygen(tool, File(dir, "host"))
            keygen(tool, File(dir, "user"))
            File(dir, "user.pub").copyTo(File(dir, "authorized"))
            port = ServerSocket(0).use { it.localPort }
            val config = File(dir, "sshd_config")
            config.writeText(
                "Port $port\nListenAddress 127.0.0.1\nHostKey $dir/host\nAuthorizedKeysFile $dir/authorized\n" +
                    "StrictModes no\nPasswordAuthentication no\nPidFile $dir/pid\nSubsystem sftp internal-sftp\n",
            )
            server = ProcessBuilder(sshd, "-D", "-e", "-f", config.path).redirectErrorStream(true)
                .redirectOutput(File(dir, "log")).start()
            repeat(50) {
                try {
                    Socket("127.0.0.1", port).close()
                    return
                } catch (_: Exception) {
                    Thread.sleep(100)
                }
            }
        }

        @AfterClass @JvmStatic
        fun stop() {
            server?.destroy()
            if (::dir.isInitialized) dir.deleteRecursively()
        }
    }

    private fun connection() = RemoteConnection(
        "1", "local", RemoteConnection.Protocol.SFTP, "127.0.0.1", port, System.getProperty("user.name") ?: "user",
        RemoteConnection.Auth.KEY, "k",
    )

    private fun credentials() = Credentials(privateKey = File(dir, "user").readBytes())

    private fun trust(): String = try {
        SftpRemoteClient(connection(), credentials(), null).connect()
        error("An unknown host key was accepted")
    } catch (e: UntrustedServer) {
        e.identity.fingerprint
    }

    private fun text(client: RemoteClient, path: String) =
        ByteArrayOutputStream().also { client.download(path, it) }.toString("UTF-8")

    private fun failure(job: () -> Unit): FailureKind {
        try {
            job()
        } catch (e: RemoteException) {
            return e.failure.kind
        }
        fail("It worked")
        return FailureKind.FAILED
    }

    @Test
    fun hostKeyIsAskedForAndAChangeIsRefused() {
        assumeTrue(server?.isAlive == true)
        assertTrue(trust().startsWith("ssh-ed25519 SHA256:"))
        val wrong = SftpRemoteClient(connection(), credentials(), "ssh-ed25519 SHA256:other")
        assertEquals(FailureKind.HOST_KEY_CHANGED, failure { wrong.connect() })
    }

    @Test
    fun filesCanBeMadeReadChangedAndDeleted() {
        assumeTrue(server?.isAlive == true)
        val root = File(dir, "files").apply { mkdirs() }.canonicalPath
        SftpRemoteClient(connection(), credentials(), trust()).use { c ->
            c.connect()
            c.makeFolder("$root/sub")
            assertEquals(FailureKind.EXISTS, failure { c.makeFolder("$root/sub") })
            val file = "$root/sub/a *?.txt"
            c.upload(file, ByteArrayInputStream("one".toByteArray()))
            File(file).setExecutable(true)
            c.upload(file, ByteArrayInputStream("two".toByteArray()))
            assertEquals("two", text(c, file))
            assertTrue(File(file).canExecute())
            assertEquals(listOf("a *?.txt"), c.list("$root/sub").map { it.name })
            assertEquals(3L, c.stat(file)!!.size)
            assertNull(c.stat("$root/none"))
            assertEquals(FailureKind.MISSING, failure { text(c, "$root/none") })
            assertEquals(FailureKind.NOT_A_FOLDER, failure { c.list(file) })

            Files.createSymbolicLink(File(root, "link").toPath(), File(file).toPath())
            c.upload("$root/link", ByteArrayInputStream("three".toByteArray()))
            assertTrue(Files.isSymbolicLink(File(root, "link").toPath()))
            assertEquals("three", File(file).readText())

            c.rename(file, "$root/sub/b.txt")
            c.upload("$root/other", ByteArrayInputStream("x".toByteArray()))
            assertEquals(FailureKind.EXISTS, failure { c.rename("$root/other", "$root/sub/b.txt") })
            RemoteJobs.deleteTree(c, c.stat("$root/sub")!!)
            assertNull(c.stat("$root/sub"))
        }
    }

    @Test
    fun aCancelledSaveLeavesTheOldFile() {
        assumeTrue(server?.isAlive == true)
        val file = File(dir, "keep.txt").apply { writeText("old") }.canonicalPath
        SftpRemoteClient(connection(), credentials(), trust()).use { c ->
            c.connect()
            val stop = object : Transfer {
                override val cancelled get() = true
            }
            assertEquals(FailureKind.CANCELLED, failure { c.upload(file, ByteArrayInputStream(ByteArray(500_000)), stop) })
            assertEquals("old", File(file).readText())
        }
    }
}
