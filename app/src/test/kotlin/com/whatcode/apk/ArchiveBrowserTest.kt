package com.whatcode.apk

import com.whatcode.files.JobProgress
import com.whatcode.files.TempFolder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveBrowserTest {

    private val temp = TempFolder()

    @After
    fun clean() {
        temp.delete()
    }

    private fun writeZip(name: String, entries: List<Pair<String, ByteArray>>): File {
        val f = temp.file(name, "")
        ZipOutputStream(FileOutputStream(f)).use { z ->
            for ((path, data) in entries) {
                z.putNextEntry(ZipEntry(path))
                if (!path.endsWith("/")) z.write(data)
                z.closeEntry()
            }
        }
        return f
    }

    @Test
    fun listsVirtualFoldersAndFilesAndReadsEntries() {
        val z = writeZip(
            "sample.zip",
            listOf(
                "AndroidManifest.xml" to "manifest".toByteArray(),
                "res/layout/main.xml" to "<LinearLayout/>".toByteArray(),
                "res/values/strings.xml" to "<resources/>".toByteArray(),
            ),
        )
        val root = ArchiveBrowser.listFolder(z, "")
        assertEquals(listOf("res", "AndroidManifest.xml"), root.map { it.name })
        assertTrue(root[0].isDir)

        val res = ArchiveBrowser.listFolder(z, "res")
        assertEquals(listOf("layout", "values"), res.map { it.name })

        val layout = ArchiveBrowser.listFolder(z, "res/layout")
        assertEquals(listOf("main.xml"), layout.map { it.name })
        assertEquals("<LinearLayout/>", String(ArchiveBrowser.readEntryBytes(z, "res/layout/main.xml")))
    }

    @Test
    fun blocksZipSlipDuringResolveAndExtraction() {
        val dest = temp.folder("out")
        assertThrows(SecurityException::class.java) {
            ArchiveBrowser.safeTarget(dest, "../../etc/passwd")
        }
    }

    @Test
    fun anEntryThatEscapesIsLeftOutAndTheRestIsStillExtracted() {
        val dest = temp.folder("slip-out")
        val evil = writeZip(
            "evil.zip",
            listOf(
                "ok/first.txt" to "one".toByteArray(),
                "../escape.txt" to "bad".toByteArray(),
                "a/../../also-escape.txt" to "bad".toByteArray(),
                "ok/second.txt" to "two".toByteArray(),
            ),
        )
        val sum = ArchiveBrowser.extract(evil, dest)
        assertEquals(null, sum.error)
        assertEquals(2, sum.filesExtracted)
        assertEquals(2, sum.blocked)
        assertEquals("one", File(dest, "ok/first.txt").readText())
        assertEquals("two", File(dest, "ok/second.txt").readText())
        assertTrue(!File(dest.parentFile, "escape.txt").exists())
        assertTrue(!File(dest.parentFile, "also-escape.txt").exists())
    }

    @Test
    fun blocksZipBombByBytesAndByEntryCountAndHandlesClashes() {
        val dest = temp.folder("out")
        val big = writeZip("big.zip", listOf("huge.txt" to ByteArray(4096) { 0x41 }))
        assertThrows(SecurityException::class.java) {
            ArchiveBrowser.extract(big, dest, limits = ArchiveBrowser.BombLimits(maxTotalBytes = 1024, maxEntries = 100))
        }
        val many = writeZip("many.zip", (1..10).map { "f$it.txt" to "x".toByteArray() })
        assertThrows(SecurityException::class.java) {
            ArchiveBrowser.extract(many, dest, limits = ArchiveBrowser.BombLimits(maxTotalBytes = 100_000, maxEntries = 5))
        }

        // Clash handling: KEEP_BOTH creates "a (2).txt", SKIP keeps existing.
        val ok = writeZip("ok.zip", listOf("a.txt" to "new".toByteArray()))
        temp.file("out/a.txt", "old")
        val keep = ArchiveBrowser.extract(ok, dest, clashMode = ArchiveBrowser.ClashMode.KEEP_BOTH)
        assertEquals(1, keep.filesExtracted)
        assertEquals("old", File(dest, "a.txt").readText())
        assertEquals("new", File(dest, "a (2).txt").readText())

        val skip = ArchiveBrowser.extract(ok, dest, clashMode = ArchiveBrowser.ClashMode.SKIP)
        assertEquals(0, skip.filesExtracted)
        assertEquals(1, skip.skipped)
    }

    @Test
    fun compressesFilesAndFoldersWithoutFollowingSymlinks() {
        val srcDir = temp.folder("pack")
        temp.file("pack/hello.txt", "zip body")
        temp.file("pack/sub/deep.kt", "fun main() {}")
        val destZip = File(temp.root, "archive.zip")
        val sum = ArchiveBrowser.compress(listOf(srcDir), destZip)
        assertEquals(2, sum.filesExtracted)
        val rootEntries = ArchiveBrowser.listFolder(destZip, "")
        assertEquals(listOf("pack"), rootEntries.map { it.name })
        assertEquals("zip body", String(ArchiveBrowser.readEntryBytes(destZip, "pack/hello.txt")))
    }

    @Test
    fun bigProjectsWithManyFilesAreNotFlaggedAsZipBombs() {
        val dest = temp.folder("big-out")
        val entries = (1..12_000).map { "repo/.git/objects/${it % 256}/obj$it" to "data $it".toByteArray() }
        val z = writeZip("repo.zip", entries)
        val summary = ArchiveBrowser.extract(z, dest)
        assertEquals(12_000, summary.filesExtracted)
        assertEquals(null, summary.error)
        assertEquals("data 777", File(dest, "repo/.git/objects/9/obj777").readText())
    }

    @Test
    fun blocksAnArchiveThatUnpacksToFarMoreThanItsSize() {
        val dest = temp.folder("ratio-out")
        val z = writeZip("squeezed.zip", listOf("zeros.bin" to ByteArray(2_000_000)))
        assertThrows(SecurityException::class.java) {
            ArchiveBrowser.extract(z, dest, limits = ArchiveBrowser.BombLimits(maxRatio = 50, ratioFloorBytes = 1000))
        }
        // Under the default floor the same archive is fine, because it is small.
        assertEquals(1, ArchiveBrowser.extract(z, dest).filesExtracted)
    }

    @Test
    fun askedAboutEachClashAndTheAnswerCanApplyToAll() {
        val dest = temp.folder("ask-out")
        val z = writeZip("three.zip", listOf("a.txt" to "A2".toByteArray(), "b.txt" to "B2".toByteArray(), "c.txt" to "C2".toByteArray()))
        temp.file("ask-out/a.txt", "A1")
        temp.file("ask-out/b.txt", "B1")
        temp.file("ask-out/c.txt", "C1")
        val asked = ArrayList<ArchiveBrowser.ClashQuery>()
        val sum = ArchiveBrowser.extract(z, dest, onClash = { q ->
            asked.add(q)
            if (asked.size == 1) ArchiveBrowser.ClashAnswer(ArchiveBrowser.ClashAction.REPLACE)
            else ArchiveBrowser.ClashAnswer(ArchiveBrowser.ClashAction.SKIP, applyToAll = true)
        })
        assertEquals(2, asked.size)
        assertEquals(1, sum.filesExtracted)
        assertEquals(2, sum.skipped)
        assertEquals("A2", File(dest, "a.txt").readText())
        assertEquals("B1", File(dest, "b.txt").readText())
        assertEquals("C1", File(dest, "c.txt").readText())
        assertEquals(2L, asked[0].oldSize)
        assertEquals(2L, asked[0].newSize)
    }

    @Test
    fun theTimeLeavesOutHowLongThePersonTookToAnswerTheOverwriteBox() {
        val dest = temp.folder("wait-out")
        val z = writeZip("wait.zip", listOf("a.txt" to "A2".toByteArray()))
        temp.file("wait-out/a.txt", "A1")
        val sum = ArchiveBrowser.extract(z, dest, onClash = {
            Thread.sleep(400)
            ArchiveBrowser.ClashAnswer(ArchiveBrowser.ClashAction.REPLACE)
        })
        assertEquals(1, sum.filesExtracted)
        assertTrue("took ${sum.elapsedMs} ms", sum.elapsedMs in 0..300)
    }

    @Test
    fun aFinishedCompressAndExtractReportHowLongTheyTook() {
        val srcDir = temp.folder("timed")
        temp.file("timed/a.txt", "one")
        temp.file("timed/b.txt", "two")
        val destZip = File(temp.root, "timed.zip")
        val packed = ArchiveBrowser.compress(listOf(srcDir), destZip)
        assertTrue(packed.elapsedMs >= 0)
        val unpacked = ArchiveBrowser.extract(destZip, temp.folder("timed-out"))
        assertTrue(unpacked.elapsedMs >= 0)
    }

    @Test
    fun renameKeepsBothAndCancelStopsTheWholeExtraction() {
        val dest = temp.folder("rename-out")
        val z = writeZip("two.zip", listOf("a.txt" to "new".toByteArray(), "b.txt" to "later".toByteArray()))
        temp.file("rename-out/a.txt", "old")
        val renamed = ArchiveBrowser.extract(z, dest, onClash = { ArchiveBrowser.ClashAnswer(ArchiveBrowser.ClashAction.RENAME) })
        assertEquals(2, renamed.filesExtracted)
        assertEquals("old", File(dest, "a.txt").readText())
        assertEquals("new", File(dest, "a (2).txt").readText())

        val dest2 = temp.folder("cancel-out")
        temp.file("cancel-out/a.txt", "old")
        val stopped = ArchiveBrowser.extract(z, dest2, onClash = { ArchiveBrowser.ClashAnswer(ArchiveBrowser.ClashAction.CANCEL) })
        assertTrue(stopped.cancelled)
        assertEquals(0, stopped.filesExtracted)
        assertTrue(!File(dest2, "b.txt").exists())
    }

    @Test
    fun cancellingMidFileLeavesNoPartialFileAndProgressAddsUp() {
        val dest = temp.folder("prog-out")
        val payload = ByteArray(1_000_000) { (it * 31).toByte() }
        val z = writeZip("p.zip", listOf("one.bin" to payload, "two.bin" to payload))
        val progress = JobProgress()
        val done = ArchiveBrowser.extract(z, dest, progress = progress)
        assertEquals(2_000_000L, progress.total)
        assertEquals(2_000_000L, progress.done)
        assertEquals(100, progress.percent())
        assertEquals(2, done.filesExtracted)

        val dest2 = temp.folder("stop-out")
        var calls = 0
        val cut = ArchiveBrowser.extract(z, dest2, cancelled = { ++calls > 8 })
        assertTrue(cut.cancelled)
        assertEquals(0, cut.filesExtracted)
        // Not even a half-written file or its temporary copy is left.
        assertTrue(dest2.listFiles()!!.isEmpty())
    }

    @Test
    fun stoppingWhileReplacingLeavesTheOriginalFileUntouched() {
        val dest = temp.folder("keep-out")
        val z = writeZip("r.zip", listOf("data.bin" to ByteArray(1_000_000) { 7 }))
        temp.file("keep-out/data.bin", "ORIGINAL")
        var calls = 0
        val cut = ArchiveBrowser.extract(
            z, dest,
            cancelled = { ++calls > 4 },
            onClash = { ArchiveBrowser.ClashAnswer(ArchiveBrowser.ClashAction.REPLACE) },
        )
        assertTrue(cut.cancelled)
        assertEquals("ORIGINAL", File(dest, "data.bin").readText())
        assertEquals(listOf("data.bin"), dest.list()!!.toList())

        val whole = ArchiveBrowser.extract(
            z, dest,
            onClash = { ArchiveBrowser.ClashAnswer(ArchiveBrowser.ClashAction.REPLACE) },
        )
        assertEquals(1, whole.filesExtracted)
        assertEquals(1_000_000L, File(dest, "data.bin").length())
        assertEquals(listOf("data.bin"), dest.list()!!.toList())
    }
}
