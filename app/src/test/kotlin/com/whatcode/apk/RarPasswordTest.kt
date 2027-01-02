package com.whatcode.apk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RarPasswordTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private var count = 0

    private val all = listOf(
        "rar4-encrypted-junrar", "rar4-only-file-content-encrypted", "rar4-password-junrar",
        "rar5-encrypted-junrar", "rar5-password-junrar",
    )

    private fun sample(name: String): File =
        tmp.newFile("sample${count++}.rar").also { f -> f.writeBytes(javaClass.getResourceAsStream("/rar/$name.rar")!!.use { it.readBytes() }) }

    @Test
    fun everySampleUnlocksWithItsPassword() {
        for (name in all) {
            val out = tmp.newFile()
            RarUnlock.unlock(listOf(sample(name)), "junrar", out)
            assertTrue(name, out.length() > 20)
            assertFalse(name, RarUnlock.namesLocked(out))
        }
    }

    @Test
    fun aWrongPasswordIsRefused() {
        // RAR 5 and locked names say so at once; a RAR 4 file with readable names only when it is read.
        for (name in listOf("rar5-encrypted-junrar", "rar5-password-junrar", "rar4-encrypted-junrar")) {
            val error = assertThrows(name, PasswordException::class.java) { RarUnlock.unlock(listOf(sample(name)), "nope", tmp.newFile()) }
            assertTrue(error.wrong)
        }
    }

    /** The expected values were made with UnRAR's own hashing code (sha1.cpp) and the salt 01..08. */
    @Test
    fun rar4KeysMatchUnRarForShortAndLongPasswords() {
        val salt = ByteArray(8) { (it + 1).toByte() }
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        for ((password, key, iv) in listOf(
            Triple("junrar", "10f4c94a0ddb868717ccfe30aaff7337", "70e0ba04d88faadad90f5a38c53984a4"),
            Triple("a long password of more than 28 characters", "bebfb48f39dfc096cbc7ed48057a73c7", "df4d2bdf5b046de59218f25de3afb601"),
        )) {
            val made = RarUnlock.keys4(password, salt)
            assertEquals(password, key, hex(made.key))
            assertEquals(password, iv, hex(made.iv))
        }
    }

    /** Needs the RAR reader built for this computer (the Tests workflow sets RAR_PATH). */
    @Test
    fun theReaderListsAndReadsLockedArchives() {
        assumeTrue(System.getProperty("rar.path") != null)
        for (name in all) {
            try {
                if (name == UNREADABLE) {
                    // Known limit: libarchive cannot unpack this one even with its password. If this fails, it can now.
                    assertThrows(name, PasswordException::class.java) {
                        ArchiveReaders.open(sample(name), "junrar").use { r -> r.visit(null) { _, open -> open().readBytes(); true } }
                    }
                } else {
                    ArchiveReaders.open(sample(name), "junrar").use { reader ->
                        var read = 0
                        reader.visit(null) { item, open ->
                            if (!item.isDir) {
                                assertEquals(name, item.size, open().readBytes().size.toLong())
                                read++
                            }
                            true
                        }
                        assertTrue(name, read > 0)
                    }
                }
                val error = assertThrows(name, PasswordException::class.java) {
                    ArchiveReaders.open(sample(name)).use { r -> r.visit(null) { _, open -> open().readBytes(); true } }
                }
                assertFalse(error.wrong)
                assertThrows(name, PasswordException::class.java) {
                    ArchiveReaders.open(sample(name), "nope").use { r -> r.visit(null) { _, open -> open().readBytes(); true } }
                }
            } catch (e: Throwable) {
                throw AssertionError("$name: $e", e)
            }
        }
    }

    private companion object {
        const val UNREADABLE = "rar4-only-file-content-encrypted"
    }
}
