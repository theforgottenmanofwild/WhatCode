package com.whatcode.run

/**
 * Everything the web view console shows, in order: the messages of the page, the lines you typed, and what came of
 * them. [lines] turns it into rows of colored text for the screen; a result is one row that opens and closes when it
 * is tapped ([toggle]). Plain logic, no Android.
 */
class ConsoleLog(private val maxWeight: Int = MAX_WEIGHT) {

    /** How a piece of text is colored. The screen picks the actual colors. */
    enum class Style { PLAIN, MUTED, INPUT, KEY, STRING, NUMBER, KEYWORD, FUNCTION, CLASS, ERROR }

    class Span(val text: String, val style: Style)

    /**
     * One row on the screen. [entry] and [row] say what a tap on it opens or closes; [expandable] is true only for a
     * row of a result that has something under it.
     */
    class Line(val spans: List<Span>, val entry: Int, val row: Int, val expandable: Boolean) {
        val text: String get() = spans.joinToString("") { it.text }
    }

    private sealed class Entry(val id: Int, var weight: Int)
    private class Message(id: Int, val text: String) : Entry(id, text.length + 1)
    private class Input(id: Int, val code: String) : Entry(id, code.length + 3)

    /** A result, or while a promise has not settled ([tree] is null) a note that it is waited for. */
    private class Result(id: Int, var tree: ConsoleTree?) : Entry(id, 400)

    private val entries = ArrayList<Entry>()
    private var nextId = 0
    private var weight = 0

    val isEmpty: Boolean get() = entries.isEmpty()

    /** A message of the page: `error: text  (file.js:3)`. [where] is the part in brackets, with its spaces, or empty. */
    fun addMessage(level: String, message: String, where: String = "") {
        add(Message(nextId++, "$level: $message$where"))
    }

    /** The line you typed. */
    fun addInput(code: String) {
        add(Input(nextId++, code))
    }

    /** The result of a line. Returns the id for [toggle] and [settle]'s sake. */
    fun addResult(outcome: ConsoleOutcome): Int {
        val e = Result(nextId++, ConsoleTree(outcome))
        add(e)
        return e.id
    }

    /** A line whose promise has not settled. Its place in the log is kept for [settle]. */
    fun addWaiting(): Int {
        val e = Result(nextId++, null)
        add(e)
        return e.id
    }

    /** Puts the result of a promise in the place that [addWaiting] kept. False if that place is gone (cleared or cut). */
    fun settle(id: Int, outcome: ConsoleOutcome): Boolean {
        val e = entries.firstOrNull { it.id == id } as? Result ?: return false
        e.tree = ConsoleTree(outcome)
        return true
    }

    /** True while [id] is a line whose promise has not settled and whose place in the log is still there. */
    fun isWaiting(id: Int): Boolean = (entries.firstOrNull { it.id == id } as? Result)?.let { it.tree == null } ?: false

    /** Opens or closes row [row] of result [entry]. False if there is nothing there to open. */
    fun toggle(entry: Int, row: Int): Boolean {
        val tree = (entries.firstOrNull { it.id == entry } as? Result)?.tree ?: return false
        return tree.toggle(row)
    }

    /** The newest result as text, every entry open, for the Copy button. Null if there is no result yet. */
    fun lastResultText(): String? =
        entries.lastOrNull { it is Result && it.tree != null }?.let { (it as Result).tree!!.copyText() }

    fun clear() {
        entries.clear()
        weight = 0
    }

    /** The rows to show, oldest first. */
    fun lines(): List<Line> {
        val out = ArrayList<Line>()
        for (e in entries) {
            when (e) {
                is Message -> for (t in e.text.split('\n')) out.add(plain(t, Style.PLAIN, e.id))
                is Input -> e.code.split('\n').forEachIndexed { i, t ->
                    out.add(plain(if (i == 0) "> $t" else "  $t", Style.INPUT, e.id))
                }
                is Result -> {
                    val tree = e.tree
                    if (tree == null) {
                        out.add(plain("\u2190 waiting for the promise\u2026", Style.MUTED, e.id))
                    } else {
                        tree.rows().forEachIndexed { i, r ->
                            out.add(Line(r.spans.map { Span(it.text, style(it.kind)) }, e.id, i, r.expandable))
                        }
                    }
                }
            }
        }
        return out
    }

    /** The log as plain text, one row to a line. */
    fun text(): String = lines().joinToString("\n") { it.text }

    private fun plain(text: String, style: Style, entry: Int) = Line(listOf(Span(text, style)), entry, -1, false)

    private fun add(e: Entry) {
        entries.add(e)
        weight += e.weight
        if (weight > maxWeight) {
            // The oldest go first, down to half, so this does not happen again with the next message.
            while (entries.size > 1 && weight > maxWeight / 2) weight -= entries.removeAt(0).weight
        }
    }

    private fun style(k: ConsoleTree.Kind): Style = when (k) {
        ConsoleTree.Kind.PLAIN -> Style.PLAIN
        ConsoleTree.Kind.MUTED -> Style.MUTED
        ConsoleTree.Kind.KEY -> Style.KEY
        ConsoleTree.Kind.STRING -> Style.STRING
        ConsoleTree.Kind.NUMBER -> Style.NUMBER
        ConsoleTree.Kind.KEYWORD -> Style.KEYWORD
        ConsoleTree.Kind.FUNCTION -> Style.FUNCTION
        ConsoleTree.Kind.CLASS -> Style.CLASS
        ConsoleTree.Kind.ERROR -> Style.ERROR
    }

    companion object {
        /** About how many characters the log keeps before the oldest rows go. */
        const val MAX_WEIGHT = 200_000
    }
}
