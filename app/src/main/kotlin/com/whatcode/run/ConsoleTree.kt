package com.whatcode.run

import com.whatcode.run.ConsoleValue.Obj

/**
 * One result of the console as rows of text that open and close, like the tree of a browser's developer tools:
 * `▸ {a: 1, b: Array(2)}` opens to the entries below it, and a tap on a row ([toggle]) opens or closes it. The rows
 * are plain text in pieces ([Span]) that each have a [Kind], so the screen can color them. Plain logic, no Android.
 */
class ConsoleTree(private val outcome: ConsoleOutcome) {

    enum class Kind { PLAIN, MUTED, KEY, STRING, NUMBER, KEYWORD, FUNCTION, CLASS, ERROR }

    class Span(val text: String, val kind: Kind)

    class Row(val spans: List<Span>, val expandable: Boolean, val expanded: Boolean) {
        val text: String get() = spans.joinToString("") { it.text }
    }

    private val root = outcome.value
    private val open = HashSet<String>()

    /** What starts the first row: the arrow of a result, or a cross for a failure. */
    private val lead = when {
        !outcome.ok && outcome.promise -> "\u2715 Promise rejected: "
        !outcome.ok -> "\u2715 "
        outcome.promise -> "\u2190 Promise: "
        else -> "\u2190 "
    }

    /** The rows as they are drawn now. */
    fun rows(): List<Row> = build().first

    /** Opens or closes the row at [index]. Returns false if that row has nothing under it. */
    fun toggle(index: Int): Boolean {
        val path = build().second.getOrNull(index) ?: return false
        if (!open.add(path)) open.remove(path)
        return true
    }

    /** The rows as plain lines of text. */
    fun text(): String = rows().joinToString("\n") { it.text }

    /** The whole value, every entry open, as text to copy. */
    fun copyText(): String = pretty(root, "")

    // ------------------------------------------------------------------ rows

    /** The rows, and for each the path that [toggle] uses, or null for a row with nothing under it. */
    private fun build(): Pair<List<Row>, List<String?>> {
        val rows = ArrayList<Row>()
        val paths = ArrayList<String?>()
        add(root, null, 0, "r", rows, paths)
        return rows to paths
    }

    private fun add(v: ConsoleValue, key: Pair<String, String>?, depth: Int, path: String, rows: MutableList<Row>, paths: MutableList<String?>) {
        val can = v is Obj && v.props.isNotEmpty()
        val isOpen = can && path in open
        val spans = ArrayList<Span>()
        if (depth > 0) spans.add(Span("  ".repeat(depth), Kind.PLAIN))
        if (depth == 0) spans.add(Span(lead, if (outcome.ok) Kind.MUTED else Kind.ERROR))
        if (can) spans.add(Span(if (isOpen) "\u25BE " else "\u25B8 ", Kind.MUTED)) else if (depth > 0) spans.add(Span("  ", Kind.MUTED))
        if (key != null) {
            spans.add(Span(key.first, Kind.KEY))
            spans.add(Span(key.second, Kind.MUTED))
        }
        if (isOpen) header(v as Obj, spans) else preview(v, spans, true)
        rows.add(Row(spans, can, isOpen))
        paths.add(if (can) path else null)
        if (!isOpen) return
        val o = v as Obj
        val sep = if (o.kind == 'm') " => " else ": "
        val pad = "  ".repeat(depth + 1)
        o.props.forEachIndexed { i, p ->
            val value = p.second
            if (o.kind == 'e' && p.first == "stack" && value is ConsoleValue.Text) {
                // A stack is one row for each of its lines, so a tap on a row still lands on the right one.
                for (line in value.text.lines()) {
                    rows.add(Row(listOf(Span(pad + "  " + line.trim(), Kind.MUTED)), false, false))
                    paths.add(null)
                }
            } else {
                add(value, p.first to sep, depth + 1, "$path.$i", rows, paths)
            }
        }
        if (o.more > 0) {
            rows.add(Row(listOf(Span("$pad  \u2026 ${o.more} more", Kind.MUTED)), false, false))
            paths.add(null)
        }
    }

    /** What an open object shows on its own row, since its entries follow below. */
    private fun header(o: Obj, out: MutableList<Span>) {
        when (o.kind) {
            'e' -> out.add(Span("${o.cls}: ${o.summary}", Kind.ERROR))
            'a', 'm', 's' -> out.add(Span("${o.cls}(${o.count})", Kind.CLASS))
            else -> out.add(Span(o.cls, Kind.CLASS))
        }
    }

    private fun length(spans: List<Span>) = spans.sumOf { it.text.length }

