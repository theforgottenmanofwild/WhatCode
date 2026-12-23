package com.whatcode.explorer.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExplorerEmptyTest {
    private fun of(total: Int?, shown: Int = 0, inArchive: Boolean = false, needsAccess: Boolean = false) =
        ExplorerEmpty.of(total, shown, inArchive, needsAccess)

    @Test
    fun nothingWhenThereIsSomethingToList() {
        assertNull(of(total = 3, shown = 1, needsAccess = true))
    }

    @Test
    fun hiddenFilesOnly() {
        assertEquals(ExplorerEmpty.HIDDEN_ONLY, of(total = 2))
    }

    @Test
    fun anEmptyOrUnreadableFolderAsksForAccessWhenItIsMissing() {
        assertEquals(ExplorerEmpty.NEEDS_ACCESS, of(total = 0, needsAccess = true))
        assertEquals(ExplorerEmpty.NEEDS_ACCESS, of(total = null, needsAccess = true))
        assertEquals(ExplorerEmpty.EMPTY, of(total = 0))
        assertEquals(ExplorerEmpty.UNREADABLE, of(total = null))
    }

    @Test
    fun archivesNeverAskForAccess() {
        assertEquals(ExplorerEmpty.EMPTY_ARCHIVE, of(total = 0, inArchive = true, needsAccess = true))
        assertEquals(ExplorerEmpty.UNREADABLE_ARCHIVE, of(total = null, inArchive = true))
    }
}
