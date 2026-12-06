package com.whatcode.lsp

import com.whatcode.editor.SyntaxRole
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticTokensTest {

    private val legend = SemanticLegend(
        listOf("class", "function", "variable", "parameter", "keyword", "property", "enumMember"),
        listOf("declaration", "readonly", "deprecated"),
    )

    private fun codeOf(role: SyntaxRole) = role.ordinal + 1

    private fun runs(text: String, vararg data: Int) = SemanticTokens.runs(data, legend, text)

    private fun SemanticRuns.starts() = from.copyOf(size).toList()
    private fun SemanticRuns.ends() = to.copyOf(size).toList()
    private fun SemanticRuns.codes() = code.copyOf(size).toList()

    // ------------------------------------------------------------------ reading the numbers

    @Test
    fun aTokenIsPlacedByLinesAndCharactersDownFromTheOneBefore() {
        val text = "class Foo {\n  val x = bar(1)\n}"
        // Foo on line 0 from character 6; bar on the next line from character 10 (a new line starts counting at 0 again).
        val r = runs(text, 0, 6, 3, 0, 0, 1, 10, 3, 1, 0)
        assertEquals(listOf(6, 22), r.starts())
        assertEquals(listOf(9, 25), r.ends())
        assertEquals(listOf(codeOf(SyntaxRole.TYPE), codeOf(SyntaxRole.FUNCTION)), r.codes())
        assertEquals("Foo", text.substring(r.from[0], r.to[0]))
        assertEquals("bar", text.substring(r.from[1], r.to[1]))
    }

    @Test
    fun onTheSameLineTheCharacterIsCountedFromTheStartOfTheTokenBefore() {
        val text = "Foo bar baz"
        val r = runs(text, 0, 0, 3, 0, 0, 0, 4, 3, 1, 0, 0, 4, 3, 0, 0)
        assertEquals(listOf(0, 4, 8), r.starts())
        assertEquals(listOf(3, 7, 11), r.ends())
    }

    @Test
    fun whatTheBuiltInHighlighterKnowsWellIsLeftToIt() {
        // A keyword (kind 4) gets no run, but the numbers after it are still counted from it.
        val r = runs("val Foo", 0, 0, 3, 4, 0, 0, 4, 3, 0, 0)
        assertEquals(1, r.size)
        assertEquals(4, r.from[0])
    }

    @Test
    fun aTokenThatDoesNotFitTheTextIsLeftOutAndNeverMakesAWrongColour() {
        // The line is not there: reading stops, and what came before stays.
        assertEquals(0, runs("ab", 3, 0, 1, 0, 0).size)
        assertEquals(1, runs("ab\ncd", 0, 0, 1, 0, 0, 5, 0, 1, 0, 0).size)
        // Beyond the end of its line.
        assertEquals(0, runs("ab\ncd", 0, 5, 2, 0, 0).size)
        // A length of nothing, an unknown kind.
        assertEquals(0, runs("abc", 0, 0, 0, 0, 0).size)
        assertEquals(0, runs("abc", 0, 0, 2, 99, 0).size)
        // Cut at the end of the line, never run into the next.
        val cut = runs("ab\ncd", 0, 0, 10, 0, 0)
        assertEquals(listOf(0), cut.starts())
        assertEquals(listOf(2), cut.ends())
    }

    @Test
    fun aTokenThatWouldOverlapTheOneBeforeIsDropped() {
        // 0..5, then one at 3 (inside the first, dropped), then one 4 along from that one's start (at 7, kept).
        val r = runs("abcdefghij", 0, 0, 5, 0, 0, 0, 3, 4, 1, 0, 0, 4, 2, 1, 0)
        assertEquals(listOf(0, 7), r.starts())
        assertEquals(listOf(5, 9), r.ends())
    }

    @Test
    fun damagedNumbersStopTheReadingBeforeThem() {
        val r = runs("abc def", 0, 0, 3, 0, 0, -1, 0, 2, 0, 0, 0, 4, 3, 0, 0)
        assertEquals(1, r.size)
        assertEquals(0, runs("abc", 1, 2).size) // not even one whole token
        assertEquals(0, SemanticTokens.runs(IntArray(0), legend, "abc").size)
    }

    @Test
    fun linesAreCountedTheWayTheServerCountsThem() {
        val text = "a\r\nBb\nCc\rDd"
        val r = runs(text, 1, 0, 2, 0, 0, 1, 0, 2, 1, 0, 1, 1, 1, 1, 0)
        assertEquals("Bb", text.substring(r.from[0], r.to[0]))
        assertEquals("Cc", text.substring(r.from[1], r.to[1]))
        assertEquals("d", text.substring(r.from[2], r.to[2]))
    }

    @Test
    fun anEmojiBeforeANameCountsAsTwoCharacters() {
        val text = "😀 Foo"
        val r = runs(text, 0, 3, 3, 0, 0)
        assertEquals("Foo", text.substring(r.from[0], r.to[0]))
    }

    @Test
    fun aHugeAnswerIsReadOnlyAsFarAsTheLimit() {
        val n = SemanticTokens.MAX_TOKENS + 10
        val data = IntArray(n * 5)
        for (i in 0 until n) { data[i * 5] = if (i == 0) 0 else 1; data[i * 5 + 2] = 1 }
        val text = "x\n".repeat(n)
        assertEquals(SemanticTokens.MAX_TOKENS, SemanticTokens.runs(data, legend, text).size)
    }

    // ------------------------------------------------------------------ what a name is coloured with

    @Test
    fun namesGetTheColourOfWhatTheyAre() {
        assertEquals(codeOf(SyntaxRole.TYPE), SemanticTokens.codeOf("class", emptySet()))
        assertEquals(codeOf(SyntaxRole.TYPE), SemanticTokens.codeOf("typeParameter", emptySet()))
        assertEquals(codeOf(SyntaxRole.FUNCTION), SemanticTokens.codeOf("method", emptySet()))
        assertEquals(codeOf(SyntaxRole.PROPERTY), SemanticTokens.codeOf("property", emptySet()))
        assertEquals(codeOf(SyntaxRole.CONSTANT), SemanticTokens.codeOf("enumMember", emptySet()))
    }

    @Test
    fun aVariableIsOrdinaryTextUnlessItCannotChange() {
        assertEquals(SemanticTokens.PLAIN, SemanticTokens.codeOf("variable", emptySet()))
        assertEquals(SemanticTokens.PLAIN, SemanticTokens.codeOf("parameter", setOf("declaration")))
        assertEquals(codeOf(SyntaxRole.CONSTANT), SemanticTokens.codeOf("variable", setOf("readonly")))
    }

    @Test
    fun keywordsStringsNumbersCommentsAndUnknownKindsStayWithTheHighlighter() {
        for (t in listOf("keyword", "string", "number", "comment", "operator", "regexp", "modifier", "somethingNew")) {
            assertEquals(t, -1, SemanticTokens.codeOf(t, emptySet()))
        }
    }

    @Test
    fun aDeprecatedNameIsMarkedAndKeepsItsColour() {
        val code = SemanticTokens.codeOf("function", setOf("deprecated"))
        assertTrue(code and SemanticTokens.DEPRECATED_BIT != 0)
        assertEquals(SyntaxRole.FUNCTION, SemanticTokens.roleOf(code))
        val plain = SemanticTokens.codeOf("variable", setOf("deprecated"))
        assertNull(SemanticTokens.roleOf(plain))
        assertTrue(plain and SemanticTokens.DEPRECATED_BIT != 0)
    }

    @Test
    fun theModifierBitsAreReadByTheNamesTheServerGaveThem() {
        // Bit 2 is "deprecated" in this legend, bit 1 "readonly".
        val r = runs("Foo", 0, 0, 3, 1, 0b100, 0, 0, 0, 0, 0)
        assertTrue(r.code[0] and SemanticTokens.DEPRECATED_BIT != 0)
        val c = runs("FOO", 0, 0, 3, 2, 0b010)
        assertEquals(codeOf(SyntaxRole.CONSTANT), c.code[0])
        // A bit the legend does not name means nothing.
        val x = runs("FOO", 0, 0, 3, 2, 0b1000)
        assertEquals(SemanticTokens.PLAIN, x.code[0])
    }

    @Test
    fun everyRoleOfACodeComesFromTheEditorsOwnRoles() {
        for (role in SyntaxRole.values()) assertEquals(role, SemanticTokens.roleOf(codeOf(role)))
        assertNull(SemanticTokens.roleOf(SemanticTokens.PLAIN))
        assertNull(SemanticTokens.roleOf(SyntaxRole.values().size + 5))
    }

    @Test
    fun theKindsAndModifiersTheEditorDeclaresAreListedOnce() {
        assertEquals(SemanticTokens.TYPES.size, SemanticTokens.TYPES.toSet().size)
        assertEquals(SemanticTokens.MODIFIERS.size, SemanticTokens.MODIFIERS.toSet().size)
        assertTrue("deprecated" in SemanticTokens.MODIFIERS && "readonly" in SemanticTokens.MODIFIERS)
    }

    // ------------------------------------------------------------------ keeping the list up to date

    private fun ints(vararg n: Int) = n

    @Test
    fun editsReplaceInsertAndDeleteNumbersOfTheListThatIsKnown() {
        val old = ints(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
        assertArrayEquals(ints(1, 2, 99, 6, 7, 8, 9, 10), SemanticTokens.applyEdits(old, listOf(SemanticEdit(2, 3, ints(99))))!!)
        assertArrayEquals(ints(1, 2, 3, 4, 5, 0, 0, 6, 7, 8, 9, 10), SemanticTokens.applyEdits(old, listOf(SemanticEdit(5, 0, ints(0, 0))))!!)
        assertArrayEquals(ints(1, 2, 3, 4, 5), SemanticTokens.applyEdits(old, listOf(SemanticEdit(5, 5, ints())))!!)
        assertArrayEquals(ints(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11), SemanticTokens.applyEdits(old, listOf(SemanticEdit(0, 0, ints(0)), SemanticEdit(10, 0, ints(11))))!!)
        assertArrayEquals(old, SemanticTokens.applyEdits(old, emptyList())!!)
    }

    @Test
    fun everyEditIsAPlaceInTheListBeforeAnyEditWasMade() {
        val old = ints(1, 2, 3, 4, 5, 6)
        // Out of order on purpose: the positions are all those of the old list.
        val edits = listOf(SemanticEdit(4, 1, ints(50, 51)), SemanticEdit(0, 1, ints(10)))
        assertArrayEquals(ints(10, 2, 3, 4, 50, 51, 6), SemanticTokens.applyEdits(old, edits)!!)
    }

    @Test
    fun anEditThatDoesNotFitMeansTheListMustBeAskedForAgain() {
        val old = ints(1, 2, 3)
        assertNull(SemanticTokens.applyEdits(old, listOf(SemanticEdit(2, 5, ints()))))
        assertNull(SemanticTokens.applyEdits(old, listOf(SemanticEdit(4, 0, ints(1)))))
        assertNull(SemanticTokens.applyEdits(old, listOf(SemanticEdit(-1, 0, ints(1)))))
        assertNull(SemanticTokens.applyEdits(old, listOf(SemanticEdit(0, -1, ints()))))
        assertNull(SemanticTokens.applyEdits(old, listOf(SemanticEdit(0, 2, ints()), SemanticEdit(1, 1, ints())))) // overlapping
    }

    // ------------------------------------------------------------------ when to ask, and for how much

    @Test
    fun aSmallFileIsAskedAboutWholeAndABigOneInParts() {
        val limit = 300_000
        assertEquals(SemanticTokens.Plan.FULL, SemanticTokens.plan(100, limit, full = true, range = true))
        assertEquals(SemanticTokens.Plan.RANGE, SemanticTokens.plan(SemanticTokens.RANGE_ABOVE + 1, limit, full = true, range = true))
        assertEquals(SemanticTokens.Plan.FULL, SemanticTokens.plan(SemanticTokens.RANGE_ABOVE + 1, limit, full = true, range = false))
        assertEquals(SemanticTokens.Plan.RANGE, SemanticTokens.plan(100, limit, full = false, range = true))
    }

    @Test
    fun aFileLongerThanTheLimitOrAServerWithNothingGetsNoColours() {
        assertEquals(SemanticTokens.Plan.NONE, SemanticTokens.plan(300_001, 300_000, full = true, range = true))
        assertEquals(SemanticTokens.Plan.FULL, SemanticTokens.plan(300_000, 300_000, full = true, range = false))
        assertEquals(SemanticTokens.Plan.NONE, SemanticTokens.plan(10, 300_000, full = false, range = false))
    }

    // ------------------------------------------------------------------ the server's answers

    private fun json(s: String) = Json.parse(s)

    @Test
    fun theAnswerForAWholeFileIsItsNumbersAndTheIdToAskChangesWith() {
        val d = Lsp.semanticData(json("""{"resultId":"7","data":[0,1,2,3,4]}"""))!!
        assertEquals("7", d.resultId)
        assertArrayEquals(ints(0, 1, 2, 3, 4), d.data)
        assertNull(Lsp.semanticData(json("""{"data":[1]}"""))!!.resultId)
    }

    @Test
    fun anAnswerThatIsNoListOfNumbersIsNothing() {
        assertNull(Lsp.semanticData(null))
        assertNull(Lsp.semanticData(json("""[1,2]""")))
        assertNull(Lsp.semanticData(json("""{"resultId":"1"}""")))
        assertNull(Lsp.semanticData(json("""{"data":[1,"x",3,4,5]}""")))
        assertNull(Lsp.semanticData(json("""{"data":"nope"}""")))
        assertNotNull(Lsp.semanticData(json("""{"data":[]}""")))
    }

    @Test
    fun anAnswerLongerThanWhatIsUsedIsRefused() {
        val long = (0 until SemanticTokens.MAX_TOKENS * 5 + 1).joinToString(",", "{\"data\":[", "]}") { "0" }
        assertNull(Lsp.semanticData(json(long)))
    }

    @Test
    fun theAnswerForChangesIsTheEditsOrTheWholeListAgain() {
        val edits = Lsp.semanticDelta(json("""{"resultId":"8","edits":[{"start":5,"deleteCount":5,"data":[1,2,3,4,5]},{"start":20,"deleteCount":0}]}"""))!!
        assertEquals("8", edits.resultId)
        assertNull(edits.full)
        assertEquals(2, edits.edits.size)
        assertEquals(5, edits.edits[0].start)
        assertEquals(5, edits.edits[0].deleteCount)
        assertArrayEquals(ints(1, 2, 3, 4, 5), edits.edits[0].data)
        assertEquals(0, edits.edits[1].data.size)

        val whole = Lsp.semanticDelta(json("""{"resultId":"9","data":[1,2,3,4,5]}"""))!!
        assertArrayEquals(ints(1, 2, 3, 4, 5), whole.full!!)
        assertTrue(whole.edits.isEmpty())
    }

    @Test
    fun brokenAnswersForChangesAreNothing() {
        assertNull(Lsp.semanticDelta(null))
        assertNull(Lsp.semanticDelta(json("""{"resultId":"1"}""")))
        assertNull(Lsp.semanticDelta(json("""{"edits":[5]}""")))
        assertNull(Lsp.semanticDelta(json("""{"data":[1,"a"]}""")))
        assertFalse(Lsp.semanticDelta(json("""{"edits":[]}""")) == null)
    }
}
