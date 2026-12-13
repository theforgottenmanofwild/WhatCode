package com.whatcode.search

import com.whatcode.files.TextEncoding
import java.util.regex.Pattern

/**
 * What a replace does with the bytes of one file, apart from reading and writing them: checking that the file is still
 * the one that was searched, reading it as text, and writing the text back so that nothing but the matches differs
 * (the same encoding, the same byte order mark, the same line endings). No Android here (unit tested).
 */
object ReplaceFile {

    /** The most bytes a replaced file may have, which is also the most that is read back to check it. */
    const val MAX_AFTER = 4 * SearchLogic.MAX_BYTES

    const val TOO_BIG = "The new text would make it too big."
    const val CHANGED = "It changed after it was searched. Search again."
    const val NOT_EXACT = "Its text cannot be written back exactly as it is."
    const val NOTHING = "There is nothing left to replace in it."
    const val NO_ROOM = "The new text has characters that its encoding cannot hold."

    /** What the preview of a file is: the lines that would change, or the reason it cannot be replaced. */
    sealed class Preview {
        class Lines(val changes: List<LineChange>) : Preview()
        class Problem(val reason: String) : Preview()
    }

    /** What a replace writes to a file: the new bytes and their [Stamp], or the reason the file is left alone. */
    sealed class Outcome {
        class Ready(val bytes: ByteArray, val after: Stamp, val lines: Int, val matches: Int) : Outcome()
        class Skipped(val reason: String) : Outcome()
    }

    private class Text(val text: String, val spec: TextEncoding.Spec)

    /** The text of [bytes], or null if they are not what [expected] says or cannot be written back byte for byte. */
    private fun read(bytes: ByteArray, expected: Stamp): Pair<Text?, String?> {
        if (Stamp.of(bytes) != expected) return null to CHANGED
        val decoded = TextEncoding.detectAndDecode(bytes)
        if (!TextEncoding.encode(decoded.text, decoded.spec).contentEquals(bytes)) return null to NOT_EXACT
        return Text(decoded.text, decoded.spec) to null
    }

    /** The lines of [lines] that [pattern] changes in [bytes], for the preview. Throws [ReplacementException]. */
    fun preview(
        bytes: ByteArray,
        expected: Stamp,
        pattern: Pattern,
        template: String,
        lines: Set<Int>,
        stop: () -> Boolean = { false },
    ): Preview {
        val (text, problem) = read(bytes, expected)
        if (text == null) return Preview.Problem(problem ?: NOT_EXACT)
        val changes = ReplaceLogic.changes(text.text, pattern, template, lines.size, lines, stop)
        return if (changes.isEmpty()) Preview.Problem(NOTHING) else Preview.Lines(changes)
    }

    /** The new bytes of [bytes] with the matches replaced in [lines]. Throws [ReplacementException]. */
    fun replace(
        bytes: ByteArray,
        expected: Stamp,
        pattern: Pattern,
        template: String,
        lines: Set<Int>,
        stop: () -> Boolean = { false },
    ): Outcome {
        val (text, problem) = read(bytes, expected)
        if (text == null) return Outcome.Skipped(problem ?: NOT_EXACT)
        val done = ReplaceLogic.replaceIn(text.text, pattern, template, lines, stop)
        if (done.matches == 0) return Outcome.Skipped(NOTHING)
        if (!TextEncoding.canEncodeExactly(done.text, text.spec)) return Outcome.Skipped(NO_ROOM)
        val out = TextEncoding.encode(done.text, text.spec)
        if (out.size > MAX_AFTER) return Outcome.Skipped(TOO_BIG)
        return Outcome.Ready(out, Stamp.of(out), done.lines, done.matches)
    }
}
