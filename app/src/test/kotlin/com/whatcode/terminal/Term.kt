package com.whatcode.terminal

import java.io.ByteArrayOutputStream

/** A terminal for the tests: feeds text in and gathers what it sent back. */
internal class Term(cols: Int = 20, rows: Int = 6, scrollback: Int = 100) {
    private val sent = ByteArrayOutputStream()
    val em = TerminalEmulator(cols, rows, scrollback) { sent.write(it) }

    fun feed(s: String): Term {
        em.feed(s)
        return this
    }

    fun feedBytes(vararg b: Int): Term {
        em.feed(ByteArray(b.size) { b[it].toByte() })
        return this
    }

    val text: List<String> get() = em.screenText()

    fun row(y: Int): String = text[y]

    /** What the terminal sent back since the last call. */
    fun replies(): String {
        val s = sent.toString(Charsets.UTF_8.name())
        sent.reset()
        return s
    }

    fun cell(x: Int, y: Int): Cell = Cell(em.screenLine(y), x)

    class Cell(private val line: Line, private val x: Int) {
        val cp get() = line.cp[x]
        val fg get() = line.fg[x]
        val bg get() = line.bg[x]
        val attr get() = line.attr[x]
        val text get() = line.textAt(x)
        fun has(flag: Int) = attr and flag != 0
    }
}

internal const val ESC = "\u001B"
internal const val CSI = "\u001B["
