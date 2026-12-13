package com.whatcode.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplaceMessagesTest {

    @Test
    fun saysWhatWasReplaced() {
        assertEquals("Replaced 1 match in 1 file.", ReplaceMessages.replaced(ApplyResult(1, 1, emptyList(), false)))
        assertEquals("Nothing was replaced.", ReplaceMessages.replaced(ApplyResult(0, 0, emptyList(), false)))
    }

    @Test
    fun namesTheFirstFilesLeftAloneAndCountsTheRest() {
        val skipped = (1..10).map { Skip("f$it", "busy") }
        val text = ReplaceMessages.undone(UndoResult(2, skipped))
        assertTrue(text.startsWith("Put back 2 files."))
        assertTrue(text.contains("f8: busy"))
        assertTrue(text.endsWith("and 2 more."))
    }
}
