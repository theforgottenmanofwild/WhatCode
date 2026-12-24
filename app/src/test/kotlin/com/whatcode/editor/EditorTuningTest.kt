package com.whatcode.editor

import com.whatcode.editor.completion.WordCompletion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EditorTuningTest {
    @After
    fun restore() {
        EditorTuning.current = EditorTuning()
    }

    @Test
    fun `a pair that is turned off is typed as usual`() {
        EditorTuning.current = EditorTuning(pairs = "[{")
        val lang = Highlighter.languageFor("a.kt")
        assertNull(TypingLogic.typed("", 0, 0, '(', lang, autoClose = true, smartIndent = false))
        assertNull(TypingLogic.typed(")", 0, 0, ')', lang, autoClose = true, smartIndent = false))
        assertNull(TypingLogic.backspace("()", 1, 1, lang))
    }

    @Test
    fun `the chosen number of undo steps is kept and a big file may keep fewer`() {
        EditorTuning.current = EditorTuning(undoSteps = 10, mergeMs = 0)
        val history = EditHistory()
        repeat(20) { history.record(it, "", "a", it.toLong()) }
        assertEquals(10, history.undoCount)
        history.limitEdits(5)
        assertEquals(5, history.undoCount)
    }

    @Test
    fun `the chosen number of word suggestions is given`() {
        EditorTuning.current = EditorTuning(wordCount = 2)
        assertEquals(2, WordCompletion.suggest("wa wb wc w", 10, "w", emptyList()).size)
    }
}
