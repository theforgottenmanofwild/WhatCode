package com.whatcode.explorer.logic

import org.junit.Assert.assertEquals
import org.junit.Test

class ExplorerTreeTest {

    private fun entry(path: String, dir: Boolean) = ExplorerSort.Entry(path.substringAfterLast('/'), path, dir, 0L, 0L, -1)

    private val top = listOf(entry("/a", true), entry("/b", false))
    private val children = mapOf("/a" to listOf(entry("/a/c", true)), "/a/c" to listOf(entry("/a/c/d", false)))

    private fun rows(expanded: Set<String>) =
        ExplorerTree.flatten(top, expanded, children) { it }.map { it.entry.path to it.depth }

    @Test
    fun closedFoldersShowNothingInside() {
        assertEquals(listOf("/a" to 0, "/b" to 0), rows(emptySet()))
        assertEquals(listOf("/a" to 0, "/b" to 0), rows(setOf("/a/c")))
    }

    @Test
    fun openFoldersAreFollowedByWhatIsInThem() {
        assertEquals(listOf("/a" to 0, "/a/c" to 1, "/a/c/d" to 2, "/b" to 0), rows(setOf("/a", "/a/c")))
    }
}
