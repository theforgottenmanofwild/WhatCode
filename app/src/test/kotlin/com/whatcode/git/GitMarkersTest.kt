package com.whatcode.git

import com.whatcode.editor.TextEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class GitMarkersTest {
    private fun apply(text: String, e: TextEdit) = text.substring(0, e.start) + e.insert + text.substring(e.end)

    /** Reverting every mark, last first, must give the committed text back. */
    private fun revertAll(base: String, current: String): String {
        var text = current
        while (true) {
            val m = GitMarkers.compute(base, text).lastOrNull() ?: return text
            val next = apply(text, GitMarkers.revert(base, text, m))
            if (next == text) return text
            text = next
        }
    }

    @Test
    fun sameTextHasNoMarks() {
        assertTrue(GitMarkers.compute("a\nb\n", "a\nb\n").isEmpty())
        assertTrue(GitMarkers.compute("a\r\nb\r\n", "a\nb\n").isEmpty())
    }

    @Test
    fun addedModifiedAndDeletedAreToldApart() {
        val base = "one\ntwo\nthree\nfour\nfive\nsix\n"
        val now = "one\nTWO\nthree\nfive\nsix\nseven\n"
        val marks = GitMarkers.compute(base, now)
        assertEquals(listOf(MarkKind.MODIFIED, MarkKind.DELETED, MarkKind.ADDED), marks.map { it.kind })
        assertEquals(1, marks[0].start)
        assertEquals(1, marks[0].count)
        assertEquals(now.indexOf("TWO"), marks[0].from)
        assertEquals(3, marks[1].start)
        assertEquals(listOf("four"), GitMarkers.baseLines(base, marks[1]))
        assertEquals(5, marks[2].start)
        assertEquals(marks[2], GitMarkers.at(marks, 5, 7))
        assertNull(GitMarkers.at(marks, 0, 7))
        assertEquals(base, revertAll(base, now))
    }

    @Test
    fun twoSmallEditsFarApartStaySmall() {
        val base = (1..6000).joinToString("\n") { "line $it" }
        val now = base.replace("line 10\n", "line ten\n").replace("line 5990\n", "line 5990!\n")
        val marks = GitMarkers.compute(base, now)
        assertEquals(2, marks.size)
        assertTrue(marks.all { it.count == 1 && it.baseCount == 1 })
    }

    @Test
    fun tooManyEditsBecomeOneChange() {
        val base = (1..50).joinToString("\n") { "a$it" }
        val now = (1..50).joinToString("\n") { "b$it" }
        val marks = GitMarkers.compute(base, now, maxEdits = 10)
        assertEquals(1, marks.size)
        assertEquals(base, revertAll(base, now))
    }

    @Test
    fun revertKeepsWindowsLineEndings() {
        val base = "a\r\nb\r\nc\r\n"
        val now = "a\r\nc\r\n"
        assertEquals(base, revertAll(base, now))
        assertEquals("a\r\nb", revertAll("a\r\nb", "a"))
    }

    @Test
    fun randomEditsCanAllBeUndone() {
        val random = Random(7)
        repeat(400) {
            val base = List(random.nextInt(12)) { "l" + random.nextInt(5) }
            val now = ArrayList(base)
            repeat(random.nextInt(6)) {
                val at = if (now.isEmpty()) 0 else random.nextInt(now.size)
                when (random.nextInt(3)) {
                    0 -> now.add(at, "n" + random.nextInt(5))
                    1 -> if (now.isNotEmpty()) now.removeAt(at)
                    else -> if (now.isNotEmpty()) now[at] = "c" + random.nextInt(5)
                }
            }
            val a = base.joinToString("\n")
            val b = now.joinToString("\n")
            assertEquals("$a ||| $b", a, revertAll(a, b))
        }
    }
}
