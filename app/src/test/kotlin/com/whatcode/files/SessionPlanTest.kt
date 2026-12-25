package com.whatcode.files

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionPlanTest {
    private fun entry(uri: String) = SessionStore.Entry(uri, 0, 0, 0)

    private val local = "content://com.android.externalstorage.documents/document/primary%3Aa.txt"
    private val file = "file:///sdcard/b.txt"
    private val termux = FolderAddress.termux("/home/c.txt")
    private val remote = FolderAddress.remote("id1", "/var/www/d.html")

    @Test
    fun filesOfThePhoneAreReopenedFirstAndTheOthersWait() {
        val split = SessionPlan.split(listOf(entry(local), entry(termux), entry(file), entry(remote)), active = 2)
        assertEquals(listOf(local, file), split.direct.map { it.uri })
        assertEquals(listOf(termux, remote), split.later.map { it.uri })
        assertEquals(1, split.directActive)
        assertEquals(-1, split.laterActive)
    }

    @Test
    fun theTabThatWasShowingIsFoundInTheOtherPartToo() {
        val split = SessionPlan.split(listOf(entry(local), entry(termux), entry(remote)), active = 2)
        assertEquals(-1, split.directActive)
        assertEquals(1, split.laterActive)
    }

    @Test
    fun nothingWaitingMeansNothingSplitOff() {
        val split = SessionPlan.split(listOf(entry(local), entry(file)), active = 0)
        assertEquals(2, split.direct.size)
        assertEquals(0, split.later.size)
        assertEquals(0, split.directActive)
    }

    @Test
    fun whatWaitsIsKeptAfterWhatShowsWithoutRepeats() {
        val saved = SessionPlan.toSave(listOf(entry(local), entry(termux)), listOf(entry(termux), entry(remote)))
        assertEquals(listOf(local, termux, remote), saved.map { it.uri })
    }

    @Test
    fun theFailureWordsNameEachFile() {
        assertEquals(
            "Couldn't reopen: a.txt (no answer), b.txt (not found)",
            SessionPlan.failureWords(listOf("a.txt" to "no answer", "b.txt" to "not found")),
        )
    }

    @Test
    fun onlyLostAccessForgetsTheFiles() {
        assertTrue(SessionPlan.accessLost(listOf(SecurityException())))
        assertFalse(SessionPlan.accessLost(emptyList()))
        assertFalse(SessionPlan.accessLost(listOf(SecurityException(), java.io.IOException())))
    }
}
