package com.whatcode.termuxfiles

import com.whatcode.terminal.FsTrashItem
import org.junit.Assert.assertEquals
import org.junit.Test

class TermuxTrashTest {
    private fun item(original: String) = FsTrashItem("id", "x", original, 0, false)

    @Test
    fun saysWhichFolderAnItemCameFrom() {
        assertEquals("from /data/home/proj", TermuxTrash.from(item("/data/home/proj/a.txt")))
        assertEquals("from /", TermuxTrash.from(item("/a.txt")))
    }

    @Test
    fun saysNothingWhenTheOriginIsUnknown() {
        assertEquals("", TermuxTrash.from(item("")))
    }

    @Test
    fun wordsForOneAndMany() {
        assertEquals("Delete the 1 item in the Trash for good?", TermuxTrash.emptyQuestion(1))
        assertEquals("Delete the 3 items in the Trash for good?", TermuxTrash.emptyQuestion(3))
        assertEquals("Put 1 item back", TermuxTrash.restored(1))
        assertEquals("Put 2 items back", TermuxTrash.restored(2))
    }
}
