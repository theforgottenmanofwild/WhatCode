package com.whatcode.palette

import org.junit.Assert.assertEquals
import org.junit.Test

class CommandSearchTest {

    private fun cmd(id: String, title: String = id) = Command(id, title) {}

    private fun ids(commands: List<Command>) = commands.map { it.id }

    private val three = listOf(cmd("a", "Alpha"), cmd("b", "Beta"), cmd("c", "Gamma"))

    @Test
    fun withNothingTypedAndNothingRecentTheOrderIsKept() {
        assertEquals(listOf("a", "b", "c"), ids(CommandSearch.find(three, "", emptyList())))
        assertEquals(listOf("a", "b", "c"), ids(CommandSearch.find(three, "  ", emptyList())))
    }

    @Test
    fun withNothingTypedTheRecentOnesComeFirstLastUsedFirst() {
        assertEquals(listOf("c", "b", "a"), ids(CommandSearch.find(three, "", listOf("c", "b"))))
    }

    @Test
    fun aRecentCommandThatIsGoneIsLeftOut() {
        assertEquals(listOf("b", "a", "c"), ids(CommandSearch.find(three, "", listOf("b", "gone"))))
    }

    @Test
    fun aQueryLeavesOutWhatDoesNotFit() {
        assertEquals(listOf("b"), ids(CommandSearch.find(three, "bet", emptyList())))
        assertEquals(emptyList<String>(), ids(CommandSearch.find(three, "zzz", emptyList())))
    }

    @Test
    fun theBestFitComesFirstAndOfTwoEqualsTheShorterTitle() {
        val commands = listOf(cmd("as", "Save as"), cmd("auto", "Autosave"), cmd("s", "Save"))
        assertEquals(listOf("s", "as", "auto"), ids(CommandSearch.find(commands, "save", emptyList())))
    }

    @Test
    fun ofTwoEqualFitsTheRecentOneComesFirst() {
        val commands = listOf(cmd("x", "Alpha"), cmd("y", "Alpho"))
        assertEquals(listOf("x", "y"), ids(CommandSearch.find(commands, "al", emptyList())))
        assertEquals(listOf("y", "x"), ids(CommandSearch.find(commands, "al", listOf("y"))))
    }

    @Test
    fun ofTwoRecentOnesTheLaterUsedComesFirst() {
        val commands = listOf(cmd("x", "Alpha"), cmd("y", "Alpho"))
        assertEquals(listOf("y", "x"), ids(CommandSearch.find(commands, "al", listOf("y", "x"))))
        assertEquals(listOf("x", "y"), ids(CommandSearch.find(commands, "al", listOf("x", "y"))))
    }

    @Test
    fun aRecentCommandDoesNotBeatAClearlyBetterFit() {
        val commands = listOf(cmd("auto", "Autosave"), cmd("s", "Save"))
        assertEquals(listOf("s", "auto"), ids(CommandSearch.find(commands, "save", listOf("auto"))))
    }

    @Test
    fun aRecentCommandBeatsAnAlmostAsGoodFit() {
        // "Save as" and "Save" both fit "sav"; the recent one goes first although it is the longer title.
        val commands = listOf(cmd("s", "Save"), cmd("as", "Save as"))
        assertEquals(listOf("as", "s"), ids(CommandSearch.find(commands, "sav", listOf("as"))))
    }

    @Test
    fun nothingToListGivesNothing() {
        assertEquals(emptyList<String>(), ids(CommandSearch.find(emptyList(), "x", listOf("a"))))
        assertEquals(emptyList<String>(), ids(CommandSearch.find(emptyList(), "", listOf("a"))))
    }
}
