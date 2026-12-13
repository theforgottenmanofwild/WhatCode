package com.whatcode.tasks

import java.io.ByteArrayOutputStream

/**
 * Cuts a program's output into plain lines: colors and other escape sequences are taken out, and a line that was
 * written over with a carriage return keeps what was written last. No Android here (unit tested).
 */
class OutputLines {

    private val pending = ByteArrayOutputStream()

    /** The lines that [bytes] completes. */
    fun feed(bytes: ByteArray): List<String> {
        val out = ArrayList<String>()
        for (b in bytes) {
            if (b == '\n'.code.toByte()) {
                out.add(take())
            } else {
                pending.write(b.toInt())
                // A stream that never ends its line is cut, so it cannot grow without end.
                if (pending.size() >= MAX_LINE) out.add(take())
            }
        }
        return out
    }

    /** What is left of a last line without an end; empty when there is none. */
    fun finish(): List<String> = if (pending.size() == 0) emptyList() else listOf(take())

    private fun take(): String {
        val line = clean(pending.toString("UTF-8"))
        pending.reset()
        return line
    }

    companion object {
        private const val MAX_LINE = 8192

        private val ESCAPES = Regex("\u001B(?:\\[[0-?]*[ -/]*[@-~]|\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\)|[@-Z\\\\^_])")

        fun clean(line: String): String = ESCAPES.replace(line, "").trimEnd('\r').substringAfterLast('\r')
    }
}
