package com.whatcode.apk

import com.whatcode.files.TempFolder
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random

class ArchiveWriterTest {

    private val temp = TempFolder()

    @After
    fun clean() {
        temp.delete()
    }

    private val body = ByteArray(300_000) { ((it * 31) xor (it shr 7)).toByte() }

    /** A folder `project` with a few files, a nested folder, an empty file and an empty folder. Four files in all. */
    private fun makeSource(under: String = "src"): File {
        val dir = temp.folder("$under/project")
        temp.file("$under/project/readme.txt", "hello archive")
        temp.file("$under/project/empty.txt", "")
        temp.file("$under/project/sub/deep/code.kt", "fun main() {}")
        temp.folder("$under/project/emptydir")
        File(dir, "data.bin").writeBytes(body)
        return dir
    }

    private fun zstdWorks(): Boolean = try {
        ZstdCompressorOutputStream(ByteArrayOutputStream(), 1).use { it.write(1) }
        true
    } catch (_: Throwable) {
        false
    }

    /** Every file of [src] is in [out] under `project/`, byte for byte, and nothing else is. */
    private fun assertSameTree(src: File, out: File) {
        val base = src.parentFile!!
        val expected = src.walkTopDown().filter { it.isFile }.toList()
        for (file in expected) {
            val rel = file.relativeTo(base).path
            val got = File(out, rel)
            assertTrue("missing $rel", got.isFile)
            assertTrue("different $rel", file.readBytes().contentEquals(got.readBytes()))
        }
        val found = out.walkTopDown().filter { it.isFile }.count()
        assertEquals(expected.size, found)
        for (dir in src.walkTopDown().filter { it.isDirectory }) {
            assertTrue("missing folder ${dir.relativeTo(base).path}", File(out, dir.relativeTo(base).path).isDirectory)
        }
    }

    private fun roundTrip(src: File, options: ArchiveOptions, tag: String, password: String? = null) {
        val dest = File(temp.root, "arc/$tag.${options.format.extension}")
        val made = ArchiveWriter.create(listOf(src), dest, options)
        assertEquals("$tag files", 4, made.files)
        assertEquals(listOf(dest), made.outputs)
        assertTrue("$tag is empty", dest.length() > 0)
        val out = temp.folder("out/$tag")
        val sum = ArchiveBrowser.extract(dest, out, password = password)
        assertEquals("$tag error", null, sum.error)
        assertEquals("$tag extracted", 4, sum.filesExtracted)
        assertSameTree(src, out)
    }

    @Test
    fun everyFormatRoundTripsAtTheLevelsThatAreQuick() {
        val src = makeSource()
        for (format in ArchiveFormat.values()) {
            if (format == ArchiveFormat.TAR_ZSTD && !zstdWorks()) continue
            for (level in listOf(ArchiveLevel.STORE, ArchiveLevel.FASTEST, ArchiveLevel.NORMAL)) {
                roundTrip(src, ArchiveOptions(format, level), "${format.label}-${level.name}")
            }
        }
    }

    @Test
    fun theStrongestLevelsStillWorkWithinTheMemoryOfTheTest() {
        val src = makeSource()
        for (format in listOf(ArchiveFormat.ZIP, ArchiveFormat.SEVEN_Z, ArchiveFormat.TAR_XZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_GZ)) {
            for (level in listOf(ArchiveLevel.MAXIMUM, ArchiveLevel.ULTRA)) {
                roundTrip(src, ArchiveOptions(format, level), "${format.label}-${level.name}")
            }
        }
    }

    @Test
    fun zstandardRoundTripsWhereItsNativeLibraryLoads() {
        assumeTrue(zstdWorks())
        val src = makeSource()
        for (level in ArchiveLevel.values()) {
            roundTrip(src, ArchiveOptions(ArchiveFormat.TAR_ZSTD, level), "zstd-${level.name}")
        }
    }

    @Test
    fun compressingAtAHigherLevelMakesASmallerFileForTextThatRepeats() {
        val dir = temp.folder("text")
        File(dir, "t.txt").writeText("the quick brown fox jumps over the lazy dog\n".repeat(20_000))
        val stored = File(temp.root, "levels/stored.zip")
        val squeezed = File(temp.root, "levels/squeezed.zip")
        ArchiveWriter.create(listOf(dir), stored, ArchiveOptions(ArchiveFormat.ZIP, ArchiveLevel.STORE))
        ArchiveWriter.create(listOf(dir), squeezed, ArchiveOptions(ArchiveFormat.ZIP, ArchiveLevel.ULTRA))
        assertTrue(squeezed.length() * 10 < stored.length())
        val sevenStored = File(temp.root, "levels/stored.7z")
        val sevenSqueezed = File(temp.root, "levels/squeezed.7z")
        ArchiveWriter.create(listOf(dir), sevenStored, ArchiveOptions(ArchiveFormat.SEVEN_Z, ArchiveLevel.STORE))
        ArchiveWriter.create(listOf(dir), sevenSqueezed, ArchiveOptions(ArchiveFormat.SEVEN_Z, ArchiveLevel.ULTRA))
        assertTrue(sevenSqueezed.length() * 10 < sevenStored.length())
    }

