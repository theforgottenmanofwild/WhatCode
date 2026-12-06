package com.whatcode.lsp

import org.junit.Assert.assertEquals
import org.junit.Test

class CompletionRankTest {

    private fun e(label: String, sort: String? = null, filter: String? = null, insert: String = label) =
        CompletionEntry(label, insert, null, sortText = sort, filterText = filter)

    @Test
    fun theLettersTypedDecideHowWellAnEntryFits() {
        assertEquals(0, CompletionRank.rank("println", "pri", true))
        assertEquals(1, CompletionRank.rank("println", "PRI", true))
        assertEquals(2, CompletionRank.rank("toPrintable", "print", true))
        assertEquals(3, CompletionRank.rank("getTextCursor", "gtc", true))
        assertEquals(-1, CompletionRank.rank("println", "xyz", true))
    }

    @Test
    fun withoutFuzzyOnlyTheBeginningCounts() {
        assertEquals(-1, CompletionRank.rank("toPrintable", "print", false))
        assertEquals(1, CompletionRank.rank("Print", "pri", false))
    }

    @Test
    fun noLettersFitEverything() {
        assertEquals(0, CompletionRank.rank("anything", "", false))
    }

    @Test
    fun theBestFitComesFirstAndTheServersOrderIsKeptWithinAFit() {
        val list = listOf(e("toPrint"), e("printB"), e("printA"), e("zzz"))
        assertEquals(listOf("printB", "printA", "toPrint"), CompletionRank.order(list, "print", true).map { it.label })
    }

    @Test
    fun aSortKeyFromTheServerDecidesWithinAFit() {
        val list = listOf(e("printB", sort = "2"), e("printA", sort = "1"))
        assertEquals(listOf("printA", "printB"), CompletionRank.order(list, "pri", true).map { it.label })
    }

    @Test
    fun theFilterTextIsWhatIsMatched() {
        val list = listOf(e("Label", filter = "other"), e("Second"))
        assertEquals(listOf("Label"), CompletionRank.order(list, "oth", true).map { it.label })
    }

    @Test
    fun anEntryThatAddsNothingIsLeftOut() {
        assertEquals(emptyList<String>(), CompletionRank.order(listOf(e("print")), "print", true).map { it.label })
    }
}
