package com.whatcode.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How code lenses are put in place and kept there while the text is typed in, which are asked to be filled in, what is
 * written for each and what a tap does. No editor and no server: only the rules.
 */
class CodeLensesTest {

    private fun command(title: String, name: String = "test.run", vararg args: Any?) = LspCommand(title, name, args.toList())

    private fun lens(line: Int, title: String?, character: Int = 0, raw: Boolean = true, stale: Boolean = false) = CodeLens(
        line, character, line, character + 3, title?.let { command(it) }, if (raw) mapOf("data" to line) else null, stale,
    )

    private fun placed(offset: Int, title: String?, raw: Boolean = true) = PlacedLens(offset, lens(0, title, raw = raw))

    // ------------------------------------------------------------------ when to ask

    @Test
    fun aFileGetsLensesWhenItIsNotEmptyAndNotLongerThanTheLimit() {
        assertTrue(CodeLenses.allowed(1, 200_000))
        assertTrue(CodeLenses.allowed(200_000, 200_000))
        assertFalse(CodeLenses.allowed(200_001, 200_000))
        assertFalse(CodeLenses.allowed(0, 200_000))
    }

    // ------------------------------------------------------------------ places

    @Test
    fun lensesAreMadeIntoPlacesInTheTextInOrder() {
        val text = "class A {\n  run() {}\n}"
        val out = CodeLenses.place(text, listOf(lens(1, "Run"), lens(0, "1 reference")))
        assertEquals(listOf(0, 10), out.map { it.offset })
        assertEquals(listOf("1 reference", "Run"), out.map { it.lens.command?.title })
    }

    @Test
    fun theSameWordsAtTheSamePlaceAreOneLensAndALensOnALineThatIsNotThereIsLeftOut() {
        val out = CodeLenses.place("a\nb", listOf(lens(0, "2 references"), lens(0, "2 references"), lens(0, "Run"), lens(9, "x"), lens(-1, "y")))
        assertEquals(listOf("2 references", "Run"), out.map { it.lens.command?.title })
    }

    @Test
    fun noLensesIsAnEmptyList() {
        assertTrue(CodeLenses.place("abc", emptyList()).isEmpty())
    }

    @Test
    fun noMoreThanTheLimitArePlaced() {
        val text = "x\n".repeat(CodeLenses.MAX_LENSES + 50)
        val many = (0 until CodeLenses.MAX_LENSES + 50).map { lens(it, "n$it") }
        assertEquals(CodeLenses.MAX_LENSES, CodeLenses.place(text, many).size)
    }

    // ------------------------------------------------------------------ keeping their place

    @Test
    fun typingBeforeALensMovesItAndTypingAfterItLeavesItWhereItIs() {
        val list = listOf(placed(10, "a"), placed(30, "b"))
        val out = CodeLenses.shift(list, at = 20, removed = 0, added = 5)
        assertEquals(listOf(10, 35), out.map { it.offset })
        val back = CodeLenses.shift(out, at = 0, removed = 4, added = 0)
        assertEquals(listOf(6, 31), back.map { it.offset })
    }

    @Test
    fun aLensInsideWhatWasReplacedGoesBecauseTheServerWillSayAgainWhatBelongsThere() {
        val list = listOf(placed(5, "a"), placed(15, "b"), placed(40, "c"))
        val out = CodeLenses.shift(list, at = 10, removed = 10, added = 2)
        assertEquals(listOf("a", "c"), out.map { it.lens.command?.title })
        assertEquals(listOf(5, 32), out.map { it.offset })
    }

    @Test
    fun aLensAtTheEdgeOfAChangeStays() {
        val list = listOf(placed(10, "start"), placed(20, "end"))
        val out = CodeLenses.shift(list, at = 10, removed = 10, added = 3)
        assertEquals(listOf("start", "end"), out.map { it.lens.command?.title })
        assertEquals(listOf(10, 13), out.map { it.offset })
    }

