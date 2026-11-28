package com.whatcode.explorer.logic

import com.whatcode.files.TempFolder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExplorerTrashTest {

    private val temp = TempFolder()

    @After
    fun clean() = temp.delete()

    @Test
    fun movesToTrashRestoresAndEmpties() {
        val trash = File(temp.root, ".trash")
        val f = temp.file("work/notes.txt", "hello trash")
        val item = ExplorerTrash.moveToTrash(f, trash, now = 5000L)
        assertFalse(f.exists())
        val listed = ExplorerTrash.list(trash)
        assertEquals(1, listed.size)
        assertEquals("notes.txt", listed[0].name)

        val restored = ExplorerTrash.restore(item, trash)
        assertTrue(restored.exists())
        assertEquals("hello trash", restored.readText())
        assertTrue(ExplorerTrash.list(trash).isEmpty())

        val f2 = temp.file("work/dir/a.txt", "nested")
        ExplorerTrash.moveToTrash(f2.parentFile!!, trash, now = 6000L)
        assertEquals(1, ExplorerTrash.list(trash).size)
        assertEquals(1, ExplorerTrash.empty(trash))
        assertTrue(ExplorerTrash.list(trash).isEmpty())
    }

    @Test
    fun trashLivesOnTheVolumeOfTheDeletedItemWithAFallback() {
        val volume = temp.folder("storage/emulated/0")
        val other = temp.folder("storage/1234-ABCD")
        val fallback = File(temp.root, "private-trash")
        val onPhone = temp.file("storage/emulated/0/docs/a.txt", "a")
        val onCard = temp.file("storage/1234-ABCD/b.txt", "b")

        val phoneRoot = ExplorerTrash.rootFor(onPhone, listOf(volume, other), fallback)
        assertEquals(File(volume, ExplorerTrash.TRASH_FOLDER), phoneRoot)
        assertTrue(File(phoneRoot, ".nomedia").exists())
        assertEquals(File(other, ExplorerTrash.TRASH_FOLDER), ExplorerTrash.rootFor(onCard, listOf(volume, other), fallback))
        assertEquals(fallback, ExplorerTrash.rootFor(File(temp.root, "elsewhere/x"), listOf(volume, other), fallback))
        // Something already inside a trash folder is not trashed into it again.
        assertEquals(fallback, ExplorerTrash.rootFor(File(phoneRoot, "123_x"), listOf(volume, other), fallback))

        ExplorerTrash.moveToTrash(onPhone, phoneRoot, now = 10L)
        ExplorerTrash.moveToTrash(onCard, ExplorerTrash.rootFor(onCard, listOf(volume, other), fallback), now = 20L)
        val roots = ExplorerTrash.roots(listOf(volume, other), fallback)
        val all = ExplorerTrash.listAll(roots)
        assertEquals(listOf("b.txt", "a.txt"), all.map { it.name })
        assertEquals(phoneRoot.path, all[1].root)
        val restored = ExplorerTrash.restore(all[1], File(all[1].root))
        assertEquals("a", restored.readText())
        assertEquals(1, ExplorerTrash.emptyAll(roots))
    }

    @Test
    fun aFailedOrCancelledMoveLeavesNoRecordAndTheIndexIsWrittenFirst() {
        val trash = File(temp.root, ".trash2")
        val f = temp.file("keep/me.txt", "x")
        val ok = ExplorerTrash.moveToTrash(f, trash, now = 1L)
        assertEquals(1, ExplorerTrash.list(trash).size)
        assertEquals(trash.path, ok.root)
        assertTrue(File(trash, "trash_index.tsv.tmp").exists().not())

        val big = temp.file("keep/dir/a.txt", "y").parentFile!!
        val folder = File(temp.root, "gone")
        assertThrows(Exception::class.java) { ExplorerTrash.moveToTrash(File(folder, "missing"), trash) }
        assertThrows(Exception::class.java) { ExplorerTrash.moveToTrash(big, trash, cancelled = { true }) }
        assertTrue(big.exists())
        assertEquals(1, ExplorerTrash.list(trash).size)
    }
}
