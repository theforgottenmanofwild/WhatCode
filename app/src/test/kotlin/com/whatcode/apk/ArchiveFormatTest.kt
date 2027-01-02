package com.whatcode.apk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveFormatTest {

    @Test
    fun theFormatsComeInTheOrderOfTheArchiveFormatList() {
        assertEquals(
            listOf("7z", "zip", "tar", "tar.bz2", "tar.gz", "tar.xz", "tar.lz4", "tar.zstd"),
            ArchiveFormat.values().map { it.label },
        )
        assertEquals("tar.zst", ArchiveFormat.TAR_ZSTD.extension)
    }

    @Test
    fun onlyZipAndSevenZipTakeAPasswordAndOnlyZipChoosesHowToEncrypt() {
        assertEquals(listOf(ArchiveFormat.SEVEN_Z, ArchiveFormat.ZIP), ArchiveFormat.values().filter { it.canEncrypt })
        assertEquals(listOf(ArchiveFormat.ZIP), ArchiveFormat.values().filter { it.choosesEncryption })
        assertEquals(6, ArchiveFormat.values().count { it.isTar })
        assertFalse(ArchiveFormat.TAR.hasLevels)
        assertTrue(ArchiveFormat.TAR_XZ.hasLevels)
    }

    @Test
    fun anArchiveIsEncryptedOnlyWhenItsFormatCanAndAPasswordIsTyped() {
        assertTrue(ArchiveOptions(ArchiveFormat.ZIP, password = "x").encrypts)
        assertTrue(ArchiveOptions(ArchiveFormat.SEVEN_Z, password = "x").encrypts)
        assertFalse(ArchiveOptions(ArchiveFormat.ZIP, password = "").encrypts)
        assertFalse(ArchiveOptions(ArchiveFormat.TAR_GZ, password = "x").encrypts)
    }

    @Test
    fun detectsWhatAnArchiveIsFromItsName() {
        assertEquals(ArchiveKind.ZIP, ArchiveNames.detect("a.zip")?.kind)
        assertEquals(ArchiveKind.ZIP, ArchiveNames.detect("app.APK")?.kind)
        assertEquals(ArchiveKind.SEVEN_Z, ArchiveNames.detect("a.7z")?.kind)
        assertEquals(ArchiveKind.RAR, ArchiveNames.detect("a.rar")?.kind)
        assertEquals(ArchiveKind.CPIO, ArchiveNames.detect("a.cpio")?.kind)
        assertEquals(ArchiveKind.AR, ArchiveNames.detect("libx.ar")?.kind)
        assertEquals(ArchiveKind.ARJ, ArchiveNames.detect("a.arj")?.kind)
        val tgz = ArchiveNames.detect("Books.TAR.GZ")!!
        assertEquals(ArchiveKind.TAR, tgz.kind)
        assertEquals(Packing.GZIP, tgz.packing)
        assertEquals(Packing.BZIP2, ArchiveNames.detect("a.tbz2")?.packing)
        assertEquals(Packing.XZ, ArchiveNames.detect("a.tar.xz")?.packing)
        assertEquals(Packing.ZSTD, ArchiveNames.detect("a.tar.zst")?.packing)
        assertEquals(Packing.ZSTD, ArchiveNames.detect("a.tar.zstd")?.packing)
        assertEquals(Packing.LZ4, ArchiveNames.detect("a.tar.lz4")?.packing)
        assertEquals(Packing.NONE, ArchiveNames.detect("a.tar")?.packing)
        val single = ArchiveNames.detect("notes.txt.gz")!!
        assertEquals(ArchiveKind.SINGLE, single.kind)
        assertEquals(Packing.GZIP, single.packing)
        assertNull(ArchiveNames.detect("readme.txt"))
        assertNull(ArchiveNames.detect("archive"))
        assertTrue(ArchiveNames.isArchive("a.7z"))
    }

    @Test
    fun aNumberedPieceCountsOnlyForTheFormatsThatAreWrittenInPieces() {
        val seven = ArchiveNames.detect("Books.7z.001")!!
        assertEquals(ArchiveKind.SEVEN_Z, seven.kind)
        assertTrue(seven.volume)
        val tar = ArchiveNames.detect("Books.tar.gz.002")!!
        assertEquals(ArchiveKind.TAR, tar.kind)
        assertTrue(tar.volume)
        assertTrue(ArchiveNames.detect("Books.zip.001")!!.volume)
        assertTrue(ArchiveNames.detect("Books.rar.001")!!.volume)
        assertNull(ArchiveNames.detect("Books.001"))
        assertFalse(ArchiveNames.detect("Books.7z")!!.volume)
    }

    @Test
    fun stemDropsTheEndingThatMakesANameAnArchive() {
        assertEquals("Books", ArchiveNames.stem("Books.zip"))
        assertEquals("Books", ArchiveNames.stem("Books.tar.gz"))
        assertEquals("Books", ArchiveNames.stem("Books.tar.zst"))
        assertEquals("Books", ArchiveNames.stem("Books.7z.001"))
        assertEquals("notes.txt", ArchiveNames.stem("notes.txt.gz"))
        assertEquals("Books", ArchiveNames.stem("Books"))
        assertEquals(".zip", ArchiveNames.stem(".zip"))
    }

    @Test
    fun retargetSwapsTheEndingForTheOneOfTheFormat() {
        assertEquals("Books.7z", ArchiveNames.retarget("Books.zip", ArchiveFormat.SEVEN_Z))
        assertEquals("Books.tar.zst", ArchiveNames.retarget("Books", ArchiveFormat.TAR_ZSTD))
        assertEquals("Books.tar.gz", ArchiveNames.retarget("Books.tar.xz", ArchiveFormat.TAR_GZ))
        assertEquals("Books.zip", ArchiveNames.retarget("  Books.7z ", ArchiveFormat.ZIP))
        assertEquals("", ArchiveNames.retarget("   ", ArchiveFormat.ZIP))
    }

    @Test
    fun theNamesOfThePiecesOfASplitArchive() {
        assertEquals("Books.z01", ArchiveNames.firstPiece("Books.zip", ArchiveFormat.ZIP))
        assertEquals("Books.7z.001", ArchiveNames.firstPiece("Books.7z", ArchiveFormat.SEVEN_Z))
        assertEquals("Books.tar.gz.001", ArchiveNames.firstPiece("Books.tar.gz", ArchiveFormat.TAR_GZ))
        assertEquals("Books.7z.012", ArchiveNames.piece("Books.7z", 12))
    }

    @Test
    fun aNewArchiveGetsANumberWhenItsNameIsTaken() {
        assertEquals("Books.zip", ArchiveNames.unique("Books.zip", ArchiveFormat.ZIP, false) { false })
        val taken = setOf("Books.zip", "Books (2).zip")
        assertEquals("Books (3).zip", ArchiveNames.unique("Books.zip", ArchiveFormat.ZIP, false) { it in taken })
        // A split archive also needs the name of its first piece to be free.
        assertEquals("Books (2).zip", ArchiveNames.unique("Books.zip", ArchiveFormat.ZIP, true) { it == "Books.z01" })
        assertEquals("Books (2).tar.gz", ArchiveNames.unique("Books.tar.gz", ArchiveFormat.TAR_GZ, false) { it == "Books.tar.gz" })
    }

    @Test
    fun everyLevelBecomesAScaleThatGrowsWithTheLevel() {
        val levels = ArchiveLevel.values().toList()
        assertEquals(listOf(0, 1, 3, 6, 8, 9), levels.map { ArchiveLevels.deflate(it) })
        assertEquals(listOf(0, 1, 3, 5, 7, 9), levels.map { ArchiveLevels.lzmaPreset(it) })
        assertEquals(listOf(1, 1, 3, 6, 8, 9), levels.map { ArchiveLevels.bzip2Block(it) })
        assertEquals(listOf(1, 1, 3, 6, 12, 19), levels.map { ArchiveLevels.zstd(it) })
        assertEquals(listOf("No compression", "Fastest", "Fast", "Normal", "Maximum", "Ultra"), levels.map { it.label })
    }

    @Test
    fun lzmaFallsBackToThePresetThatFitsInTheMemoryThereIs() {
        assertEquals(9, ArchiveLevels.fitLzma(9, Long.MAX_VALUE))
        assertEquals(0, ArchiveLevels.fitLzma(9, 0L))
        val small = ArchiveLevels.fitLzma(9, 128L * 1024 * 1024)
        assertTrue("preset $small", small in 1..8)
        assertTrue(ArchiveLevels.fitLzma(5, 64L * 1024 * 1024) <= 5)
    }

    @Test
    fun theVolumeSizesAreWhatTheirLabelsSay() {
        assertEquals(0L, ArchiveVolume.NONE.bytes)
        assertEquals(10L * 1024 * 1024, ArchiveVolume.MB_10.bytes)
        assertEquals(1024L * 1024 * 1024, ArchiveVolume.GB_1.bytes)
        assertTrue(ArchiveVolume.FAT32.bytes < 4L * 1024 * 1024 * 1024)
    }

    @Test
    fun zipEncryptionsAreNamedLikeTheOnesOfZArchiverAndTheEncryptionFieldDefaultsToTheStrongest() {
        assertEquals(
            listOf("Data (ZipCrypto)", "Data (AES-128)", "Data (AES-256)"),
            ZipEncryption.values().map { it.label },
        )
        assertEquals(ZipEncryption.AES_256, ArchiveOptions().encryption)
    }

    @Test
    fun theBoxFirstCallsTheArchiveAfterTheOneThingPickedOrTheFolder() {
        val zip = ArchiveFormat.ZIP
        assertEquals("Books.zip", ArchiveNames.suggest(listOf("Books" to true), "emulated", zip))
        assertEquals("my.project.7z", ArchiveNames.suggest(listOf("my.project" to true), "emulated", ArchiveFormat.SEVEN_Z))
        assertEquals("notes.tar.gz", ArchiveNames.suggest(listOf("notes.txt" to false), "emulated", ArchiveFormat.TAR_GZ))
        assertEquals(".bashrc.zip", ArchiveNames.suggest(listOf(".bashrc" to false), "home", zip))
        assertEquals("Downloads.tar.zst", ArchiveNames.suggest(listOf("a" to false, "b" to true), "Downloads", ArchiveFormat.TAR_ZSTD))
        assertEquals("archive.zip", ArchiveNames.suggest(listOf("a" to false, "b" to false), "", zip))
    }

    @Test
    fun changingTheFormatSwapsTheEndingOfTheNameTyped() {
        assertEquals("Books.7z", ArchiveNames.retarget("Books.zip", ArchiveFormat.SEVEN_Z))
        assertEquals("Books.tar.xz", ArchiveNames.retarget("Books.tar.gz", ArchiveFormat.TAR_XZ))
        assertEquals("my notes.zip", ArchiveNames.retarget("my notes", ArchiveFormat.ZIP))
        assertEquals("", ArchiveNames.retarget("  ", ArchiveFormat.ZIP))
    }

    @Test
    fun rarIsKnownByItsName() {
        assertEquals(ArchiveKind.RAR, ArchiveNames.detect("Books.RAR")?.kind)
        assertEquals("Books", ArchiveNames.stem("Books.rar"))
    }
}