    @Test
    fun aSingleFileCanBeArchivedOnItsOwn() {
        val file = temp.file("solo/note.txt", "just one file")
        for (format in listOf(ArchiveFormat.ZIP, ArchiveFormat.SEVEN_Z, ArchiveFormat.TAR_GZ)) {
            val dest = File(temp.root, "solo-out/note.${format.extension}")
            val made = ArchiveWriter.create(listOf(file), dest, ArchiveOptions(format))
            assertEquals(1, made.files)
            val out = temp.folder("solo-extract/${format.label}")
            ArchiveBrowser.extract(dest, out)
            assertEquals("just one file", File(out, "note.txt").readText())
        }
    }

    @Test
    fun zipAndSevenZipWithAPasswordNeedItToBeOpened() {
        val src = makeSource()
        val cases = listOf(
            ArchiveOptions(ArchiveFormat.ZIP, encryption = ZipEncryption.ZIP_CRYPTO, password = "s3cret"),
            ArchiveOptions(ArchiveFormat.ZIP, encryption = ZipEncryption.AES_128, password = "s3cret"),
            ArchiveOptions(ArchiveFormat.ZIP, encryption = ZipEncryption.AES_256, password = "s3cret"),
            ArchiveOptions(ArchiveFormat.SEVEN_Z, password = "s3cret"),
        )
        for ((i, base) in cases.withIndex()) {
            for (level in listOf(ArchiveLevel.STORE, ArchiveLevel.NORMAL)) {
                val options = base.copy(level = level)
                val tag = "pw$i-${level.name}"
                val dest = File(temp.root, "pw/$tag.${options.format.extension}")
                ArchiveWriter.create(listOf(src), dest, options)

                // What was typed must not be readable in the file.
                if (level == ArchiveLevel.STORE) {
                    assertFalse("$tag shows its text", String(dest.readBytes(), Charsets.ISO_8859_1).contains("hello archive"))
                }

                val none = assertThrows(PasswordException::class.java) { ArchiveBrowser.extract(dest, temp.folder("pw-none/$tag")) }
                assertFalse("$tag without a password", none.wrong)
                assertTrue("$tag left something behind", temp.folder("pw-none/$tag").walkTopDown().none { it.isFile })

                // ZipCrypto only has a one byte check, so a wrong password gets through it now and then.
                if (!(options.format == ArchiveFormat.ZIP && options.encryption == ZipEncryption.ZIP_CRYPTO)) {
                    val wrong = assertThrows(PasswordException::class.java) {
                        ArchiveBrowser.extract(dest, temp.folder("pw-wrong/$tag"), password = "nope")
                    }
                    assertTrue("$tag with a wrong password", wrong.wrong)
                    assertTrue("$tag left something behind", temp.folder("pw-wrong/$tag").walkTopDown().none { it.isFile })
                }

                val out = temp.folder("pw-out/$tag")
                val sum = ArchiveBrowser.extract(dest, out, password = "s3cret")
                assertEquals("$tag error", null, sum.error)
                assertEquals(4, sum.filesExtracted)
                assertSameTree(src, out)
            }
        }
    }

    @Test
    fun anEncryptedArchiveCanStillBeListedAndItsEntriesAreMarked() {
        val src = makeSource()
        val zip = File(temp.root, "list/a.zip")
        ArchiveWriter.create(listOf(src), zip, ArchiveOptions(ArchiveFormat.ZIP, encryption = ZipEncryption.AES_256, password = "pw"))
        assertEquals(listOf("project"), ArchiveBrowser.listFolder(zip, "", "pw").map { it.name })
        ArchiveReaders.open(zip, "pw").use { r ->
            assertEquals(emptyList<String>(), r.list().filter { !it.isDir && !it.encrypted }.map { it.name })
        }
        val seven = File(temp.root, "list/a.7z")
        ArchiveWriter.create(listOf(src), seven, ArchiveOptions(ArchiveFormat.SEVEN_Z, password = "pw"))
        assertEquals(listOf("project"), ArchiveBrowser.listFolder(seven, "", "pw").map { it.name })
        // A 7z says how each file was packed only when it is reached, so that is where the lock shows.
        ArchiveReaders.open(seven, "pw").use { r ->
            var seen = 0
            r.visit(null) { item, _ ->
                if (!item.isDir && item.size > 0) {
                    assertTrue(item.name, item.encrypted)
                    seen++
                }
                true
            }
            assertEquals(3, seen)
        }
    }

