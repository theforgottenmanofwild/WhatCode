package com.whatcode.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplaceLogicTest {

    private fun pattern(q: String, case: Boolean = false, word: Boolean = false, regex: Boolean = false) =
        SearchLogic.compile(q, case, word, regex)

    private fun replace(text: String, q: String, with: String, regex: Boolean = false, only: Set<Int>? = null) =
        ReplaceLogic.replaceIn(text, pattern(q, regex = regex), ReplaceLogic.template(with, regex), only)

    @Test
    fun replacesEveryMatchAndKeepsLineEndings() {
        val r = replace("a foo foo\r\nfoo\nend\r\n", "foo", "bar")
        assertEquals("a bar bar\r\nbar\nend\r\n", r.text)
        assertEquals(2, r.lines)
        assertEquals(3, r.matches)
    }

    @Test
    fun aPlainReplacementIsTakenAsItIs() {
        assertEquals("$1 \\n", replace("x", "x", "$1 \\n").text)
    }

    @Test
    fun aRegularExpressionCanUseGroups() {
        assertEquals("b=a; d=c", replace("a=b; c=d", "(\\w)=(\\w)", "$2=$1", regex = true).text)
    }

    @Test
    fun onlyTheChosenLinesChange() {
        assertEquals("x\ny\nx", replace("y\ny\ny", "y", "x", only = setOf(1, 3)).text)
    }

    @Test
    fun emptyMatchesAreLeftAlone() {
        val r = replace("abc", "x*", "-", regex = true)
        assertEquals("abc", r.text)
        assertEquals(0, r.matches)
    }

    @Test(expected = ReplacementException::class)
    fun aGroupThatDoesNotExistIsReported() {
        replace("abc", "(a)", "$3", regex = true)
    }

    @Test
    fun thePreviewShowsTheLineBeforeAndAfter() {
        val changes = ReplaceLogic.changes("one\n  two two\n", pattern("two"), "2", 10)
        assertEquals(1, changes.size)
        val c = changes[0]
        assertEquals(2, c.line)
        assertEquals(2, c.count)
        assertEquals("two two", c.before.text)
        assertEquals("2 2", c.after.text)
        assertEquals(1, c.after.textLen)
    }

    @Test
    fun thePreviewStopsAtItsLimit() {
        assertTrue(ReplaceLogic.changes("a\na\na", pattern("a"), "b", 2).size == 2)
    }
}
