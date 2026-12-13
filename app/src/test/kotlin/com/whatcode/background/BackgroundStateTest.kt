package com.whatcode.background

import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackgroundStateTest {

    private val values = HashMap<String, Any?>()
    private val state = BackgroundState(object : ValueStore {
        override fun get(key: String): Any? = values[key]
        override fun put(key: String, value: Any?) {
            if (value == null) values.remove(key) else values[key] = value
        }
    })

    @Test
    fun nothingIsExpectedAtFirst() {
        assertNull(state.expected())
    }

    @Test
    fun recordsWhatRanAndWhen() {
        state.record(Load(terminals = 2, busyTerminals = 1, servers = 1, jobs = 3, tasks = 4), 1234L)
        val e = state.expected()!!
        assertEquals(Load(2, 1, 1, 3, 4), e.load)
        assertEquals(1234L, e.atMs)
        assertNull(e.run)
    }

    @Test
    fun anEmptyLoadErasesTheRecordButKeepsTheLastRun() {
        state.noteRun(RunCommand("/p", "make"))
        state.record(Load(terminals = 1), 1L)
        assertEquals(RunCommand("/p", "make"), state.expected()!!.run)
        state.record(Load(), 2L)
        assertNull(state.expected())
        state.record(Load(servers = 1), 3L)
        assertEquals(RunCommand("/p", "make"), state.expected()!!.run)
    }

    @Test
    fun clearForgetsWhatRan() {
        state.record(Load(jobs = 1), 5L)
        state.clear()
        assertNull(state.expected())
    }
}
