package com.whatcode.termuxfiles

import com.whatcode.terminal.FsClash
import com.whatcode.terminal.FsFailure
import com.whatcode.terminal.FsResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxChangesTest {

    private fun run(
        answers: Map<String, String>,
        skipTaken: Boolean = false,
        cancelAfter: Int = 99,
    ): TermuxChanges.Outcome<String, String> {
        var asked = 0
        var out: TermuxChanges.Outcome<String, String>? = null
        TermuxChanges.inTurn<String, String>(
            listOf("a", "b", "c"), { asked >= cancelAfter }, skipTaken,
            { item, done ->
                asked++
                val code = answers[item]
                done(if (code == null) FsResult.Ok("$item!") else FsResult.Failed(FsFailure(code, "")))
            },
        ) { out = it }
        return out!!
    }

    @Test
    fun everyThingIsDoneInOrder() {
        val o = run(emptyMap())
        assertEquals(listOf("a" to "a!", "b" to "b!", "c" to "c!"), o.done)
        assertNull(o.failure)
    }

    @Test
    fun theFirstFailureEndsTheRun() {
        val o = run(mapOf("b" to "denied"))
        assertEquals(1, o.done.size)
        assertEquals("denied", o.failure!!.code)
        assertEquals("b", o.failed)
    }

    @Test
    fun aTakenNameIsLeftOutOnlyWhenSkipping() {
        val skipping = run(mapOf("b" to "exists"), skipTaken = true)
        assertEquals(2, skipping.done.size)
        assertEquals(1, skipping.skipped)
        assertEquals("exists", run(mapOf("b" to "exists")).failure!!.code)
    }

    @Test
    fun cancellingStopsBeforeTheNextOne() {
        assertEquals(1, run(emptyMap(), cancelAfter = 1).done.size)
    }

    @Test
    fun aCopyIntoItsOwnFolderKeepsBoth() {
        assertEquals(FsClash.KEEP_BOTH, TermuxChanges.clashFor("/h/a", "/h", move = false, chosen = FsClash.REPLACE))
        assertEquals(FsClash.REPLACE, TermuxChanges.clashFor("/h/a", "/h", move = true, chosen = FsClash.REPLACE))
        assertEquals(FsClash.FAIL, TermuxChanges.clashFor("/x/a", "/h", move = false, chosen = FsClash.FAIL))
    }

    @Test
    fun takenNamesAreCountedFromOtherFoldersOnly() {
        assertEquals(1, TermuxChanges.taken(listOf("/x/a", "/h/b", "/x/c"), "/h", setOf("a", "b")))
    }

    @Test
    fun insideMeansTheFolderItselfOrBelow() {
        assertTrue(TermuxChanges.isInside("/h/a/b", "/h/a"))
        assertTrue(TermuxChanges.isInside("/h/a", "/h/a"))
        assertTrue(!TermuxChanges.isInside("/h/ab", "/h/a"))
    }
}
