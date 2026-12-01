package com.whatcode.files

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderSourceTest {

    @Test
    fun theLabelIsTheFolderNameAndForAServerTheConnectionToo() {
        assertEquals("project", FolderSource.Phone("/storage/emulated/0/project").label)
        assertEquals("src", FolderSource.Termux("/data/data/com.termux/files/home/app/src/").label)
        assertEquals("/", FolderSource.Termux("/").label)
        assertEquals("web: www", FolderSource.Remote("c1", "web", "/var/www").label)
    }

    @Test
    fun onlyAFolderOnTheServerHasNoPathOnThePhone() {
        assertEquals("/a/b", FolderSource.Phone("/a/b").localPath)
        assertEquals("/home/x", FolderSource.Termux("/home/x").localPath)
        assertNull(FolderSource.Remote("c1", "web", "/var/www").localPath)
    }

    @Test
    fun searchAndWalkingDependOnWhereTheFilesAre() {
        assertTrue(FolderSource.Phone("/a").searchable)
        assertFalse(FolderSource.Termux("/a").searchable)
        assertFalse(FolderSource.Remote("c", "n", "/a").searchable)
        assertTrue(FolderSource.Termux("/a").walkable)
        assertFalse(FolderSource.Remote("c", "n", "/a").walkable)
    }

    @Test
    fun anAddressInTermuxComesBackAsTheSamePath() {
        for (path in listOf("/data/data/com.termux/files/home/a.txt", "/home/my dir/a b#1?.txt", "/home/caf\u00e9/\u65e5\u672c.md", "/a+b/c%d")) {
            val address = FolderAddress.termux(path)
            assertFalse(address, address.contains(' ') || address.contains('#') || address.contains('?') || address.contains('+'))
            val target = FolderAddress.parse(address) as FolderAddress.Target.TermuxFile
            assertEquals(path, target.path)
        }
    }

    @Test
    fun anAddressOnAServerKeepsTheConnectionAndThePath() {
        val address = FolderAddress.remote("id-123", "/var/www/my site/index.html")
        assertEquals("whatcode-remote://id-123/var/www/my%20site/index.html", address)
        val target = FolderAddress.parse(address) as FolderAddress.Target.RemoteFile
        assertEquals("id-123", target.connectionId)
        assertEquals("/var/www/my site/index.html", target.path)
    }

    @Test
    fun otherAddressesAreNotOurs() {
        assertNull(FolderAddress.parse("file:///sdcard/a.txt"))
        assertNull(FolderAddress.parse("content://com.android.externalstorage.documents/document/primary%3Aa"))
        assertNull(FolderAddress.parse("whatcode-remote://nopath"))
        assertNull(FolderAddress.parse(""))
    }

    @Test
    fun aFolderOfThePhoneHasNoCustomAddress() {
        assertNull(FolderAddress.of(FolderSource.Phone("/sdcard"), "/sdcard/a"))
        assertEquals("whatcode-termux:///x/a", FolderAddress.of(FolderSource.Termux("/x"), "/x/a"))
        assertEquals("whatcode-remote://c/x/a", FolderAddress.of(FolderSource.Remote("c", "n", "/x"), "/x/a"))
    }

    @Test
    fun aSourceIsWrittenAndReadBack() {
        val sources = listOf(
            FolderSource.Phone("/storage/emulated/0/My Project"),
            FolderSource.Termux("/data/data/com.termux/files/home/caf\u00e9"),
            FolderSource.Remote("id 1", "My server: prod", "/var/www/a b"),
        )
        for (s in sources) {
            val line = FolderAddress.write(s)
            assertEquals(1, line.lines().size)
            assertEquals(s, FolderAddress.read(line))
        }
    }

    @Test
    fun textThatIsNotASourceReadsAsNothing() {
        assertNull(FolderAddress.read(null))
        assertNull(FolderAddress.read(""))
        assertNull(FolderAddress.read("tree content://x"))
        assertNull(FolderAddress.read("remote only two"))
        assertNull(FolderAddress.read("phone %zz"))
    }

    @Test
    fun aFolderOfThePhoneIsReadWithSizes() {
        val temp = TempFolder()
        val dir = temp.root
        try {
            File(dir, "a.txt").writeText("hello")
            File(dir, "sub").mkdir()
            val got = PhoneLister().list(dir.absolutePath).associateBy { it.name }
            assertEquals(setOf("a.txt", "sub"), got.keys)
            assertEquals(5L, got.getValue("a.txt").size)
            assertTrue(got.getValue("sub").isDir)
            assertEquals(File(dir, "a.txt").absolutePath, got.getValue("a.txt").id)
            assertNotNull(got["sub"])
        } finally {
            temp.delete()
        }
    }

    @Test(expected = java.io.IOException::class)
    fun aFolderThatCannotBeReadIsAnError() {
        PhoneLister().list("/this/does/not/exist")
    }
}
