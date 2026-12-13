package com.whatcode.search

import com.whatcode.files.TextEncoding
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ReplaceFileTest {

    private val cat = SearchLogic.compile("cat", caseSensitive = false, wholeWord = false, regex = false)

    private fun replace(bytes: ByteArray, with: String = "dog", expected: Stamp = Stamp.of(bytes)) =
        ReplaceFile.replace(bytes, expected, cat, with, setOf(1))

    private fun reason(o: ReplaceFile.Outcome) = (o as ReplaceFile.Outcome.Skipped).reason

    @Test
    fun keepsTheByteOrderMarkAndLineEndings() {
        val before = TextEncoding.encode("cat\r\nx\r\n", TextEncoding.Spec.UTF_8_BOM)
        val done = replace(before) as ReplaceFile.Outcome.Ready
        assertArrayEquals(TextEncoding.encode("dog\r\nx\r\n", TextEncoding.Spec.UTF_8_BOM), done.bytes)
        assertEquals(Stamp.of(done.bytes), done.after)
    }

    @Test
    fun aFileThatChangedIsLeftAlone() {
        assertEquals(ReplaceFile.CHANGED, reason(replace("cat".toByteArray(), expected = Stamp.of("cat!".toByteArray()))))
    }

    @Test
    fun aFileWithNothingLeftToReplaceIsLeftAlone() {
        assertEquals(ReplaceFile.NOTHING, reason(replace("cow".toByteArray())))
    }

    @Test
    fun aFileThatWouldGrowTooBigIsLeftAlone() {
        assertEquals(ReplaceFile.TOO_BIG, reason(replace("cat".toByteArray(), with = "d".repeat(ReplaceFile.MAX_AFTER + 1))))
    }

    @Test
    fun thePreviewSaysWhyAFileCannotBeReplaced() {
        val p = ReplaceFile.preview("cat".toByteArray(), Stamp.of(ByteArray(0)), cat, "dog", setOf(1))
        assertEquals(ReplaceFile.CHANGED, (p as ReplaceFile.Preview.Problem).reason)
    }
}
