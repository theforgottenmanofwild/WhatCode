package com.whatcode.termuxfiles

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxPathsTest {

    @Test
    fun theParentIsTheFolderAbove() {
        assertEquals("/data/data", TermuxPaths.parent("/data/data/com.termux"))
        assertEquals("/data", TermuxPaths.parent("/data/data"))
        assertEquals("/", TermuxPaths.parent("/data"))
        assertEquals("/data", TermuxPaths.parent("/data/data/"))
    }

    @Test
    fun theTopHasNoParent() {
        assertNull(TermuxPaths.parent("/"))
        assertNull(TermuxPaths.parent(""))
    }

    @Test
    fun aChildJoinsWithOneSlash() {
        assertEquals("/a/b", TermuxPaths.child("/a", "b"))
        assertEquals("/b", TermuxPaths.child("/", "b"))
        assertEquals("/a/b", TermuxPaths.child("/a/", "b"))
    }

    @Test
    fun theCrumbsLeadStraightToEachStep() {
        val steps = TermuxPaths.crumbs("/data/data/com.termux")
        assertEquals(listOf("/", "data", "data", "com.termux"), steps.map { it.label })
        assertEquals(listOf("/", "/data", "/data/data", "/data/data/com.termux"), steps.map { it.path })
        assertEquals(listOf("/"), TermuxPaths.crumbs("/").map { it.path })
    }

    @Test
    fun aZeroByteMeansBinary() {
        assertFalse(TermuxPaths.looksBinary("plain text\nwith lines".toByteArray()))
        assertTrue(TermuxPaths.looksBinary(byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0, 1)))
        assertFalse(TermuxPaths.looksBinary(ByteArray(0)))
    }

    @Test
    fun onlyTheStartIsLookedAtForBinary() {
        val data = ByteArray(100) { 'a'.code.toByte() }
        data[90] = 0
        assertFalse(TermuxPaths.looksBinary(data, look = 50))
        assertTrue(TermuxPaths.looksBinary(data, look = 100))
    }

    @Test
    fun aCutOffCharacterIsLeftOut() {
        // "é" is C3 A9, "€" is E2 82 AC, "😀" is F0 9F 98 80.
        assertArrayEquals(byteArrayOf('a'.code.toByte()), TermuxPaths.trimPartialUtf8(byteArrayOf('a'.code.toByte(), 0xC3.toByte())))
        assertArrayEquals(byteArrayOf('a'.code.toByte()), TermuxPaths.trimPartialUtf8(byteArrayOf('a'.code.toByte(), 0xE2.toByte(), 0x82.toByte())))
        assertArrayEquals(byteArrayOf(), TermuxPaths.trimPartialUtf8(byteArrayOf(0xF0.toByte(), 0x9F.toByte(), 0x98.toByte())))
    }

    @Test
    fun aWholeCharacterAtTheEndStays() {
        val e = "caf\u00E9".toByteArray()
        assertArrayEquals(e, TermuxPaths.trimPartialUtf8(e))
        val euro = "a\u20AC".toByteArray()
        assertArrayEquals(euro, TermuxPaths.trimPartialUtf8(euro))
        val plain = "abc".toByteArray()
        assertArrayEquals(plain, TermuxPaths.trimPartialUtf8(plain))
        assertArrayEquals(byteArrayOf(), TermuxPaths.trimPartialUtf8(byteArrayOf()))
    }

    @Test
    fun textOfAPartialFileDropsTheBrokenEnd() {
        val cut = "caf\u00E9".toByteArray().copyOf(4)
        assertEquals("caf", TermuxPaths.text(cut, complete = false))
        assertEquals("caf\u00E9", TermuxPaths.text("caf\u00E9".toByteArray(), complete = true))
    }

    @Test
    fun namesTheLastPartOfAPath() {
        assertEquals("a.txt", TermuxPaths.nameOf("/data/home/a.txt"))
        assertEquals("home", TermuxPaths.nameOf("/data/home/"))
        assertEquals("a.txt", TermuxPaths.nameOf("a.txt"))
        assertEquals("/", TermuxPaths.nameOf("/"))
    }
}
