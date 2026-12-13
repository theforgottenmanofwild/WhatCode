package com.whatcode.tasks

import com.whatcode.lsp.Diagnostic
import org.junit.Assert.assertEquals
import org.junit.Test

class OutputAndProblemListTest {

    @Test
    fun linesArePutTogetherAcrossChunksWithoutColors() {
        val lines = OutputLines()
        assertEquals(emptyList<String>(), lines.feed("\u001B[31mer".toByteArray()))
        assertEquals(listOf("error é"), lines.feed("ror\u001B[0m é\r\n".toByteArray()))
        lines.feed("10%\r100%\u001B]0;title\u0007".toByteArray())
        assertEquals(listOf("100%"), lines.finish())
        assertEquals(emptyList<String>(), lines.finish())
    }

    @Test
    fun pathsAreMadeWhole() {
        assertEquals("/p/src/a.c", TaskProblemList.resolve("/p/build", "../src/./a.c"))
        assertEquals("/x/a.c", TaskProblemList.resolve("/p", "/x/a.c"))
    }

    @Test
    fun aTaskKeepsEachProblemOnceAndForgetsThemWhenCleared() {
        val list = TaskProblemList()
        val found = Found("a b.c", 3, 0, Diagnostic.ERROR, "no")
        list.add("build", "/p", found)
        list.add("build", "/p", found)
        list.add("lint", "/p", found)
        assertEquals(2, list.listed().size)
        val first = list.listed()[0]
        assertEquals("file:///p/a%20b.c", first.uri)
        assertEquals(2, first.line)
        assertEquals(0, first.character)
        list.clear("build")
        assertEquals(listOf("lint"), list.listed().map { it.origin })
    }

    @Test
    fun saysHowATaskEnded() {
        assertEquals("Task \"b\" finished", TaskWords.finished("b", 0, null, false, 0))
        assertEquals("Task \"b\" failed with code 2 (1 problem)", TaskWords.finished("b", 2, null, false, 1))
        assertEquals("Task \"b\" was stopped", TaskWords.finished("b", null, null, true, 0))
    }
}
