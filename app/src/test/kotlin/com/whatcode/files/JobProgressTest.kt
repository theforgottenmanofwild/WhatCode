package com.whatcode.files

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class JobProgressTest {

    private val temp = TempFolder()

    @After
    fun clean() = temp.delete()

    @Test
    fun wordsCountsAsItemsAndSizesAsBytes() {
        assertEquals("1 of 1 item", IoPlan.describeItems(1, 1))
        assertEquals("3 of 12 items", IoPlan.describeItems(3, 12))
        assertEquals("5 items", IoPlan.describeItems(5, 0))
        val items = JobProgress(JobProgress.Unit.ITEMS, 4)
        items.add(1)
        assertEquals("1 of 4 items", items.describe())
        assertEquals(25, items.percent())
        val bytes = JobProgress(JobProgress.Unit.BYTES, 2048)
        bytes.add(1024)
        assertEquals(IoPlan.describe(1024, 2048), bytes.describe())
        assertEquals(50, bytes.percent())
    }

    @Test
    fun beginStartsAgainInAnotherUnit() {
        val p = JobProgress(JobProgress.Unit.ITEMS, 3)
        p.add(2)
        p.begin(JobProgress.Unit.BYTES, 500)
        assertEquals(JobProgress.Unit.BYTES, p.unit)
        assertEquals(0, p.done)
        assertEquals(500, p.total)
        assertEquals(-1, JobProgress().percent())
    }

    @Test
    fun deleteCountsEveryFileAndFolderAndCopyCountsEveryByte() {
        temp.file("tree/a.txt", "12345")
        temp.file("tree/sub/b.txt", "1234567890")
        val tree = File(temp.root, "tree")
        val count = FileOps.countForDelete(tree)!!
        assertEquals(4L, count) // a.txt, b.txt, sub, tree

        val del = JobProgress(JobProgress.Unit.ITEMS, count)
        FileOps.delete(tree, progress = del)
        assertEquals(count, del.done)
        assertTrue(!tree.exists())

        temp.file("src/x.bin", "x".repeat(200_000))
        temp.file("src/y.bin", "y".repeat(50_000))
        val dest = temp.folder("dest")
        val cp = JobProgress(JobProgress.Unit.BYTES, 250_000)
        FileOps.copy(File(temp.root, "src"), dest, progress = cp)
        assertEquals(250_000L, cp.done)
        assertEquals(100, cp.percent())
    }
}
