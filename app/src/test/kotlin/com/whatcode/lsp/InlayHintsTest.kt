package com.whatcode.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** When hints are asked for, how they keep their place while the text is typed in, and what is written for each. */
class InlayHintsTest {

    private fun hint(line: Int, character: Int, label: String, kind: Int = InlayHints.TYPE) =
        InlayHint(line, character, label, kind, null, null, emptyList())

    private fun placed(offset: Int, label: String = "x") = PlacedHint(offset, hint(0, 0, label))

    // ------------------------------------------------------------------ when to ask

    @Test
    fun aSmallFileIsAskedAboutWholeALongOneAScreenfulAndAHugeOneNotAtAll() {
        assertEquals(InlayHints.Plan.FULL, InlayHints.plan(10, 100_000))
        assertEquals(InlayHints.Plan.FULL, InlayHints.plan(InlayHints.WHOLE_BELOW, 100_000))
        assertEquals(InlayHints.Plan.RANGE, InlayHints.plan(InlayHints.WHOLE_BELOW + 1, 100_000))
        assertEquals(InlayHints.Plan.RANGE, InlayHints.plan(100_000, 100_000))
        assertEquals(InlayHints.Plan.NONE, InlayHints.plan(100_001, 100_000))
        // A person who lowers the limit below the size of a whole-file ask gets nothing for the files above it.
        assertEquals(InlayHints.Plan.NONE, InlayHints.plan(20_000, 10_000))
    }

    // ------------------------------------------------------------------ places

    @Test
    fun hintsAreMadeIntoPlacesInTheTextInOrder() {
        val text = "const a = 1\nlet b"
        val out = InlayHints.place(text, listOf(hint(1, 5, ": number"), hint(0, 7, ": number")))
        assertEquals(listOf(7, 17), out.map { it.offset })
    }

    @Test
    fun theSameWordsAtTheSamePlaceAreOneHintAndAHintOnALineThatIsNotThereIsLeftOut() {
        val text = "a\nb"
        val out = InlayHints.place(text, listOf(hint(0, 1, ": T"), hint(0, 1, ": T"), hint(0, 1, ": U"), hint(9, 0, ": T")))
        assertEquals(listOf(": T", ": U"), out.map { it.hint.label })
    }

    @Test
    fun noHintsIsAnEmptyList() {
        assertTrue(InlayHints.place("abc", emptyList()).isEmpty())
    }

    @Test
    fun noMoreThanTheLimitAreKept() {
        val text = "x\n".repeat(InlayHints.MAX_HINTS + 50)
        val many = (0 until InlayHints.MAX_HINTS + 50).map { hint(it, 1, ": T") }
        assertEquals(InlayHints.MAX_HINTS, InlayHints.place(text, many).size)
    }

    // ------------------------------------------------------------------ typing

    @Test
    fun hintsAfterTheChangeMoveAndHintsBeforeItStay() {
        val a = placed(5); val b = placed(20)
        val out = InlayHints.shift(listOf(a, b), at = 10, removed = 0, added = 3)
        assertEquals(listOf(5, 23), out.map { it.offset })
        val back = InlayHints.shift(out, at = 10, removed = 3, added = 0)
        assertEquals(listOf(5, 20), back.map { it.offset })
    }

    @Test
    fun aHintInsideWhatWasReplacedGoesBecauseTheServerWillSayAgain() {
        val a = placed(5); val b = placed(10); val c = placed(20)
        val out = InlayHints.shift(listOf(a, b, c), at = 8, removed = 4, added = 1)
        assertEquals(listOf(5, 17), out.map { it.offset })
    }

    @Test
    fun aHintExactlyWhereTheTextIsInsertedStaysBeforeIt() {
        val a = placed(5)
        assertEquals(listOf(5), InlayHints.shift(listOf(a), at = 5, removed = 0, added = 2).map { it.offset })
    }

    @Test
    fun theSameListComesBackWhenNothingWasDropped() {
        val list = listOf(placed(1), placed(30))
        assertSame(list, InlayHints.shift(list, at = 10, removed = 2, added = 2))
        val empty = emptyList<PlacedHint>()
        assertSame(empty, InlayHints.shift(empty, at = 0, removed = 1, added = 0))
    }

    // ------------------------------------------------------------------ lines

    @Test
    fun theStartAndEndOfALineAreFoundFromAnyPlaceInIt() {
        val t = "ab\ncd\r\nef"
        assertEquals(2, InlayHints.lineEnd(t, 0))
        assertEquals(2, InlayHints.lineEnd(t, 2))
        assertEquals(5, InlayHints.lineEnd(t, 4))
        assertEquals(9, InlayHints.lineEnd(t, 9))
        assertEquals(0, InlayHints.lineStart(t, 2))
        assertEquals(3, InlayHints.lineStart(t, 5))
        assertEquals(7, InlayHints.lineStart(t, 9))
        // An offset outside the text is taken to the nearest edge.
        assertEquals(9, InlayHints.lineEnd(t, 500))
        assertEquals(0, InlayHints.lineStart(t, -4))
    }

    // ------------------------------------------------------------------ the words of a chip

