package com.whatcode.apk

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveSplitTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val data = ByteArray(5000) { (it % 251).toByte() }

    private fun zip(): File {
        val file = File(tmp.newFolder(), "Books.zip")
        ZipOutputStream(file.outputStream()).use { out ->
            out.setLevel(0)
            out.putNextEntry(ZipEntry("a.bin"))
            out.write(data)
        }
        return file
    }

    @Test
    fun aZipIsCutAndStillReads() {
        val file = zip()
        val whole = file.readBytes()
        val pieces = ArchiveWriter.splitArchive(file, 2000L, deleteOriginal = false)
        assertTrue(file.exists())
        assertArrayEquals(whole, pieces.flatMap { it.readBytes().toList() }.toByteArray())
        ArchiveReaders.open(pieces.first()).use { reader ->
            var read = ByteArray(0)
            reader.visit(null) { _, open ->
                read = open().readBytes()
                true
            }
            assertArrayEquals(data, read)
        }
    }

    @Test
    fun theOriginalGoesOnlyWhenAsked() {
        val file = zip()
        ArchiveWriter.splitArchive(file, 2000L, deleteOriginal = true)
        assertFalse(file.exists())
    }

    @Test
    fun thePiecesJoinBackBesideTheOriginal() {
        val file = zip()
        val whole = file.readBytes()
        val pieces = ArchiveWriter.splitArchive(file, 2000L, deleteOriginal = false)
        val made = ArchiveWriter.joinPieces(pieces.first(), deletePieces = true)!!
        assertEquals("Books (2).zip", made.name)
        assertArrayEquals(whole, made.readBytes())
        assertTrue(pieces.none { it.exists() })
    }

    @Test
    fun aGapIsNotJoined() {
        val pieces = ArchiveWriter.splitArchive(zip(), 2000L, deleteOriginal = true)
        pieces[1].delete()
        assertThrows(IOException::class.java) { ArchiveWriter.joinPieces(pieces.first(), deletePieces = true) }
        assertTrue(pieces.first().exists())
    }

    @Test
    fun nothingIsWrittenOver() {
        val file = zip()
        val other = File(file.parentFile, "Books.zip.002").apply { writeText("keep") }
        assertThrows(IOException::class.java) { ArchiveWriter.splitArchive(file, 2000L, deleteOriginal = true) }
        assertEquals("keep", other.readText())
        assertTrue(file.exists())
    }

    @Test
    fun stoppingLeavesOnlyTheOriginal() {
        val file = zip()
        assertTrue(ArchiveWriter.splitArchive(file, 2000L, deleteOriginal = true, cancelled = { true }).isEmpty())
        assertEquals(listOf("Books.zip"), file.parentFile!!.list()!!.toList())
    }
}