    @Test
    fun nothingTouchedGivesTheSameListBack() {
        val list = listOf(placed(5, "a"))
        assertSame(list, CodeLenses.shift(list, at = 50, removed = 0, added = 0))
        assertTrue(CodeLenses.shift(emptyList(), 0, 1, 1).isEmpty())
    }

    // ------------------------------------------------------------------ the words of an earlier answer

    @Test
    fun aLensTheServerHasNotFilledInKeepsTheWordsOfTheOneThatWasThereBeforeAndIsStale() {
        val old = listOf(placed(0, "3 references"))
        val fresh = listOf(PlacedLens(0, lens(0, null)))
        val out = CodeLenses.carryOver(old, fresh).single()
        assertEquals("3 references", out.lens.command?.title)
        assertTrue(out.lens.stale)
        // What is asked of the server later is still the new lens as it was sent.
        assertEquals(mapOf("data" to 0), out.lens.raw)
    }

    @Test
    fun aLensThatIsFilledInAlreadyOrHasNothingBeforeItIsAsItCame() {
        val old = listOf(placed(0, "3 references"))
        val filled = PlacedLens(0, lens(0, "4 references"))
        val elsewhere = PlacedLens(40, lens(3, null))
        val out = CodeLenses.carryOver(old, listOf(filled, elsewhere))
        assertSame(filled, out[0])
        assertSame(elsewhere, out[1])
        assertFalse(out[0].lens.stale)
        assertNull(out[1].lens.command)
    }

    // ------------------------------------------------------------------ which are filled in

    @Test
    fun theLensesOnAndAroundTheScreenThatAreEmptyOrStaleAreAskedForOncePerAnswer() {
        val list = listOf(
            PlacedLens(5, lens(0, null)),
            PlacedLens(15, lens(1, "done")),
            PlacedLens(25, lens(2, "old", stale = true)),
            PlacedLens(35, lens(3, null)),
            PlacedLens(500, lens(9, null)),
        )
        val first = CodeLenses.toResolve(list, 0, 100)
        assertEquals(listOf(5, 25, 35), first.map { it.offset })
        for (p in first) p.tried = true
        assertTrue(CodeLenses.toResolve(list, 0, 100).isEmpty())
        assertEquals(listOf(500), CodeLenses.toResolve(list, 100, 600).map { it.offset })
    }

    @Test
    fun aLensWithNothingToHandBackIsNeverAskedFor() {
        val list = listOf(PlacedLens(5, lens(0, null, raw = false)))
        assertTrue(CodeLenses.toResolve(list, 0, 100).isEmpty())
    }

    @Test
    fun noMoreThanTheLimitAreAskedForAtOnce() {
        val list = (0 until 50).map { PlacedLens(it * 10, lens(it, null)) }
        assertEquals(CodeLenses.BATCH, CodeLenses.toResolve(list, 0, 10_000, CodeLenses.BATCH).size)
        assertEquals(3, CodeLenses.toResolve(list, 0, 10_000, 3).size)
    }

    @Test
    fun theFirstLensAtOrAfterAPlaceIsFoundInAnOrderedList() {
        val list = listOf(placed(5, "a"), placed(10, "b"), placed(10, "c"), placed(20, "d"))
        assertEquals(0, CodeLenses.firstAtOrAfter(list, 0))
        assertEquals(1, CodeLenses.firstAtOrAfter(list, 6))
        assertEquals(1, CodeLenses.firstAtOrAfter(list, 10))
        assertEquals(3, CodeLenses.firstAtOrAfter(list, 11))
        assertEquals(4, CodeLenses.firstAtOrAfter(list, 21))
        assertEquals(0, CodeLenses.firstAtOrAfter(emptyList(), 3))
    }

    // ------------------------------------------------------------------ what is written

    @Test
    fun theWordsAreOnOneLineAndCutWithAnEllipsisWhenTooLong() {
        assertEquals("3 references", CodeLenses.title(lens(0, "  3\n references ")))
        val long = "x".repeat(CodeLenses.CHIP_MAX + 20)
        val cut = CodeLenses.title(lens(0, long))
        assertEquals(CodeLenses.CHIP_MAX, cut.length)
        assertTrue(cut.endsWith("\u2026"))
        assertEquals("", CodeLenses.title(lens(0, null)))
    }

