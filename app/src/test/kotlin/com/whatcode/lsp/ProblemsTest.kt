package com.whatcode.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProblemsTest {

    private fun d(l1: Int, c1: Int, l2: Int, c2: Int, severity: Int = Diagnostic.ERROR, message: String = "bad") =
        Diagnostic(l1, c1, l2, c2, severity, message, null)

    private fun spans(marks: List<ProblemMark>) = marks.map { it.start to it.end }

    @Test
    fun aProblemBecomesTheStretchItNames() {
        val text = "ab\ncdef\nghi"
        assertEquals(listOf(3 to 6, 8 to 11), spans(Problems.marks(text, listOf(d(1, 0, 1, 3), d(2, 0, 2, 3)))))
    }

    @Test
    fun aStretchOverSeveralLinesIsOneMark() {
        val text = "ab\ncdef\nghi"
        assertEquals(listOf(1 to 9), spans(Problems.marks(text, listOf(d(0, 1, 2, 1)))))
    }

    @Test
    fun aProblemWithNoStretchIsPutOnTheWordThere() {
        val text = "let value = 1"
        assertEquals(listOf(4 to 9), spans(Problems.marks(text, listOf(d(0, 6, 0, 6)))))
    }

    @Test
    fun aProblemOnNoWordIsPutOnTheOneCharacterThere() {
        val text = "a + b"
        assertEquals(listOf(1 to 2), spans(Problems.marks(text, listOf(d(0, 1, 0, 1)))))
    }

    @Test
    fun aProblemAtTheEndOfALineIsPutOnTheCharacterBefore() {
        val text = "abc\ndef"
        assertEquals(listOf(2 to 3), spans(Problems.marks(text, listOf(d(0, 3, 0, 3)))))
    }

    @Test
    fun aProblemOnAnEmptyTextOrPastTheEndIsCutOrLeftOut() {
        assertTrue(Problems.marks("", listOf(d(0, 0, 0, 0))).isEmpty())
        assertTrue(Problems.marks("x", emptyList()).isEmpty())
        // A stretch that runs past the end of the text is cut there.
        assertEquals(listOf(1 to 3), spans(Problems.marks("a\nb", listOf(d(0, 1, 1, 9)))))
    }

    @Test
    fun marksComeInTheOrderOfTheText() {
        val text = "aaa bbb ccc"
        val marks = Problems.marks(text, listOf(d(0, 8, 0, 11), d(0, 0, 0, 3), d(0, 4, 0, 7)))
        assertEquals(listOf(0 to 3, 4 to 7, 8 to 11), spans(marks))
    }

    @Test
    fun tooManyProblemsKeepTheWorst() {
        val text = "x".repeat(10)
        val list = (0 until Problems.MAX + 50).map { d(0, 0, 0, 1, if (it < 40) Diagnostic.HINT else Diagnostic.ERROR) } + d(0, 2, 0, 3, Diagnostic.WARNING)
        val marks = Problems.marks(text, list)
        assertEquals(Problems.MAX, marks.size)
        assertTrue(marks.none { it.severity == Diagnostic.HINT })
    }

    @Test
    fun aMarkAfterAnEditMovesAndAMarkBeforeItStays() {
        val marks = listOf(ProblemMark(0, 3, 1, "a", null), ProblemMark(10, 14, 1, "b", null))
        // Two characters were typed at 5.
        val moved = Problems.shift(marks, 5, 0, 2)
        assertEquals(listOf(0 to 3, 12 to 16), spans(moved))
        // Four characters were cut from 5.
        assertEquals(listOf(0 to 3, 6 to 10), spans(Problems.shift(marks, 5, 4, 0)))
    }

    @Test
    fun aMarkThatAnEditTouchesIsDropped() {
        val marks = listOf(ProblemMark(4, 8, 1, "a", null))
        assertTrue(Problems.shift(marks, 6, 0, 1).isEmpty()) // typed inside it
        assertTrue(Problems.shift(marks, 2, 4, 0).isEmpty()) // cut over its start
        assertTrue(Problems.shift(marks, 7, 5, 1).isEmpty()) // cut over its end
        assertEquals(listOf(4 to 8), spans(Problems.shift(marks, 8, 0, 3))) // typed right after it
        assertEquals(listOf(7 to 11), spans(Problems.shift(marks, 4, 0, 3))) // typed right before it
    }

    @Test
    fun theProblemsAtAPlaceAreTheWorstFirst() {
        val marks = listOf(ProblemMark(0, 5, Diagnostic.WARNING, "w", null), ProblemMark(2, 4, Diagnostic.ERROR, "e", null), ProblemMark(8, 9, Diagnostic.ERROR, "far", null))
        assertEquals(listOf("e", "w"), Problems.at(marks, 3).map { it.message })
        assertEquals(listOf("w"), Problems.at(marks, 5).map { it.message }) // right at the end counts
        assertTrue(Problems.at(marks, 6).isEmpty())
    }

    @Test
    fun errorsAndWarningsAreCounted() {
        val marks = listOf(
            ProblemMark(0, 1, Diagnostic.ERROR, "", null), ProblemMark(1, 2, Diagnostic.ERROR, "", null),
            ProblemMark(2, 3, Diagnostic.WARNING, "", null), ProblemMark(3, 4, Diagnostic.HINT, "", null),
        )
        assertEquals(2 to 1, Problems.counts(marks))
    }

    @Test
    fun theLineAndCharacterOfEachMarkAreFoundTogether() {
        val text = "ab\ncdef\nghi"
        val marks = Problems.marks(text, listOf(d(0, 1, 0, 2), d(1, 2, 1, 4), d(2, 0, 2, 1)))
        assertEquals(listOf(0 to 1, 1 to 2, 2 to 0), Problems.positions(text, marks))
    }

    @Test
    fun theTitleSaysHowBadItIsWhatItSaysAndWhoSaidIt() {
        assertEquals("Error: missing semicolon (kotlin)", ProblemMark(0, 1, Diagnostic.ERROR, " missing semicolon\n", "kotlin").title)
        assertEquals("Warning: unused", ProblemMark(0, 1, Diagnostic.WARNING, "unused", null).title)
        assertEquals("Info: x", ProblemMark(0, 1, Diagnostic.INFO, "x", null).title)
        assertEquals("Hint: x", ProblemMark(0, 1, Diagnostic.HINT, "x", null).title)
    }
}
