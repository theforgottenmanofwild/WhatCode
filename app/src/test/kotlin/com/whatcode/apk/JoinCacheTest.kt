package com.whatcode.apk

import com.whatcode.files.JobProgress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class JoinCacheTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @After
    fun letGo() = JoinCache.browse(null)

    private fun piece() = File(tmp.newFolder(), "a.zip.001").apply { writeText("piece") }

    private fun acquire(source: File, space: Int = 1) =
        JoinCache.acquire(source, listOf(source), "", "a.zip", space) {
            JoinCache.tick(source.length())
            it.file.writeText("joined")
        }

    @Test
    fun theCopyIsKeptWhileTheArchiveIsBrowsed() {
        val source = piece()
        JoinCache.browse(source)
        val first = acquire(source)
        JoinCache.release(first)
        assertTrue(first.file.exists())
        val again = acquire(source)
        assertSame(first, again)
        JoinCache.release(again)
        JoinCache.browse(null)
        assertFalse(first.file.exists())
    }

    @Test
    fun theCopyGoesWhenNothingIsBrowsed() {
        val copy = acquire(piece())
        JoinCache.release(copy)
        assertFalse(copy.folder.exists())
    }

    @Test
    fun cancelStopsTheCopy() {
        val source = piece()
        assertThrows(JoinCancelledException::class.java) { JoinCache.watch(JobProgress(), { true }) { acquire(source) } }
    }

    @Test
    fun theBarGoesBackAfterTheCopy() {
        val progress = JobProgress(total = 40L)
        val copy = JoinCache.watch(progress, { false }) { acquire(piece()) }
        JoinCache.release(copy)
        assertEquals(40L, progress.total)
        assertEquals(0L, progress.done)
    }

    @Test
    fun tooLittleSpaceIsSaid() {
        // A megabyte, so that many times over is more than any disk has.
        val source = piece().apply { writeBytes(ByteArray(1024 * 1024)) }
        assertThrows(java.io.IOException::class.java) { acquire(source, Int.MAX_VALUE).also { JoinCache.release(it) } }
    }
}
