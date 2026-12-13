package com.whatcode.palette

import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentCommandsTest {

    private val values = HashMap<String, Any?>()
    private val store = object : ValueStore {
        override fun get(key: String): Any? = values[key]
        override fun put(key: String, value: Any?) {
            if (value == null) values.remove(key) else values[key] = value
        }
    }

    @Test
    fun nothingIsRecentAtFirst() {
        assertEquals(emptyList<String>(), RecentCommands(store).ids())
    }

    @Test
    fun theLastOneRunComesFirst() {
        val recent = RecentCommands(store)
        recent.record("a")
        recent.record("b")
        recent.record("c")
        assertEquals(listOf("c", "b", "a"), recent.ids())
    }

    @Test
    fun runningOneAgainMovesItToTheFrontWithoutRepeating() {
        val recent = RecentCommands(store)
        recent.record("a")
        recent.record("b")
        recent.record("a")
        assertEquals(listOf("a", "b"), recent.ids())
    }

    @Test
    fun onlyTheLastTwentyAreKept() {
        val recent = RecentCommands(store)
        for (i in 1..30) recent.record("c$i")
        val ids = recent.ids()
        assertEquals(RecentCommands.MAX, ids.size)
        assertEquals("c30", ids.first())
        assertEquals("c11", ids.last())
    }

    @Test
    fun itSurvivesANewInstanceOnTheSameStore() {
        RecentCommands(store).record("a")
        RecentCommands(store).record("b")
        assertEquals(listOf("b", "a"), RecentCommands(store).ids())
    }

    @Test
    fun aDamagedValueIsReadAsEmptyLinesLeftOut() {
        values["recent"] = "\na\n\nb\n"
        assertEquals(listOf("a", "b"), RecentCommands(store).ids())
    }

    @Test
    fun aValueOfTheWrongKindIsReadAsNothing() {
        values["recent"] = 5
        assertEquals(emptyList<String>(), RecentCommands(store).ids())
    }
}