    @Test
    fun aLensNotFilledInHasNoChipAndAChipThatSaysTheSameAsTheOneBeforeIsLeftOut() {
        val group = listOf(placed(0, null), placed(0, "2 references"), placed(0, "2 references"), placed(0, "Run test"))
        val chips = CodeLenses.chips(group)
        assertEquals(listOf("2 references", "Run test"), chips.map { it.text })
        assertTrue(chips.all { it.rest.isEmpty() })
    }

    @Test
    fun theChoiceOfWhichLensesToShowIsAppliedOnceTheirWordsAreKnown() {
        val show = PlacedLens(0, CodeLens(0, 0, 0, 1, command("1 reference", CodeLenses.SHOW_REFERENCES), null))
        val run = placed(0, "Run test")
        val unfilled = placed(0, null)
        val onlyRuns = { c: LspCommand? -> LspUiSettings.LensKinds.COMMANDS.allows(c) }
        assertEquals(listOf("Run test"), CodeLenses.chips(listOf(show, run, unfilled), onlyRuns).map { it.text })
        val onlyPlaces = { c: LspCommand? -> LspUiSettings.LensKinds.REFERENCES.allows(c) }
        assertEquals(listOf("1 reference"), CodeLenses.chips(listOf(show, run, unfilled), onlyPlaces).map { it.text })
    }

    // ------------------------------------------------------------------ what a tap does

    private fun place(uri: String, line: Int) = mapOf(
        "uri" to uri, "range" to mapOf("start" to mapOf("line" to line, "character" to 2), "end" to mapOf("line" to line, "character" to 5)),
    )

    @Test
    fun aLensThatListsPlacesGivesThemFromTheThirdArgument() {
        val places = listOf(place("file:///a.ts", 4), place("file:///b.ts", 9))
        val cmd = command("2 references", CodeLenses.SHOW_REFERENCES, "file:///a.ts", mapOf("line" to 0, "character" to 0), places)
        val action = CodeLenses.actionOf(cmd) as CodeLenses.Action.ShowReferences
        assertEquals(listOf("file:///a.ts", "file:///b.ts"), action.places.map { it.uri })
        assertEquals(listOf(4, 9), action.places.map { it.line })
        assertEquals(2, action.places[0].character)
        assertTrue(CodeLenses.isReference(cmd))
    }

    @Test
    fun theOtherNamesServersGiveToALensThatListsPlacesAreReadTheSameWay() {
        for (name in listOf("editor.action.peekLocations", "rust-analyzer.showReferences")) {
            val cmd = command("1 implementation", name, "file:///a.rs", null, listOf(place("file:///c.rs", 1)))
            val action = CodeLenses.actionOf(cmd) as CodeLenses.Action.ShowReferences
            assertEquals("file:///c.rs", action.places.single().uri)
            assertTrue(CodeLenses.isReference(cmd))
        }
    }

    @Test
    fun aLensThatListsPlacesButGivesNoneListsNone() {
        val cmd = command("0 references", CodeLenses.SHOW_REFERENCES, "file:///a.ts")
        assertTrue((CodeLenses.actionOf(cmd) as CodeLenses.Action.ShowReferences).places.isEmpty())
        val junk = command("x", CodeLenses.SHOW_REFERENCES, "file:///a.ts", null, "not a list")
        assertTrue((CodeLenses.actionOf(junk) as CodeLenses.Action.ShowReferences).places.isEmpty())
    }

    @Test
    fun anyOtherCommandIsRunByTheServerAndACommandWithNoNameDoesNothing() {
        val run = command("Run test", "gopls.run_tests", mapOf("URI" to "file:///a_test.go"))
        val action = CodeLenses.actionOf(run) as CodeLenses.Action.Run
        assertSame(run, action.command)
        assertFalse(CodeLenses.isReference(run))
        assertSame(CodeLenses.Action.None, CodeLenses.actionOf(command("nothing", "")))
        assertFalse(CodeLenses.isReference(null))
    }
}
