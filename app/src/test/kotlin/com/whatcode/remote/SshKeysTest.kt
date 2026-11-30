package com.whatcode.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SshKeysTest {

    private val keygen: String? =
        (System.getenv("PATH").orEmpty().split(':') + "/data/data/com.termux/files/usr/bin")
            .map { File(it, "ssh-keygen") }.firstOrNull { it.canExecute() }?.absolutePath

    /** Runs ssh-keygen and returns what it printed. */
    private fun run(vararg args: String): String {
        val p = ProcessBuilder(listOf(keygen!!) + args).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        assertEquals(out, 0, p.waitFor())
        return out
    }

    private fun file(bytes: ByteArray): File = Files.createTempFile("key", "").toFile().apply {
        writeBytes(bytes)
        setReadable(false, false)
        setReadable(true, true)
        deleteOnExit()
    }

    @Test
    fun madeKeysAreReadByOpenSshAndCanBeImported() {
        for (type in SshKeys.Type.values()) {
            val key = SshKeys.generate(type, "me@phone")
            val again = SshKeys.import(key.privateKey, null, "me@phone")
            assertEquals(key.publicLine, again.publicLine)
            assertNull(again.passphrase)
            if (keygen != null) {
                val path = file(key.privateKey).path
                assertEquals(key.publicLine.split(' ').take(2), run("-y", "-f", path).trim().split(' ').take(2))
                assertTrue(SshKeys.fingerprint(key.publicLine) in run("-l", "-f", path))
            }
        }
    }

    @Test
    fun aLockedKeyNeedsItsPassphrase() {
        assumeTrue(keygen != null)
        val dir = Files.createTempDirectory("locked").toFile()
        val path = File(dir, "k")
        run("-q", "-t", "ed25519", "-N", "open sesame", "-f", path.path)
        val data = path.readBytes()
        for (wrong in listOf(null, "no")) {
            val failed = runCatching { SshKeys.import(data, wrong, "c") }.exceptionOrNull() as RemoteException
            assertEquals(FailureKind.KEY_PROBLEM, failed.failure.kind)
        }
        val key = SshKeys.import(data, "open sesame", "c")
        assertEquals("open sesame", key.passphrase)
        assertEquals(File(dir, "k.pub").readText().split(' ')[1], key.publicLine.split(' ')[1])
        dir.deleteRecursively()
    }

    @Test
    fun otherFilesAreRefused() {
        for (text in listOf("ssh-ed25519 AAAA me", "hello", "")) {
            assertTrue(runCatching { SshKeys.import(text.toByteArray(), null, "c") }.exceptionOrNull() is RemoteException)
        }
    }
}
