package com.whatcode.terminal

import com.whatcode.git.GitAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

class TarExtractorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class Entry(val name: String, val type: Char, val content: ByteArray = ByteArray(0), val link: String = "")

    private fun header(e: Entry): ByteArray {
        val h = ByteArray(512)
        e.name.toByteArray().copyInto(h, 0)
        (if (e.type == '5') "0000755\u0000" else "0000644\u0000").toByteArray().copyInto(h, 100)
        "0000000\u0000".toByteArray().copyInto(h, 108)
        "0000000\u0000".toByteArray().copyInto(h, 116)
        "%011o\u0000".format(e.content.size).toByteArray().copyInto(h, 124)
        "00000000000\u0000".toByteArray().copyInto(h, 136)
        "        ".toByteArray().copyInto(h, 148)
        h[156] = e.type.code.toByte()
        e.link.toByteArray().copyInto(h, 157)
        "ustar\u000000".toByteArray().copyInto(h, 257)
        val sum = h.sumOf { it.toInt() and 0xFF }
        "%06o\u0000 ".format(sum).toByteArray().copyInto(h, 148)
        return h
    }

    private fun tarGz(vararg entries: Entry, damage: ((ByteArray) -> Unit)? = null): ByteArray {
        val tar = ByteArrayOutputStream()
        for (e in entries) {
            tar.write(header(e))
            tar.write(e.content)
            val rem = e.content.size % 512
            if (rem != 0) tar.write(ByteArray(512 - rem))
        }
        tar.write(ByteArray(1024))
        val raw = tar.toByteArray()
        damage?.invoke(raw)
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(raw) }
        return out.toByteArray()
    }

    @Test
    fun aDamagedHeaderStopsWithAClearMessageInsteadOfWritingGarbledNames() {
        val bytes = tarGz(
            Entry("etc/", '5'),
            Entry("etc/alpine-release", '0', "3.20.3\n".toByteArray()),
        ) { raw -> raw[512 + 3] = '4'.code.toByte() } // a byte of the second header's name changes
        val dest = tmp.newFolder("rootfs")
        try {
            TarExtractor.extractTarGz(ByteArrayInputStream(bytes), dest)
            fail("a damaged archive was accepted")
        } catch (e: IOException) {
            assertEquals(TarExtractor.DAMAGED, e.message)
        }
        assertFalse(File(dest, "etc/alpine-release").exists())
    }

    @Test
    fun aFileReplacesAFolderOfTheSameNameInsteadOfFailingWithIsADirectory() {
        val dest = tmp.newFolder("rootfs")
        File(dest, "etc/motd/inside").apply { parentFile!!.mkdirs(); writeText("old") }
        val bytes = tarGz(Entry("etc/motd", '0', "welcome\n".toByteArray()))
        TarExtractor.extractTarGz(ByteArrayInputStream(bytes), dest)
        assertEquals("welcome\n", File(dest, "etc/motd").readText())
    }

    @Test
    fun aFolderReplacesAFileOfTheSameName() {
        val dest = tmp.newFolder("rootfs")
        File(dest, "var").writeText("stray")
        val bytes = tarGz(Entry("var/", '5'), Entry("var/log", '0', "x".toByteArray()))
        TarExtractor.extractTarGz(ByteArrayInputStream(bytes), dest)
        assertEquals("x", File(dest, "var/log").readText())
    }

    @Test
    fun deletingATreeRemovesLinksButNotWhatTheyPointAt() {
        val outside = tmp.newFolder("outside")
        val kept = File(outside, "keep.txt").apply { writeText("keep") }
        val tree = tmp.newFolder("tree")
        File(tree, "a/b.txt").apply { parentFile!!.mkdirs(); writeText("b") }
        Files.createSymbolicLink(File(tree, "link").toPath(), outside.toPath())
        TarExtractor.deleteTree(tree)
        assertFalse(tree.exists())
        assertTrue(kept.isFile)
        TarExtractor.deleteTree(tree) // nothing there: no error
    }

    @Test
    fun foldersOfEveryKindOfStorageHaveAPath() {
        assertEquals("/storage/emulated/0/a/b", TerminalFolders.fromDocumentId("primary:a/b"))
        assertEquals("/storage/emulated/0", TerminalFolders.fromDocumentId("primary:"))
        assertEquals("/storage/1A2B-3C4D/x", TerminalFolders.fromDocumentId("1a2b-3c4d:x"))
        assertEquals("/storage/emulated/0/Documents/notes", TerminalFolders.fromDocumentId("home:notes"))
        assertEquals("/storage/emulated/0/Download/a.txt", TerminalFolders.fromDocumentId("raw:/storage/emulated/0/Download/a.txt"))
        // Termux names its folders by their path.
        assertEquals(
            "/data/data/com.termux/files/home/phone-mcp/projects/WhatCode",
            TerminalFolders.fromDocumentId("/data/data/com.termux/files/home/phone-mcp/projects/WhatCode/"),
        )
        assertNull(TerminalFolders.fromDocumentId("msf:12"))
        assertNull(TerminalFolders.fromDocumentId("/data/data/com.termux/files/../../x"))
    }

    @Test
    fun termuxStorageIsToldApart() {
        assertTrue(GitAccess.inTermux("/data/data/com.termux/files/home/project"))
        assertTrue(GitAccess.inTermux("/data/user/0/com.termux/files/home"))
        assertFalse(GitAccess.inTermux("/data/data/com.termuxother/files"))
        assertFalse(GitAccess.inTermux("/storage/emulated/0/project"))
    }

    @Test
    fun theAppRunsGitItselfOnlyInFoldersItCanOpen() {
        assertTrue(GitAccess.appCanReach(tmp.newFolder("repo").absolutePath))
        assertFalse(GitAccess.appCanReach(File(tmp.root, "missing").absolutePath))
        assertFalse(GitAccess.appCanReach(tmp.newFile("file.txt").absolutePath))
    }
}
