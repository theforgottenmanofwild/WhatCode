package com.whatcode.git

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GitGraphTest {
    private fun c(h: String, vararg parents: String) = GitCommit(h, parents.toList(), "a", "a@b", 0L, emptyList(), h)

    @Test
    fun straightLineUsesOneLane() {
        val rows = GitGraph.layout(listOf(c("c", "b"), c("b", "a"), c("a")))
        assertTrue(rows.all { it.col == 0 })
        assertArrayEquals(intArrayOf(0), rows[0].outgoing)
        assertArrayEquals(intArrayOf(), rows[2].outgoing)
        assertEquals(1, rows[1].width)
    }

    @Test
    fun branchAndMergeOpenASecondLane() {
        // m merges b (first parent a? no: first parent is x, second is f), then f and x share ancestor a.
        val rows = GitGraph.layout(listOf(c("m", "x", "f"), c("f", "a"), c("x", "a"), c("a")))
        assertEquals(0, rows[0].col)
        assertArrayEquals(intArrayOf(0, 1), rows[0].outgoing)
        assertEquals(1, rows[1].col)
        assertEquals(0, rows[2].col)
        // x leads to the lane that already waits for a, which is lane 1.
        assertArrayEquals(intArrayOf(1), rows[2].outgoing)
        assertEquals(1, rows[3].col)
        assertArrayEquals(intArrayOf(1), rows[3].incoming)
        assertEquals(0, rows[3].after.size)
    }

    @Test
    fun parallelTipsGetDifferentColours() {
        val rows = GitGraph.layout(listOf(c("t1", "a"), c("t2", "a"), c("a")))
        assertEquals(0, rows[0].col)
        assertEquals(1, rows[1].col)
        assertTrue(rows[0].color != rows[1].color)
        // The second tip leads to the lane that already waits for a.
        assertArrayEquals(intArrayOf(0), rows[1].outgoing)
    }

    @Test
    fun colourStaysWhenALaneContinues() {
        val rows = GitGraph.layout(listOf(c("b", "a"), c("a", "z"), c("z")))
        assertEquals(rows[0].color, rows[1].color)
        assertEquals(rows[1].color, rows[2].color)
    }
}