    @Test
    fun aPasswordTypedForAFormatWithoutOneIsIgnored() {
        val src = makeSource()
        val dest = File(temp.root, "tarpw/a.tar.gz")
        ArchiveWriter.create(listOf(src), dest, ArchiveOptions(ArchiveFormat.TAR_GZ, password = "ignored"))
        val out = temp.folder("tarpw-out")
        assertEquals(4, ArchiveBrowser.extract(dest, out).filesExtracted)
        assertSameTree(src, out)
    }

    @Test
    fun splitArchivesAreCutIntoPiecesAndReadBackFromTheFirstPiece() {
        val src = temp.folder("split/src")
        val noise = ByteArray(23_000_000)
        Random(7).nextBytes(noise)
        File(src, "a.bin").writeBytes(noise)
        temp.file("split/src/note.txt", "note")
        val ten = 10L * 1024 * 1024
        for (format in listOf(ArchiveFormat.ZIP, ArchiveFormat.SEVEN_Z, ArchiveFormat.TAR_GZ)) {
            val dest = File(temp.root, "split-out/${format.label}/Big.${format.extension}")
            val options = ArchiveOptions(format, ArchiveLevel.STORE, volume = ArchiveVolume.MB_10)
            val made = ArchiveWriter.create(listOf(src), dest, options)
            assertTrue("${format.label} pieces: ${made.outputs.map { it.name }}", made.outputs.size >= 3)
            val pieces = made.outputs.filter { it != dest }
            for (piece in pieces.dropLast(if (format == ArchiveFormat.ZIP) 0 else 1)) assertEquals(piece.name, ten, piece.length())
            if (format == ArchiveFormat.ZIP) {
                assertEquals(listOf("Big.z01", "Big.z02"), pieces.map { it.name }.take(2))
            } else {
                assertEquals("Big.${format.extension}.001", pieces.first().name)
                assertFalse("the whole file is gone", dest.exists())
            }
            val first = if (format == ArchiveFormat.ZIP) dest else pieces.first()
            val out = temp.folder("split-extract/${format.label}")
            val sum = ArchiveBrowser.extract(first, out)
            assertEquals(null, sum.error)
            assertEquals(2, sum.filesExtracted)
            assertTrue(noise.contentEquals(File(out, "src/a.bin").readBytes()))
            assertEquals("note", File(out, "src/note.txt").readText())
        }
    }

    @Test
    fun aStoppedJobLeavesNothingBehind() {
        val src = makeSource()
        for (format in listOf(ArchiveFormat.ZIP, ArchiveFormat.SEVEN_Z, ArchiveFormat.TAR_GZ)) {
            val dest = File(temp.root, "stop/${format.label}/a.${format.extension}")
            var calls = 0
            val made = ArchiveWriter.create(listOf(src), dest, ArchiveOptions(format), cancelled = { ++calls > 4 })
            assertTrue(made.outputs.isEmpty())
            assertFalse("${format.label} was left", dest.exists())
            assertEquals(emptyList<String>(), dest.parentFile!!.list()!!.toList())
        }
    }

    @Test
    fun aSplitJobThatIsStoppedLeavesNoPiecesBehind() {
        val src = temp.folder("splitstop/src")
        val noise = ByteArray(12_000_000)
        Random(3).nextBytes(noise)
        File(src, "a.bin").writeBytes(noise)
        for (format in listOf(ArchiveFormat.ZIP, ArchiveFormat.SEVEN_Z)) {
            val dest = File(temp.root, "splitstop-out/${format.label}/a.${format.extension}")
            val options = ArchiveOptions(format, ArchiveLevel.STORE, volume = ArchiveVolume.MB_10)
            // Let it write a good part of the archive, then stop.
            var calls = 0
            ArchiveWriter.create(listOf(src), dest, options, cancelled = { ++calls > 85 })
            assertEquals(emptyList<String>(), dest.parentFile!!.list()!!.toList())
        }
    }

    @Test
    fun theArchiveIsNeverPackedIntoItself() {
        for (format in listOf(ArchiveFormat.ZIP, ArchiveFormat.SEVEN_Z, ArchiveFormat.TAR)) {
            val src = makeSource("self-${format.label}")
            val dest = File(src, "me.${format.extension}")
            val made = ArchiveWriter.create(listOf(src), dest, ArchiveOptions(format))
            assertEquals(4, made.files)
            val names = ArchiveReaders.open(dest).use { r -> r.list().map { it.name } }
            assertTrue(names.toString(), names.none { it.endsWith("me.${format.extension}") })
        }
    }

