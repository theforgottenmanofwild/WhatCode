package com.whatcode.tasks

import com.whatcode.lsp.Diagnostic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProblemMatchingTest {

    private fun read(vararg lines: String, matchers: List<Matcher> = listOf(Matcher.Auto)): List<Found> {
        val m = ProblemMatching(matchers)
        return lines.mapNotNull { m.feed(it) }
    }

    private val error = Diagnostic.ERROR
    private val warning = Diagnostic.WARNING

    @Test
    fun cCompilers() {
        assertEquals(listOf(Found("src/a.c", 3, 7, warning, "unused variable")), read("src/a.c:3:7: warning: unused variable"))
    }

    @Test
    fun go() {
        assertEquals(listOf(Found("./main.go", 12, 5, error, "undefined: x")), read("./main.go:12:5: undefined: x"))
        assertEquals(listOf(Found("a_test.go", 9, 0, error, "got 1")), read("    a_test.go:9: got 1"))
    }

    @Test
    fun javac() {
        assertEquals(listOf(Found("/p/A.java", 4, 0, error, "';' expected")), read("/p/A.java:4: error: ';' expected"))
    }

    @Test
    fun kotlinNewAndOld() {
        assertEquals(
            listOf(Found("/my app/A.kt", 12, 5, error, "Unresolved reference: x")),
            read("e: file:///my%20app/A.kt:12:5 Unresolved reference: x"),
        )
        assertEquals(listOf(Found("/p/A.kt", 2, 3, warning, "unused")), read("w: /p/A.kt: (2, 3): unused"))
    }

    @Test
    fun typescriptBothWays() {
        val a = read("src/a.ts(2,9): error TS2322: Type mismatch")
        val b = read("src/a.ts:2:9 - error TS2322: Type mismatch")
        assertEquals(listOf(Found("src/a.ts", 2, 9, error, "TS2322: Type mismatch")), a)
        assertEquals(a, b)
    }

    @Test
    fun eslintNamesTheFileFirst() {
        assertEquals(
            listOf(Found("/p/src/a.js", 1, 10, error, "'x' is not defined  no-undef")),
            read("/p/src/a.js", "   1:10  error  'x' is not defined  no-undef", "", "   2:1  error  no file"),
        )
    }

    @Test
    fun pythonTracebacksPointAtTheLastFrame() {
        assertEquals(
            listOf(Found("lib.py", 8, 0, error, "ValueError: bad")),
            read("Traceback (most recent call last):", "  File \"main.py\", line 2, in <module>", "  File \"lib.py\", line 8, in f", "    raise ValueError('bad')", "ValueError: bad"),
        )
        assertEquals(listOf(Found("test_a.py", 5, 0, error, "AssertionError")), read("test_a.py:5: AssertionError"))
    }

    @Test
    fun rustSaysThePlaceOnTheNextLine() {
        assertEquals(
            listOf(Found("src/main.rs", 4, 18, error, "mismatched types")),
            read("error[E0308]: mismatched types", "  --> src/main.rs:4:18"),
        )
    }

    @Test
    fun aPatternOfOnesOwn() {
        val own = Matcher.Custom("^(\\w+)! (\\S+)@(\\d+) (.*)$", file = 2, line = 3, severity = 1, message = 4)
        assertEquals(listOf(Found("x.y", 7, 0, warning, "hm")), read("warn! x.y@7 hm", matchers = listOf(own)))
    }

    @Test
    fun ordinaryOutputIsNoProblem() {
        assertEquals(emptyList<Found>(), read("Compiling...", "Done in 3s", "http://localhost:3000", "12:30:01 started"))
        assertNull(ProblemMatching(emptyList()).feed("a.c:1:1: error: x"))
    }
}
