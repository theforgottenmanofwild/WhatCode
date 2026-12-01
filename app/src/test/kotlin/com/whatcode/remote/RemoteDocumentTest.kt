package com.whatcode.remote

import com.whatcode.files.TextEncoding
import com.whatcode.termuxfiles.TermuxDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteDocumentTest {
    private fun ref(size: Long = 5, modified: Long = 100) = RemoteDocument.Ref("/srv/a.txt", modified, "c1", size)
    private fun entry(size: Long, modified: Long, folder: Boolean = false) = RemoteEntry("a.txt", "/srv/a.txt", folder, size, modified)

    @Test fun textOpensForEditing() {
        val o = RemoteDocument.open("hello\n".toByteArray(), 6)
        assertTrue(o is TermuxDocument.Opened.Editable)
        assertEquals("hello\n", (o as TermuxDocument.Opened.Editable).text)
    }

    @Test fun binaryIsNotOpened() {
        assertTrue(RemoteDocument.open(byteArrayOf(0, 1, 2, 0, 3), 5) is TermuxDocument.Opened.Binary)
    }

    @Test fun apartFileIsReadOnly() {
        assertTrue(RemoteDocument.open("abc".toByteArray(), 99, false) is TermuxDocument.Opened.ReadOnly)
    }

    @Test fun encodeRoundTrips() {
        assertEquals("héllo", String(RemoteDocument.encode("héllo", TextEncoding.Spec.UTF_8)!!, Charsets.UTF_8))
    }

    @Test fun nameOfPath() {
        assertEquals("a.txt", RemoteDocument.nameOf("/srv/a.txt"))
        assertEquals("srv", RemoteDocument.nameOf("/srv/"))
    }

    @Test fun unchangedFileIsNotChanged() {
        assertFalse(RemoteDocument.changedSince(ref(), entry(5, 100)))
    }

    @Test fun otherSizeTimeMissingOrFolderIsChanged() {
        assertTrue(RemoteDocument.changedSince(ref(), entry(6, 100)))
        assertTrue(RemoteDocument.changedSince(ref(), entry(5, 101)))
        assertTrue(RemoteDocument.changedSince(ref(), null))
        assertTrue(RemoteDocument.changedSince(ref(), entry(5, 100, folder = true)))
    }

    @Test fun afterSaveTakesTheServersAnswer() {
        val r = RemoteDocument.afterSave(ref(), 9, entry(9, 200))
        assertEquals(200L, r.modified)
        assertEquals(9L, r.size)
        assertEquals("c1", r.connectionId)
    }

    @Test fun afterSaveWithoutAnswerKeepsTimeAndUsesBytes() {
        val r = RemoteDocument.afterSave(ref(), 9, null)
        assertEquals(100L, r.modified)
        assertEquals(9L, r.size)
    }

    @Test fun bigFilesAreRefused() {
        assertNull(RemoteDocument.tooBig(1000))
        assertNotNull(RemoteDocument.tooBig(RemoteDocument.MAX_EDIT_BYTES + 1))
    }
}
