package com.whatcode.editor

/** Changes to a file that is not in the editor, recorded in its history so that undo takes them back. */
object BackgroundEdit {

    class Result(val text: String, val history: CodeEditText.History)

    /** [spans] are in text order and none touches another; they become one undo step. */
    fun apply(text: String, history: CodeEditText.History?, spans: List<com.whatcode.plugins.api.TextSpan>): Result {
        val steps = EditHistory()
        steps.load(history?.snapshot)
        steps.seal()
        val out = StringBuilder(text)
        var first = true
        // From the end of the text back, so the places of the others stay right.
        for (s in spans.asReversed()) {
            val removed = out.substring(s.start, s.end)
            // Time 0: the step is never joined with what is typed after the file is shown again.
            if (first) steps.record(s.start, removed, s.text, 0L) else steps.recordJoined(s.start, removed, s.text, 0L)
            out.replace(s.start, s.end, s.text)
            first = false
        }
        return Result(out.toString(), CodeEditText.History(steps.snapshot()))
    }
}