    @Test
    fun symbolicLinksInsideAFolderAreLeftOut() {
        val src = makeSource()
        try {
            java.nio.file.Files.createSymbolicLink(File(src, "link.txt").toPath(), File(src, "readme.txt").toPath())
        } catch (_: Exception) {
            assumeTrue(false)
        }
        val dest = File(temp.root, "links/a.tar")
        val made = ArchiveWriter.create(listOf(src), dest, ArchiveOptions(ArchiveFormat.TAR))
        assertEquals(4, made.files)
        assertTrue(ArchiveReaders.open(dest).use { r -> r.list().none { it.name.endsWith("link.txt") } })
    }

    @Test
    fun progressCountsEveryByteThatWasRead() {
        val src = makeSource()
        val progress = com.whatcode.files.JobProgress()
        progress.setTotal(300_000L + 13L + 13L)
        val made = ArchiveWriter.create(listOf(src), File(temp.root, "prog/a.7z"), ArchiveOptions(ArchiveFormat.SEVEN_Z), progress = progress)
        assertEquals(300_026L, made.bytes)
        assertEquals(300_026L, progress.done)
    }

    @Test
    fun separateArchivesAreMadeForEachThingAndNamesAreNumberedWhenTaken() {
        val folder = temp.folder("sep")
        val a = temp.file("sep/a.txt", "A")
        val b = temp.folder("sep/b")
        temp.file("sep/b/inner.txt", "B")
        val options = ArchiveOptions(ArchiveFormat.ZIP, separate = true)
        val first = ArchiveWriter.createInFolder(listOf(a, b), folder, "ignored.zip", options)
        assertEquals(listOf("a.zip", "b.zip"), first.archives.map { it.name })
        assertEquals(2, first.files)
        val second = ArchiveWriter.createInFolder(listOf(a, b), folder, "ignored.zip", options)
        assertEquals(listOf("a (2).zip", "b (2).zip"), second.archives.map { it.name })
        // Without "separate" everything goes into the one archive that was named.
        val one = ArchiveWriter.createInFolder(listOf(a, b), folder, "both.7z", ArchiveOptions(ArchiveFormat.SEVEN_Z))
        assertEquals(listOf("both.7z"), one.archives.map { it.name })
        assertEquals(2, one.files)
    }

    @Test
    fun sourcesAreDeletedOnlyWhenAskedAndOnlyAfterTheArchiveIsWhole() {
        val folder = temp.folder("del")
        val a = temp.file("del/a.txt", "A")
        val kept = ArchiveWriter.createInFolder(listOf(a), folder, "a.zip", ArchiveOptions(ArchiveFormat.ZIP))
        assertFalse(kept.sourcesDeleted)
        assertTrue(a.exists())
        val gone = ArchiveWriter.createInFolder(listOf(a), folder, "b.zip", ArchiveOptions(ArchiveFormat.ZIP, deleteSources = true))
        assertTrue(gone.sourcesDeleted)
        assertFalse(a.exists())
        assertEquals("A", String(ArchiveBrowser.readEntryBytes(File(folder, "b.zip"), "a.txt")))
    }

    @Test
    fun aSeparateJobThatIsStoppedPartWayLeavesNoArchivesAndKeepsTheSources() {
        val folder = temp.folder("fail")
        val a = temp.file("fail/a.txt", "A")
        val b = temp.file("fail/b.txt", "B")
        var calls = 0
        val sum = ArchiveWriter.createInFolder(listOf(a, b), folder, "x.zip", ArchiveOptions(ArchiveFormat.ZIP, separate = true, deleteSources = true), cancelled = { ++calls > 12 })
        assertTrue(sum.archives.isEmpty())
        assertFalse(sum.sourcesDeleted)
        assertTrue(a.exists() && b.exists())
        assertEquals(listOf("a.txt", "b.txt"), folder.list()!!.sorted())
    }

    @Test
    fun entriesAreWrittenWithTheirFolderNamesAndNoLeadingSlash() {
        val src = makeSource()
        val dest = File(temp.root, "names/a.7z")
        ArchiveWriter.create(listOf(src), dest, ArchiveOptions(ArchiveFormat.SEVEN_Z))
        val names = ArchiveReaders.open(dest).use { r -> r.list().map { it.name }.sorted() }
        assertTrue(names.toString(), "project/sub/deep/code.kt" in names)
        assertTrue(names.toString(), "project/emptydir" in names)
        assertTrue(names.none { it.startsWith("/") })
        assertNotEquals(0, names.size)
    }
}
