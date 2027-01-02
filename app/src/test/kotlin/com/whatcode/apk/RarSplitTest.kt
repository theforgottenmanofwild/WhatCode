package com.whatcode.apk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.CRC32

class RarSplitTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val sets = listOf("stored" to 3, "test-documents" to 3)

    private fun resource(name: String) = javaClass.getResourceAsStream("/rar/$name")!!.use { it.readBytes() }

    private fun parts(set: String, count: Int): List<File> {
        val dir = tmp.newFolder()
        return (1..count).map { n -> File(dir, "$set.part$n.rar").apply { writeBytes(resource("$set.part$n.rar")) } }
    }

    @Test
    fun thePartsAreFoundFromAnyOfThem() {
        val files = parts("stored", 3)
        assertEquals(files, RarUnlock.volumes(files[0]))
        assertEquals(files, RarUnlock.volumes(files[2]))
        assertTrue(RarUnlock.isPart(files[0]))
    }

    @Test
    fun theOlderPartNamesAreFoundToo() {
        val dir = tmp.newFolder()
        val files = listOf("a.rar", "a.r00", "a.r01").map { File(dir, it).apply { writeText("x") } }
        assertEquals(files, RarUnlock.volumes(files[0]))
    }

    @Test
    fun thePartsJoinIntoOneArchive() {
        for ((set, count) in sets) {
            val out = tmp.newFile()
            RarUnlock.unlock(parts(set, count), "", out)
            assertFalse(set, RarUnlock.isPart(out))
        }
    }

    @Test
    fun aMissingPartIsSaid() {
        for ((set, count) in sets) {
            val some = parts(set, count).dropLast(1)
            val error = assertThrows(set, IOException::class.java) { RarUnlock.unlock(some, "", tmp.newFile()) }
            assertTrue(error.message.orEmpty(), error.message.orEmpty().contains("missing"))
        }
    }

    /** A real RAR 4 set in two parts with a password (made with RAR 6), holding one stored text file. */
    @Test
    fun aLockedRar4SetJoinsAndDecrypts() {
        val files = parts("locked4", 2)
        val out = tmp.newFile()
        assertTrue(RarUnlock.unlock(files, "junrar", out).decrypted)
        assertFalse(RarUnlock.isPart(out))
        // The file is stored, so its text is there in the clear in the joined copy.
        assertTrue(String(out.readBytes(), Charsets.ISO_8859_1).contains("split and locked. ".repeat(60)))
    }

    @Test
    fun aLockedRar4SetWithoutItsPasswordIsJoinedAsItIs() {
        val out = tmp.newFile()
        assertFalse(RarUnlock.unlock(parts("locked4", 2), "", out).decrypted)
    }

    /** No RAR 5 split set with a password is at hand, so the one file of a real locked RAR 5 is cut in two here. */
    @Test
    fun aLockedFileCutInTwoPartsOpens() {
        val whole = tmp.newFile("whole.rar").apply { writeBytes(resource("rar5-password-junrar.rar")) }
        val expected = tmp.newFile()
        RarUnlock.unlock(listOf(whole), "junrar", expected)
        val joined = tmp.newFile()
        assertTrue(RarUnlock.unlock(cutInTwo(whole.readBytes()), "junrar", joined).decrypted)
        // The main blocks differ, as the cut parts are given a plainer one. All that follows must match.
        assertTrue(afterMain(expected.readBytes()).contentEquals(afterMain(joined.readBytes())))
    }

    /** Skips the signature and the main block: its checksum, a one-byte size and that many bytes. */
    private fun afterMain(archive: ByteArray) = archive.copyOfRange(13 + archive[12], archive.size)

    private fun cutInTwo(archive: ByteArray): List<File> {
        var at = 8
        fun vint(): Long {
            var value = 0L
            var shift = 0
            do {
                val next = archive[at++].toInt() and 0xFF
                value = value or ((next and 0x7F).toLong() shl shift)
                shift += 7
            } while (next and 0x80 != 0)
            return value
        }

        fun encode(value: Long): ByteArray {
            val out = ByteArrayOutputStream()
            var rest = value
            do {
                out.write((rest and 0x7F).toInt() or if (rest ushr 7 != 0L) 0x80 else 0)
                rest = rest ushr 7
            } while (rest != 0L)
            return out.toByteArray()
        }

        fun block(header: ByteArray): ByteArray {
            val sized = encode(header.size.toLong()) + header
            val crc = CRC32().apply { update(sized) }.value
            return ByteArray(4) { (crc ushr (it * 8)).toByte() } + sized
        }

        val signature = archive.copyOf(8)
        val main = block(byteArrayOf(1, 0, 1))
        val dir = tmp.newFolder()
        while (at < archive.size) {
            at += 4
            val size = vint().toInt()
            val end = at + size
            val type = vint()
            val flags = vint()
            val extraSize = if (flags and 1L != 0L) vint() else 0L
            val dataSize = if (flags and 2L != 0L) vint() else 0L
            if (type == 2L) {
                val rest = archive.copyOfRange(at, end)
                val data = archive.copyOfRange(end, end + dataSize.toInt())
                val half = data.size / 2
                fun part(number: Int, split: Long, piece: ByteArray): File {
                    var header = encode(2) + encode(flags or split or 2L)
                    if (flags and 1L != 0L) header += encode(extraSize)
                    header += encode(piece.size.toLong()) + rest
                    val endBlock = block(byteArrayOf(5, 0, if (number == 1) 1 else 0))
                    return File(dir, "cut.part$number.rar").apply { writeBytes(signature + main + block(header) + piece + endBlock) }
                }
                return listOf(part(1, 0x10L, data.copyOf(half)), part(2, 0x08L, data.copyOfRange(half, data.size)))
            }
            at = end + dataSize.toInt()
        }
        error("no file in the sample")
    }

    /** Needs the RAR reader built for this computer (the Tests workflow sets RAR_PATH). */
    @Test
    fun theReaderReadsSplitArchives() {
        assumeTrue(System.getProperty("rar.path") != null)
        for ((set, count) in sets) {
            ArchiveReaders.open(parts(set, count)[0]).use { reader ->
                var read = 0
                reader.visit(null) { item, open ->
                    if (!item.isDir) {
                        assertEquals(set, item.size, open().readBytes().size.toLong())
                        read++
                    }
                    true
                }
                assertTrue(set, read > 0)
            }
        }
    }
}
