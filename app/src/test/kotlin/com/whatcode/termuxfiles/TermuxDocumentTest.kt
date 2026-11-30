package com.whatcode.termuxfiles

import com.whatcode.files.TextEncoding
import com.whatcode.terminal.FsFailure
import com.whatcode.terminal.FsFileBytes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxDocumentTest {

    private fun file(bytes: ByteArray, complete: Boolean = true, size: Long = bytes.size.toLong()) =
        FsFileBytes(bytes, size, complete, 1000)

    @Test
    fun plainTextOpensForEditing() {
        val o = TermuxDocument.open(file("echo hi\n".toByteArray()))
        o as TermuxDocument.Opened.Editable
        assertEquals("echo hi\n", o.text)
        assertEquals(TextEncoding.Spec.UTF_8, o.spec)
    }

    @Test
    fun anEmptyFileOpensForEditing() {
        val o = TermuxDocument.open(file(ByteArray(0)))
        assertTrue(o is TermuxDocument.Opened.Editable)
        assertEquals("", (o as TermuxDocument.Opened.Editable).text)
    }

    @Test
    fun aBinaryFileIsNotOpened() {
        val o = TermuxDocument.open(file(byteArrayOf(1, 2, 0, 3)))
        assertTrue(o is TermuxDocument.Opened.Binary)
    }

    @Test
    fun aFileOnlyPartlyReadIsOnlyShown() {
        val o = TermuxDocument.open(file("abcdef".toByteArray(), complete = false, size = 9_000_000))
        o as TermuxDocument.Opened.ReadOnly
        assertEquals(TermuxDocument.Reason.PARTIAL, o.reason)
        assertEquals(6L, o.shown)
        assertEquals(9_000_000L, o.size)
    }

    @Test
    fun aByteOrderMarkIsKeptWhenSavedAgain() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "hi".toByteArray()
        val o = TermuxDocument.open(file(bytes)) as TermuxDocument.Opened.Editable
        assertEquals("hi", o.text)
        assertEquals(TextEncoding.Spec.UTF_8_BOM, o.spec)
        assertArrayEquals(bytes, TermuxDocument.encode(o.text, o.spec))
    }

    @Test
    fun anOldEncodingIsKeptWhenItComesBackTheSame() {
        // 0xE9 is "é" in Windows-1252 and not valid UTF-8.
        val bytes = byteArrayOf('c'.code.toByte(), 'a'.code.toByte(), 'f'.code.toByte(), 0xE9.toByte())
        val o = TermuxDocument.open(file(bytes)) as TermuxDocument.Opened.Editable
        assertEquals("café", o.text)
        assertTrue(o.invalidUtf8)
        assertArrayEquals(bytes, TermuxDocument.encode(o.text, o.spec))
    }

    @Test
    fun bytesThatWouldChangeWhenSavedAreOnlyShown() {
        // 0x81 has no character in Windows-1252, so saving the text again would write something else.
        val bytes = byteArrayOf('a'.code.toByte(), 0x81.toByte(), 'b'.code.toByte())
        val o = TermuxDocument.open(file(bytes))
        o as TermuxDocument.Opened.ReadOnly
        assertEquals(TermuxDocument.Reason.NOT_EXACT, o.reason)
    }

    @Test
    fun textThatDoesNotFitItsEncodingIsNotEncoded() {
        assertNull(TermuxDocument.encode("日本", TextEncoding.Spec.WINDOWS_1252))
    }

    @Test
    fun theNameIsTheLastPartOfThePath() {
        assertEquals("run.sh", TermuxDocument.nameOf("/data/data/com.termux/files/home/run.sh"))
        assertEquals("home", TermuxDocument.nameOf("/home/"))
        assertEquals("/", TermuxDocument.nameOf("/"))
    }

    @Test
    fun aFailedSaveSaysWhatToAsk() {
        assertEquals(TermuxDocument.SaveAdvice.CHANGED, TermuxDocument.advice(FsFailure("changed", "")))
        assertEquals(TermuxDocument.SaveAdvice.UNSURE, TermuxDocument.advice(FsFailure("unsure", "")))
        assertEquals(TermuxDocument.SaveAdvice.PLAIN, TermuxDocument.advice(FsFailure("denied", "")))
        assertEquals(TermuxDocument.SaveAdvice.PLAIN, TermuxDocument.advice(FsFailure("offline", "")))
    }
}