    @Test
    fun aTypeIsWrittenWithTheNameItBelongsTo() {
        val t = "let count = 1"
        assertEquals("count: number", InlayHints.chipText(t, 9, hint(0, 9, ": number")))
        // A label with no colon is separated from the name by a space.
        assertEquals("count number", InlayHints.chipText(t, 9, hint(0, 9, "number")))
    }

    @Test
    fun aReturnTypeFollowsNoNameAndIsWrittenWithAnArrow() {
        val t = "fun foo()"
        assertEquals("\u2192 Unit", InlayHints.chipText(t, 9, hint(0, 9, ": Unit")))
        assertEquals("Unit", InlayHints.chipText(t, 9, hint(0, 9, "Unit")))
    }

    @Test
    fun aParameterNameIsWrittenWithTheStartOfItsArgument() {
        val t = "connect(\"host\", 80)"
        assertEquals("host: \"host\"", InlayHints.chipText(t, 8, hint(0, 8, "host:", InlayHints.PARAMETER)))
        assertEquals("port: 80", InlayHints.chipText(t, 16, hint(0, 16, "port:", InlayHints.PARAMETER)))
    }

    @Test
    fun anArgumentThatIsACallIsTakenWholeAndALongOneIsCut() {
        assertEquals("a(b, c)", InlayHints.argumentAfter("f(a(b, c), 2)", 2))
        assertEquals("a".repeat(14), InlayHints.argumentAfter("f(" + "a".repeat(40) + ")", 2))
        // A string that does not end on the line stops at its end.
        assertEquals("\"abc", InlayHints.argumentAfter("f(\"abc\nx\")", 2))
        assertEquals("", InlayHints.argumentAfter("f(", 2))
        assertEquals("", InlayHints.argumentAfter("f()", 2))
    }

    @Test
    fun aParameterNameWithNoArgumentAfterItIsWrittenAlone() {
        assertEquals("port:", InlayHints.chipText("f(", 2, hint(0, 2, "port:", InlayHints.PARAMETER)))
    }

    @Test
    fun aHintOfAnotherKindIsWrittenWithTheNameBeforeIt() {
        val t = "x = 1"
        assertEquals("x: T", InlayHints.chipText(t, 1, hint(0, 1, ": T", 0)))
        assertEquals("x T", InlayHints.chipText(t, 1, hint(0, 1, "T", 0)))
        assertEquals("T", InlayHints.chipText("(1)", 0, hint(0, 0, "T", 0)))
    }

    @Test
    fun aLabelOnSeveralLinesIsWrittenOnOne() {
        assertEquals("a b", InlayHints.chipText("ab", 0, hint(0, 0, "a\n   b", 0)))
    }

    @Test
    fun aLongChipIsCutWithAnEllipsis() {
        assertEquals("abc\u2026", InlayHints.cut("abcdef", 4))
        assertEquals("abc", InlayHints.cut("abc", 4))
        val out = InlayHints.chipText("v", 1, hint(0, 1, ": " + "T".repeat(100)))
        assertEquals(InlayHints.CHIP_MAX, out.length)
        assertTrue(out.endsWith("\u2026"))
    }

    // ------------------------------------------------------------------ the chips of a line

    @Test
    fun aChipThatSaysTheSameAsTheOneBeforeIsLeftOut() {
        val t = "let a = b"
        val group = listOf(PlacedHint(5, hint(0, 5, ": T")), PlacedHint(5, hint(0, 5, ": T")), PlacedHint(9, hint(0, 9, ": U")))
        assertEquals(listOf("a: T", "b: U"), InlayHints.chips(t, group).map { it.text })
    }

    @Test
    fun aHintWithNothingToWriteGivesNoChip() {
        // A label of white space is dropped when it is read; one that still gets here, with no name before it, writes nothing.
        assertTrue(InlayHints.chips("(", listOf(PlacedHint(0, hint(0, 0, "  ", 0)))).isEmpty())
    }

    @Test
    fun theFirstHintAtOrAfterAPlaceIsFoundInAnOrderedList() {
        val list = listOf(placed(2), placed(5), placed(5), placed(9))
        assertEquals(0, InlayHints.firstAtOrAfter(list, 0))
        assertEquals(0, InlayHints.firstAtOrAfter(list, 2))
        assertEquals(1, InlayHints.firstAtOrAfter(list, 3))
        assertEquals(1, InlayHints.firstAtOrAfter(list, 5))
        assertEquals(3, InlayHints.firstAtOrAfter(list, 6))
        assertEquals(4, InlayHints.firstAtOrAfter(list, 10))
        assertEquals(0, InlayHints.firstAtOrAfter(emptyList(), 3))
    }

    @Test
    fun theCardOfAHintHasAHeadingForItsKind() {
        assertEquals("Type", InlayHints.heading(hint(0, 0, ": T", InlayHints.TYPE)))
        assertEquals("Parameter name", InlayHints.heading(hint(0, 0, "p:", InlayHints.PARAMETER)))
        assertEquals("Hint", InlayHints.heading(hint(0, 0, "x", 0)))
    }
}
