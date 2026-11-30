package com.whatcode.apk

import com.whatcode.files.TempFolder
import org.apache.commons.compress.archivers.ar.ArArchiveEntry
import org.apache.commons.compress.archivers.ar.ArArchiveOutputStream
import org.apache.commons.compress.archivers.cpio.CpioArchiveEntry
import org.apache.commons.compress.archivers.cpio.CpioArchiveOutputStream
import org.apache.commons.compress.archivers.cpio.CpioConstants
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream

class ArchiveReadersTest {

    private val temp = TempFolder()

    @After
    fun clean() {
        temp.delete()
    }

    @Test
    fun aSingleSqueezedFileIsAnArchiveOfOneThingNamedWithoutItsEnding() {
        val makers: List<Pair<String, (FileOutputStream) -> java.io.OutputStream>> = listOf(
            "notes.txt.gz" to { o -> GZIPOutputStream(o) },
            "notes.txt.bz2" to { o -> BZip2CompressorOutputStream(o) },
            "notes.txt.xz" to { o -> XZCompressorOutputStream(o) },
        )
        for ((name, make) in makers) {
            val f = File(temp.root, "single/$name")
            f.parentFile!!.mkdirs()
            make(FileOutputStream(f)).use { it.write("squeezed text".toByteArray()) }
            assertEquals(listOf("notes.txt"), ArchiveBrowser.listFolder(f, "").map { it.name })
            val out = temp.folder("single-out/$name")
            val sum = ArchiveBrowser.extract(f, out)
            assertEquals(null, sum.error)
            assertEquals(1, sum.filesExtracted)
            assertEquals("squeezed text", File(out, "notes.txt").readText())
            assertEquals("squeezed text", String(ArchiveBrowser.readEntryBytes(f, "notes.txt")))
        }
    }

    @Test
    fun cpioAndArArchivesCanBeListedAndExtracted() {
        val cpio = File(temp.root, "old/a.cpio").also { it.parentFile!!.mkdirs() }
        CpioArchiveOutputStream(FileOutputStream(cpio)).use { o ->
            val data = "cpio body".toByteArray()
            val e = CpioArchiveEntry("dir/one.txt", data.size.toLong())
            e.mode = CpioConstants.C_ISREG.toLong() or 420L
            o.putArchiveEntry(e)
            o.write(data)
            o.closeArchiveEntry()
        }
        assertEquals(listOf("dir"), ArchiveBrowser.listFolder(cpio, "").map { it.name })
        val cpioOut = temp.folder("old-out/cpio")
        assertEquals(1, ArchiveBrowser.extract(cpio, cpioOut).filesExtracted)
        assertEquals("cpio body", File(cpioOut, "dir/one.txt").readText())

        val ar = File(temp.root, "old/lib.ar")
        ArArchiveOutputStream(FileOutputStream(ar)).use { o ->
            val data = "ar body".toByteArray()
            o.putArchiveEntry(ArArchiveEntry("member.o", data.size.toLong()))
            o.write(data)
            o.closeArchiveEntry()
        }
        assertEquals(listOf("member.o"), ArchiveBrowser.listFolder(ar, "").map { it.name })
        val arOut = temp.folder("old-out/ar")
        assertEquals(1, ArchiveBrowser.extract(ar, arOut).filesExtracted)
        assertEquals("ar body", File(arOut, "member.o").readText())
    }

    private fun tarWith(name: String, build: (TarArchiveOutputStream) -> Unit): File {
        val f = File(temp.root, "tars/$name")
        f.parentFile!!.mkdirs()
        TarArchiveOutputStream(FileOutputStream(f)).use { build(it) }
        return f
    }

    private fun TarArchiveOutputStream.addFile(name: String, text: String) {
        val bytes = text.toByteArray()
        val e = TarArchiveEntry(name)
        e.size = bytes.size.toLong()
        putArchiveEntry(e)
        write(bytes)
        closeArchiveEntry()
    }

    @Test
    fun linksInsideATarAreNeverListedOrExtracted() {
        val tar = tarWith("links.tar") { t ->
            t.addFile("real.txt", "real")
            val sym = TarArchiveEntry("sym", TarConstants.LF_SYMLINK)
            sym.linkName = "/etc/passwd"
            t.putArchiveEntry(sym)
            t.closeArchiveEntry()
            val hard = TarArchiveEntry("hard", TarConstants.LF_LINK)
            hard.linkName = "real.txt"
            t.putArchiveEntry(hard)
            t.closeArchiveEntry()
        }
        assertEquals(listOf("real.txt"), ArchiveBrowser.listFolder(tar, "").map { it.name })
        val out = temp.folder("links-out")
        val sum = ArchiveBrowser.extract(tar, out)
        assertEquals(1, sum.filesExtracted)
        assertEquals(listOf("real.txt"), out.list()!!.toList())
    }

    @Test
    fun aTarEntryThatClimbsOutOfTheFolderIsBlockedAndTheRestIsExtracted() {
        val tar = tarWith("evil.tar") { t ->
            t.addFile("good/one.txt", "one")
            t.addFile("../escape.txt", "bad")
            t.addFile("good/two.txt", "two")
        }
        val out = temp.folder("evil-out/inner")
        val sum = ArchiveBrowser.extract(tar, out)
        assertEquals(2, sum.filesExtracted)
        assertEquals(1, sum.blocked)
        assertFalse(File(out.parentFile, "escape.txt").exists())
        assertEquals("two", File(out, "good/two.txt").readText())
    }

    @Test
    fun onlyOneFolderOfAnArchiveCanBeExtracted() {
        val tar = tarWith("parts.tar") { t ->
            t.addFile("a/one.txt", "1")
            t.addFile("b/two.txt", "2")
            t.addFile("b/deep/three.txt", "3")
        }
        val out = temp.folder("parts-out")
        val sum = ArchiveBrowser.extract(tar, out, onlySubPath = "b/")
        assertEquals(2, sum.filesExtracted)
        assertEquals("2", File(out, "two.txt").readText())
        assertEquals("3", File(out, "deep/three.txt").readText())
        assertFalse(File(out, "one.txt").exists())
    }

    @Test
    fun aFileThatIsNotWhatItsNameSaysFailsWithAMessageInsteadOfCrashing() {
        val fake = temp.file("fake/broken.rar", "this is not a rar file")
        assertThrows(IOException::class.java) { ArchiveBrowser.listFolder(fake, "") }
        val badGz = temp.file("fake/broken.tar.gz", "not gzip either")
        assertThrows(IOException::class.java) { ArchiveBrowser.extract(badGz, temp.folder("fake-out")).also { if (it.error != null) throw IOException(it.error) } }
        val text = temp.file("fake/readme.txt", "plain")
        assertThrows(IOException::class.java) { ArchiveReaders.open(text) }
        assertTrue(ArchiveBrowser.isArchive("x.tar.zst"))
        assertFalse(ArchiveBrowser.isArchive("x.txt"))
    }

    @Test
    fun theNumberedPiecesOfASplitArchiveAreFoundFromTheFirst() {
        for (n in 1..3) temp.file("pieces/Big.7z.00$n", "x")
        val first = File(temp.root, "pieces/Big.7z.001")
        val type = ArchiveNames.detect(first.name)!!
        assertEquals(listOf("Big.7z.001", "Big.7z.002", "Big.7z.003"), ArchiveReaders.volumes(first, type).map { it.name })
        val whole = temp.file("pieces/Whole.7z", "x")
        assertEquals(listOf(whole), ArchiveReaders.volumes(whole, ArchiveNames.detect(whole.name)!!))
    }
}
