package com.whatcode.remote

import com.whatcode.lsp.FakeServerSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteServerSetTest {
    private val log = mutableListOf<String>()
    private val inner = FakeServerSet("s", log)
    private val reads = mutableListOf<String>()
    private val listings = RemoteListings({ dir -> reads.add(dir); emptySet() })
    private val background = ArrayDeque<Runnable>()
    private val foreground = ArrayDeque<Runnable>()
    private val set = RemoteServerSet(inner, listings, { "/srv" }, { background.add(it) }, { foreground.add(it) })

    private fun settle() {
        while (background.isNotEmpty() || foreground.isNotEmpty()) {
            background.removeFirstOrNull()?.run()
            foreground.removeFirstOrNull()?.run()
        }
    }

    @Test fun aFileWaitsForItsFoldersAndThenIsShownWithTheLatestText() {
        set.fileShown("file:///srv/app/a.py", "Python", "one")
        assertTrue(log.isEmpty())
        set.changed("file:///srv/app/a.py", "two")
        set.saved("file:///srv/app/a.py", "three")
        set.fileShown("file:///srv/app/a.py", "Python", "four")
        settle()
        assertEquals(listOf("/srv/app", "/srv"), reads)
        assertEquals(
            listOf("s changed file:///srv/app/a.py two", "s saved file:///srv/app/a.py three", "s shown file:///srv/app/a.py Python four"),
            log,
        )
    }

    @Test fun aFileClosedWhileWaitingIsNeverShown() {
        set.fileShown("file:///srv/a.py", "Python", "one")
        set.fileClosed("file:///srv/a.py")
        settle()
        assertEquals(listOf("s closed file:///srv/a.py"), log)
    }

    @Test fun aFileThatIsNoLongerOpenIsNeverShown() {
        set.fileShown("file:///srv/a.py", "Python", "one")
        set.retain(emptySet())
        settle()
        assertEquals(listOf("s retain []"), log)
    }

    @Test fun afterTheFoldersAreReadAFileGoesStraightThrough() {
        set.fileShown("file:///srv/a.py", "Python", "one")
        settle()
        log.clear()
        set.fileShown("file:///srv/a.py", "Python", "two")
        assertEquals(listOf("s shown file:///srv/a.py Python two"), log)
        assertTrue(background.isEmpty())
    }

    @Test fun anAddressThatIsNotAPathIsLeftAlone() {
        set.fileShown("whatcode-remote://x", "Python", "one")
        settle()
        assertTrue(log.isEmpty())
        assertTrue(reads.isEmpty())
    }

    @Test fun retryReadsTheFoldersAgain() {
        set.fileShown("file:///srv/a.py", "Python", "one")
        settle()
        set.retry("file:///srv/a.py")
        set.fileShown("file:///srv/a.py", "Python", "two")
        settle()
        assertEquals(listOf("/srv"), reads.take(1))
        assertEquals(2, reads.size)
        assertEquals("s retry file:///srv/a.py", log[1])
    }
}