    /** A value on one line. With [list], an object also lists its first entries; inside a list it is cut short. */
    private fun preview(v: ConsoleValue, out: MutableList<Span>, list: Boolean) {
        when (v) {
            ConsoleValue.Undefined -> out.add(Span("undefined", Kind.KEYWORD))
            ConsoleValue.Null -> out.add(Span("null", Kind.KEYWORD))
            ConsoleValue.Circular -> out.add(Span("[Circular]", Kind.MUTED))
            ConsoleValue.Accessor -> out.add(Span("(...)", Kind.MUTED))
            is ConsoleValue.Bool -> out.add(Span(v.value.toString(), Kind.KEYWORD))
            is ConsoleValue.Num -> out.add(Span(v.text, Kind.NUMBER))
            is ConsoleValue.Big -> out.add(Span(v.text, Kind.NUMBER))
            is ConsoleValue.Sym -> out.add(Span(v.text, Kind.KEYWORD))
            is ConsoleValue.Text -> out.add(Span(quote(v.text, if (list) LONG_TEXT else SHORT_TEXT, v.more), Kind.STRING))
            is ConsoleValue.Fn -> out.add(Span(if (v.isClass) "class ${v.signature}" else "\u0192 ${v.signature}", Kind.FUNCTION))
            is Obj -> objectPreview(v, out, list)
        }
    }

    private fun objectPreview(o: Obj, out: MutableList<Span>, list: Boolean) {
        when (o.kind) {
            'e' -> out.add(Span("${o.cls}: ${o.summary}", Kind.ERROR))
            'd' -> out.add(Span(detached(o), Kind.PLAIN))
            else -> {
                val open = if (o.kind == 'a') "[" else "{"
                val close = if (o.kind == 'a') "]" else "}"
                out.add(Span(label(o), Kind.CLASS))
                if (o.props.isEmpty() && !o.deep) {
                    out.add(Span(open + close, Kind.PLAIN))
                    return
                }
                if (o.deep || !list) {
                    out.add(Span("$open\u2026$close", Kind.MUTED))
                    return
                }
                out.add(Span(open, Kind.PLAIN))
                val start = length(out)
                var shown = 0
                for ((k, pv) in o.props) {
                    if (shown > 0 && length(out) - start >= ENTRIES_WIDTH) break
                    if (shown > 0) out.add(Span(", ", Kind.PLAIN))
                    if (o.kind == 'o') {
                        out.add(Span(k, Kind.KEY))
                        out.add(Span(": ", Kind.MUTED))
                    } else if (o.kind == 'm') {
                        out.add(Span(k, Kind.KEY))
                        out.add(Span(" => ", Kind.MUTED))
                    }
                    preview(pv, out, false)
                    shown++
                }
                if (shown < o.props.size || o.more > 0) out.add(Span(", \u2026", Kind.MUTED))
                out.add(Span(close, Kind.PLAIN))
            }
        }
    }

    /**
     * An object shown by its summary: a date, a regular expression or an element by it alone, and anything else with
     * its class name in front, such as `Promise {<pending>}`.
     */
    private fun detached(o: Obj): String = when {
        o.summary.isEmpty() -> o.cls
        o.cls == "Date" || o.cls == "RegExp" || o.summary.startsWith("<") -> o.summary
        else -> "${o.cls} ${o.summary}"
    }

    /** What stands before the brackets of an object: `(3) ` for an array, `Map(2) `, a class name, or nothing. */
    private fun label(o: Obj): String = when (o.kind) {
        'a' -> if (o.cls == "Array") "(${o.count}) " else "${o.cls}(${o.count}) "
        'm', 's' -> "${o.cls}(${o.count}) "
        else -> if (o.cls == "Object") "" else "${o.cls} "
    }

    /** [s] in double quotes the way JavaScript writes it, cut to [max] characters. */
    private fun quote(s: String, max: Int, more: Int): String {
        val sb = StringBuilder("\"")
        var n = 0
        var cut = false
        for (c in s) {
            if (n >= max) {
                cut = true
                break
            }
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(c)
            }
            n++
        }
        if (cut || more > 0) sb.append('\u2026')
        return sb.append('"').toString()
    }

    // ------------------------------------------------------------------ the copy

    private fun pretty(v: ConsoleValue, ind: String): String = when (v) {
        is ConsoleValue.Text -> quote(v.text, Int.MAX_VALUE, v.more)
        is Obj -> prettyObject(v, ind)
        else -> {
            val spans = ArrayList<Span>()
            preview(v, spans, true)
            spans.joinToString("") { it.text }
        }
    }

    private fun prettyObject(o: Obj, ind: String): String {
        if (o.kind == 'e') {
            val stack = (o.props.firstOrNull { it.first == "stack" }?.second as? ConsoleValue.Text)?.text
            return stack ?: "${o.cls}: ${o.summary}"
        }
        if (o.kind == 'd') return detached(o)
        val open = if (o.kind == 'a') "[" else "{"
        val close = if (o.kind == 'a') "]" else "}"
        if (o.deep) return label(o) + open + "\u2026" + close
        if (o.props.isEmpty()) return label(o) + open + close
        val inner = "$ind  "
        val lines = ArrayList<String>()
        for ((k, pv) in o.props) {
            val key = when (o.kind) {
                'o' -> "$k: "
                'm' -> "$k => "
                else -> ""
            }
            lines.add(inner + key + pretty(pv, inner))
        }
        val body = lines.joinToString(",\n") + if (o.more > 0) ",\n$inner\u2026 ${o.more} more" else ""
        return label(o) + open + "\n" + body + "\n" + ind + close
    }

    companion object {
        private const val ENTRIES_WIDTH = 60
        private const val SHORT_TEXT = 80
        private const val LONG_TEXT = 2000
    }
}
