package com.whatcode.remote

import com.whatcode.files.FolderAddress
import com.whatcode.files.FolderSource
import com.whatcode.termuxfiles.TermuxDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteLspTest {
    @Test fun aTabFromAServerHasAFileAddressOnThatServer() {
        val place = RemoteLsp.placeOf(RemoteDocument.Ref("/srv/my app/a.py", 5, "c1", 10))!!
        assertEquals("c1", place.connectionId)
        assertEquals("file:///srv/my%20app/a.py", place.uri)
    }

    @Test fun otherTabsHaveNone() {
        assertNull(RemoteLsp.placeOf(null))
        assertNull(RemoteLsp.placeOf(TermuxDocument.Ref("/data/x", 0)))
    }

    @Test fun onlyAFolderOnAServerHasAServerPath() {
        assertEquals("/srv/app", RemoteLsp.folderOf(FolderSource.Remote("c1", "box", "/srv/app")))
        assertNull(RemoteLsp.folderOf(FolderSource.Termux("/srv/app")))
        assertNull(RemoteLsp.folderOf(null))
    }

    @Test fun anAnswerOfAServerOpensAsAFileOfThatServer() {
        val address = RemoteLsp.addressOf("c1", "file:///srv/my%20app/b.py")!!
        val target = FolderAddress.parse(address) as FolderAddress.Target.RemoteFile
        assertEquals("c1", target.connectionId)
        assertEquals("/srv/my app/b.py", target.path)
        assertNull(RemoteLsp.addressOf("c1", "https://example.org/x"))
    }
}
