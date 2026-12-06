package com.whatcode.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lists the editor shows from what servers say: the filter box, and the problems of several files. */
class ListsTest {

    private fun d(line: Int, severity: Int, message: String, source: String? = null, code: String? = null) =
        Diagnostic(line, 2, line, 5, severity, message, source, code)

    @Test
    fun aBlankFilterKeepsEveryLine() {
        assertEquals(listOf(0, 1, 2), ListFilter.filter(listOf("a", "b", "c"), ""))
        assertEquals(listOf(0, 1), ListFilter.filter(listOf("a", "b"), "   "))
    }

    @Test
    fun theFilterPutsABeginningBeforeAMiddleBeforeLettersInOrder() {
        // Just as typed, other capitals, in the middle, letters in order.
        assertEquals(listOf(1, 3, 0, 2), ListFilter.filter(listOf("xtextx", "text", "t-e-x-t", "Text"), "text"))
        assertEquals(listOf(1, 0), ListFilter.filter(listOf("getTextCursor", "gtc", "other"), "gtc"))
    }

    @Test
    fun everyWordOfTheQueryHasToFit() {
        val labels = listOf("util.ts  1:2\nunused variable", "util.ts  3:4\nmissing semicolon", "main.ts  5:6\nunused import")
        assertEquals(listOf(0, 2), ListFilter.filter(labels, "unused"))
        assertEquals(listOf(2), ListFilter.filter(labels, "main unused"))
        assertTrue(ListFilter.filter(labels, "nothing like this").isEmpty())
    }

    @Test
    fun theFilterIgnoresTheIndentOfAnOutline() {
        val labels = listOf("class Foo", "    bar  \u00B7  method", "    baz  \u00B7  method")
        assertEquals(listOf(1), ListFilter.filter(labels, "bar"))
        assertEquals(listOf(1, 2), ListFilter.filter(labels, "method"))
    }

    @Test
    fun theProblemsOfOtherFilesAreListedByFileThenSeverityThenPlace() {
        val files = linkedMapOf(
            "file:///w/b.ts" to listOf(d(9, Diagnostic.WARNING, "w"), d(3, Diagnostic.ERROR, "e2"), d(1, Diagnostic.ERROR, "e1", "ts", "2322")),
            "file:///w/a.ts" to listOf(d(0, Diagnostic.INFO, "i")),
            "file:///w/here.ts" to listOf(d(0, Diagnostic.ERROR, "mine")),
        )
        val all = Problems.otherFiles(files, "file:///w/here.ts", Diagnostic.HINT)
        assertEquals(listOf("i", "e1", "e2", "w"), all.map { it.message })
        assertEquals("ts(2322)", all[1].origin)
        // Only the worse ones when asked, and nothing for the file on screen.
        assertEquals(listOf("e1", "e2"), Problems.otherFiles(files, null, Diagnostic.ERROR).filter { it.uri.endsWith("b.ts") }.map { it.message })
        assertTrue(Problems.otherFiles(files, "file:///w/here.ts", Diagnostic.ERROR).none { it.message == "mine" })
        assertTrue(Problems.otherFiles(emptyMap(), null, Diagnostic.HINT).isEmpty())
    }

    @Test
    fun theMenuEntryCountsTheProblemsAndTheFiles() {
        assertEquals("Problems (1 error, 0 warnings)", Problems.summary(1, 0, 1))
        assertEquals("Problems (2 errors, 1 warning, 3 files)", Problems.summary(2, 1, 3))
    }

    @Test
    fun whoSaysAProblemIsTheServerAndItsOwnName() {
        assertEquals("ts(2322)", Problems.origin("ts", "2322"))
        assertEquals("eslint", Problems.origin("eslint", null))
        assertEquals("no-var", Problems.origin(null, "no-var"))
        assertEquals("", Problems.origin(null, null))
    }
}
