package com.whatcode.git

import com.whatcode.editor.Highlighter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiffColorsTest {
    private fun hunk(vararg lines: String): DiffHunk {
        val body = lines.map { DiffLine(it[0], it.substring(1), 0, 0) }
        return DiffHunk(1, body.size, 1, body.size, "", body)
    }

    @Test
    fun aCommentOverSeveralLinesKeepsItsColourOnEveryLine() {
        val h = hunk(" /* start", "-old words", "+new words", " end */", " val x = 1")
        val colors = DiffColors.of(h, Highlighter.languageFor("a.kt"))
        for (i in 0..3) {
            val spans = colors.getValue(i)
            assertTrue("line $i", spans.any { it.start == 0 && it.end == h.lines[i].text.length })
        }
        val comment = colors.getValue(0)[0].marker
        assertTrue(colors.getValue(4).none { it.marker == comment })
    }

    @Test
    fun spansStayInsideTheirLine() {
        val h = hunk("+val a = \"one\"", "-val b = 2", " fun f() {}")
        val colors = DiffColors.of(h, Highlighter.languageFor("a.kt"))
        for ((i, spans) in colors) for (s in spans) {
            assertTrue(s.start >= 0 && s.end <= h.lines[i].text.length && s.start < s.end)
        }
        assertEquals(setOf(0, 1, 2), colors.keys)
    }
}
