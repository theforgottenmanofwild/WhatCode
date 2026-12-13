package com.whatcode.palette

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandRegistryTest {

    private fun cmd(id: String) = Command(id, id) {}

    private fun ids(registry: CommandRegistry) = registry.commands().map { it.id }

    @Test
    fun anEmptyRegistryListsNothing() {
        assertEquals(emptyList<String>(), ids(CommandRegistry()))
    }

    @Test
    fun listsTheCommandsOfEverySourceInTheOrderTheyRegistered() {
        val registry = CommandRegistry()
        registry.register("one") { listOf(cmd("a"), cmd("b")) }
        registry.register("two") { listOf(cmd("c")) }
        assertEquals(listOf("a", "b", "c"), ids(registry))
    }

    @Test
    fun aSourceIsAskedEachTimeSoItListsOnlyWhatAppliesThen() {
        val registry = CommandRegistry()
        var on = false
        registry.register("sometimes") { if (on) listOf(cmd("x")) else emptyList() }
        assertEquals(emptyList<String>(), ids(registry))
        on = true
        assertEquals(listOf("x"), ids(registry))
    }

    @Test
    fun registeringAgainReplacesTheEarlierSource() {
        val registry = CommandRegistry()
        registry.register("one") { listOf(cmd("old")) }
        registry.register("two") { listOf(cmd("b")) }
        registry.register("one") { listOf(cmd("new")) }
        assertEquals(listOf("new", "b"), ids(registry))
    }

    @Test
    fun aSourceThatFailsIsLeftOutAndReportedAndTheRestStay() {
        val registry = CommandRegistry()
        registry.register("good") { listOf(cmd("a")) }
        registry.register("bad") { throw IllegalStateException("broken") }
        registry.register("also good") { listOf(cmd("b")) }
        val failures = ArrayList<Pair<String, Exception>>()
        val listed = registry.commands { owner, e -> failures.add(owner to e) }.map { it.id }
        assertEquals(listOf("a", "b"), listed)
        assertEquals(1, failures.size)
        assertEquals("bad", failures[0].first)
        assertTrue(failures[0].second is IllegalStateException)
    }

    @Test
    fun ofTwoCommandsWithTheSameIdTheFirstWins() {
        val registry = CommandRegistry()
        registry.register("one") { listOf(Command("same", "First") {}) }
        registry.register("two") { listOf(Command("same", "Second") {}, cmd("other")) }
        val listed = registry.commands()
        assertEquals(listOf("same", "other"), listed.map { it.id })
        assertEquals("First", listed[0].title)
    }

    @Test
    fun aCommandRunsWhatItWasGiven() {
        var ran = 0
        Command("id", "Title") { ran++ }.run()
        assertEquals(1, ran)
    }

    @Test
    fun aCommandWithHardwareKeysShowsThemUnlessItHasItsOwn() {
        val registry = CommandRegistry()
        registry.register("a") { listOf(Command("menu.run", "Run") {}, Command("panel.SEARCH", "Search", "Mine") {}, cmd("x")) }
        val listed = registry.commands().associate { it.id to it.shortcut }
        assertEquals("F5", listed["menu.run"])
        assertEquals("Mine", listed["panel.SEARCH"])
        assertEquals(null, listed["x"])
    }
}
