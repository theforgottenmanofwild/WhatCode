package com.whatcode.lsp

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream

/** One problem a server found: a stretch of the text, how bad it is, and what to say about it. */
class Diagnostic(
    val startLine: Int,
    val startChar: Int,
    val endLine: Int,
    val endChar: Int,
    /** 1 error, 2 warning, 3 information, 4 hint. */
    val severity: Int,
    val message: String,
    val source: String?,
) {
    companion object {
        const val ERROR = 1
        const val WARNING = 2
        const val INFO = 3
        const val HINT = 4
    }
}

/** One suggestion: what is shown ([label]), what is put in the text ([insert]) and a short note ([detail]). */
class CompletionEntry(val label: String, val insert: String, val detail: String?)

/** A place in a file named by the server: its [uri], and the line and character where it begins. */
class Location(val uri: String, val line: Int, val character: Int)

/** One change a server asks for: replace the stretch from the start to the end with [newText]. */
class RangeEdit(val startLine: Int, val startChar: Int, val endLine: Int, val endChar: Int, val newText: String)

/**
 * The Language Server Protocol as the editor needs it: the framing of messages, the numbering of positions, and the
 * reading of what a server answers. No Android here (unit tested).
 */
object Lsp {

    /** The longest message that is read; a bigger one means the stream is damaged or hostile. */
    const val MAX_MESSAGE = 64 * 1024 * 1024

    // ------------------------------------------------------------------ framing

    /** [body] with the header that goes in front of every message. */
    fun frame(body: String): ByteArray {
        val bytes = body.toByteArray(Charsets.UTF_8)
        return "Content-Length: ${bytes.size}\r\n\r\n".toByteArray(Charsets.US_ASCII) + bytes
    }

    /** Reads one message, or returns null when the stream has ended before one begins. */
    fun readFrame(input: InputStream): String? {
        var length = -1
        var sawHeader = false
        while (true) {
            val line = readHeaderLine(input) ?: return if (sawHeader) throw EOFException("The server closed in a header") else null
            if (line.isEmpty()) break
            sawHeader = true
            val colon = line.indexOf(':')
            if (colon > 0 && line.substring(0, colon).trim().equals("Content-Length", ignoreCase = true)) {
                length = line.substring(colon + 1).trim().toIntOrNull() ?: -1
            }
        }
        if (length < 0 || length > MAX_MESSAGE) throw java.io.IOException("The server sent a message with no usable length")
        val bytes = ByteArray(length)
        var done = 0
        while (done < length) {
            val n = input.read(bytes, done, length - done)
            if (n < 0) throw EOFException("The server closed in a message")
            done += n
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun readHeaderLine(input: InputStream): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c < 0) return if (b.size() == 0) null else throw EOFException("The server closed in a header")
            if (c == '\n'.code) return b.toString("US-ASCII").trimEnd('\r')
            if (b.size() > 8192) throw java.io.IOException("A header line is too long")
            b.write(c)
        }
    }

    // ------------------------------------------------------------------ positions

    /** True where a line ends at [i]: a line feed, or a carriage return that no line feed follows. */
    private fun breaksAt(t: CharSequence, i: Int): Boolean = t[i] == '\n' || (t[i] == '\r' && (i + 1 >= t.length || t[i + 1] != '\n'))

    /** The line and character (counted in UTF-16 units, as the protocol says) of [offset] in [text]. */
    fun position(text: CharSequence, offset: Int): Pair<Int, Int> {
        val end = offset.coerceIn(0, text.length)
        var line = 0
        var lineStart = 0
        for (i in 0 until end) {
            if (breaksAt(text, i)) {
                line++
                lineStart = i + 1
            }
        }
        return line to (end - lineStart)
    }

    /** The offset of [line] and [character] in [text]; a place past the end of its line, or of the text, is put at the end. */
    fun offset(text: CharSequence, line: Int, character: Int): Int {
        var l = 0
        var i = 0
        while (l < line) {
            if (i >= text.length) return text.length
            if (breaksAt(text, i)) l++
            i++
        }
        var end = i
        while (end < text.length && text[end] != '\n' && text[end] != '\r') end++
        return (i + maxOf(0, character)).coerceAtMost(end)
    }

    /** Where every line of [text] starts (the first at 0), for turning many positions into offsets with one pass over the text. */
    fun lineStarts(text: CharSequence): IntArray {
        var starts = IntArray(64)
        var n = 1
        for (i in 0 until text.length) {
            if (breaksAt(text, i)) {
                if (n == starts.size) starts = starts.copyOf(n * 2)
                starts[n++] = i + 1
            }
        }
        return starts.copyOf(n)
    }

    /** The line (from 0) that holds [offset], given the [starts] of [lineStarts]. */
    fun lineOf(starts: IntArray, offset: Int): Int {
        var lo = 0
        var hi = starts.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (starts[mid] <= offset) lo = mid else hi = mid - 1
        }
        return lo
    }

    /** Like [offset], with the line starts already known. */
    fun offsetIn(text: CharSequence, starts: IntArray, line: Int, character: Int): Int {
        if (line >= starts.size) return text.length
        val begin = starts[maxOf(0, line)]
        var end = begin
        while (end < text.length && text[end] != '\n' && text[end] != '\r') end++
        return (begin + maxOf(0, character)).coerceAtMost(end)
    }

    // ------------------------------------------------------------------ names of files

    private const val HEX = "0123456789ABCDEF"

    /** The `file:` address of [path], with every byte that is not safe in an address written as `%XX`. */
    fun fileUri(path: String): String {
        val b = StringBuilder("file://")
        if (!path.startsWith("/")) b.append('/')
        for (byte in path.toByteArray(Charsets.UTF_8)) {
            val c = byte.toInt() and 0xFF
            val ch = c.toChar()
            if (c < 0x80 && (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch in "/-._~")) {
                b.append(ch)
            } else {
                b.append('%').append(HEX[c shr 4]).append(HEX[c and 15])
            }
        }
        return b.toString()
    }

    /** The path a `file:` address names, or null for any other address or a damaged one. */
    fun pathOf(uri: String): String? {
        if (!uri.startsWith("file://")) return null
        val raw = uri.removePrefix("file://")
        val rest = if (raw.startsWith("/")) raw else "/" + raw.substringAfter('/', "")
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < rest.length) {
            val c = rest[i]
            if (c == '%') {
                val hi = rest.getOrNull(i + 1)?.digitToIntOrNull(16)
                val lo = rest.getOrNull(i + 2)?.digitToIntOrNull(16)
                if (hi == null || lo == null) return null
                out.write(hi * 16 + lo)
                i += 3
            } else {
                out.write(c.toString().toByteArray(Charsets.UTF_8))
                i++
            }
        }
        return out.toString("UTF-8")
    }

    /** An address for a file that has no path of its own (one reached through the system's file picker): the same [key] and [name] always give the same address. */
    fun documentUri(key: String, name: String): String = fileUri("/document/" + Integer.toHexString(key.hashCode()) + "/" + name)

    // ------------------------------------------------------------------ changing text

    /** The one stretch of a text that differs: [start] until [end] of the old text becomes [insert]. */
    class Splice(val start: Int, val end: Int, val insert: String) {
        /** Where a place [offset] of the old text is in the new one: before the change it stays, after it moves, inside it goes to the end of what was put in. */
        fun map(offset: Int): Int = when {
            offset <= start -> offset
            offset >= end -> offset + insert.length - (end - start)
            else -> start + minOf(offset - start, insert.length)
        }
    }

    /** What has to be replaced to turn [old] into [new] (their common beginning and ending are kept), or null when they are the same. */
    fun splice(old: String, new: String): Splice? {
        if (old == new) return null
        val most = minOf(old.length, new.length)
        var p = 0
        while (p < most && old[p] == new[p]) p++
        var s = 0
        while (s < most - p && old[old.length - 1 - s] == new[new.length - 1 - s]) s++
        // A letter written with two units is not cut in half.
        if (p > 0 && old[p - 1].isHighSurrogate()) p--
        if (s > 0 && old[old.length - s].isLowSurrogate()) s--
        return Splice(p, old.length - s, new.substring(p, new.length - s))
    }

    // ------------------------------------------------------------------ reading answers

    @Suppress("UNCHECKED_CAST")
    private fun Any?.obj(): Map<String, Any?>? = this as? Map<String, Any?>

    private fun Any?.list(): List<Any?>? = this as? List<Any?>

    private fun Any?.int(): Int = (this as? Number)?.toInt() ?: 0

    private fun Map<String, Any?>.range(): IntArray? {
        val r = this["range"].obj() ?: return null
        val a = r["start"].obj() ?: return null
        val b = r["end"].obj() ?: return null
        return intArrayOf(a["line"].int(), a["character"].int(), b["line"].int(), b["character"].int())
    }

    /** The file and the problems of a `textDocument/publishDiagnostics` message. */
    fun diagnostics(params: Any?): Pair<String, List<Diagnostic>>? {
        val p = params.obj() ?: return null
        val uri = p["uri"] as? String ?: return null
        val out = ArrayList<Diagnostic>()
        for (d in p["diagnostics"].list().orEmpty()) {
            val m = d.obj() ?: continue
            val r = m.range() ?: continue
            out.add(Diagnostic(r[0], r[1], r[2], r[3], (m["severity"] as? Number)?.toInt() ?: Diagnostic.ERROR, m["message"] as? String ?: "", m["source"] as? String))
        }
        return uri to out
    }

    /** The suggestions of a `textDocument/completion` answer (a list, or an object with `items`). */
    fun completions(result: Any?): List<CompletionEntry> {
        val items = result.list() ?: result.obj()?.get("items").list() ?: return emptyList()
        val out = ArrayList<CompletionEntry>()
        for (i in items) {
            val m = i.obj() ?: continue
            val label = m["label"] as? String ?: continue
            val snippet = (m["insertTextFormat"] as? Number)?.toInt() == 2
            var text = m["textEdit"].obj()?.get("newText") as? String ?: m["insertText"] as? String ?: label
            if (snippet) text = plainSnippet(text)
            out.add(CompletionEntry(label, text, m["detail"] as? String))
        }
        return out
    }

    /** The words of a `textDocument/hover` answer, or null when it has none. */
    fun hover(result: Any?): String? {
        val contents = result.obj()?.get("contents") ?: return null
        val parts = ArrayList<String>()
        fun add(x: Any?) {
            when (x) {
                is String -> parts.add(x)
                is Map<*, *> -> (x["value"] as? String)?.let { parts.add(it) }
                is List<*> -> x.forEach { add(it) }
            }
        }
        add(contents)
        val text = parts.joinToString("\n\n") { stripFences(it) }.trim()
        return text.ifEmpty { null }
    }

    /** Takes the lines that open and close a code block out of Markdown, and keeps the code. */
    fun stripFences(s: String): String = s.lines().filter { !it.trimStart().startsWith("```") }.joinToString("\n")

    /** The places of a `textDocument/definition` answer: one place, a list of them, or of links. */
    fun locations(result: Any?): List<Location> {
        val items = result.list() ?: listOfNotNull(result)
        val out = ArrayList<Location>()
        for (i in items) {
            val m = i.obj() ?: continue
            val uri = (m["uri"] ?: m["targetUri"]) as? String ?: continue
            val r = (m["range"] ?: m["targetSelectionRange"] ?: m["targetRange"]).obj() ?: continue
            val start = r["start"].obj() ?: continue
            out.add(Location(uri, start["line"].int(), start["character"].int()))
        }
        return out
    }

    /** The changes of a `textDocument/formatting` answer. */
    fun edits(result: Any?): List<RangeEdit> {
        val out = ArrayList<RangeEdit>()
        for (e in result.list().orEmpty()) out.addAll(listOfNotNull(edit(e)))
        return out
    }

    private fun edit(e: Any?): RangeEdit? {
        val m = e.obj() ?: return null
        val r = m.range() ?: return null
        return RangeEdit(r[0], r[1], r[2], r[3], m["newText"] as? String ?: "")
    }

    /** The changes of a `textDocument/rename` answer, by file: both `changes` and `documentChanges` are read. */
    fun workspaceEdit(result: Any?): Map<String, List<RangeEdit>> {
        val m = result.obj() ?: return emptyMap()
        val out = LinkedHashMap<String, MutableList<RangeEdit>>()
        m["changes"].obj()?.forEach { (uri, edits) -> out.getOrPut(uri) { ArrayList() }.addAll(edits(edits)) }
        for (d in m["documentChanges"].list().orEmpty()) {
            val c = d.obj() ?: continue
            val uri = c["textDocument"].obj()?.get("uri") as? String ?: continue
            out.getOrPut(uri) { ArrayList() }.addAll(edits(c["edits"]))
        }
        return out
    }

    /** [text] with all [edits] made. The places are read in the text as it is now, so the edits do not move each other. */
    fun applyEdits(text: String, edits: List<RangeEdit>): String {
        val b = StringBuilder()
        var at = 0
        for ((from, to, with) in resolve(text, edits)) {
            b.append(text, at, from).append(with)
            at = to
        }
        b.append(text, at, text.length)
        return b.toString()
    }

    /**
     * The edits as stretches of [text]: where each starts and ends, and what is put there, in text order. An edit that
     * begins inside the one before it is dropped, as no server should send such edits.
     */
    fun resolve(text: String, edits: List<RangeEdit>): List<Triple<Int, Int, String>> {
        val starts = lineStarts(text)
        val spans = edits.map { Triple(offsetIn(text, starts, it.startLine, it.startChar), offsetIn(text, starts, it.endLine, it.endChar), it.newText) }
            .map { if (it.second < it.first) Triple(it.first, it.first, it.third) else it }
            .sortedWith(compareBy({ it.first }, { it.second }))
        val out = ArrayList<Triple<Int, Int, String>>(spans.size)
        var at = 0
        for (s in spans) {
            if (s.first < at) continue
            out.add(s)
            at = s.second
        }
        return out
    }

    /** A snippet as plain text: tab stops go, placeholders keep their words, a choice keeps its first word. */
    fun plainSnippet(s: String): String {
        val b = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length && s[i + 1] in "\\$}") {
                b.append(s[i + 1])
                i += 2
            } else if (c == '$' && i + 1 < s.length && s[i + 1].isDigit()) {
                i++
                while (i < s.length && s[i].isDigit()) i++
            } else if (c == '$' && i + 1 < s.length && s[i + 1] == '{') {
                val close = closing(s, i + 1)
                val inner = s.substring(i + 2, if (close < 0) s.length else close)
                val colon = inner.indexOf(':')
                val bar = inner.indexOf('|')
                b.append(
                    when {
                        colon >= 0 && inner.substring(0, colon).all { it.isDigit() } -> plainSnippet(inner.substring(colon + 1))
                        bar >= 0 && inner.substring(0, bar).all { it.isDigit() } -> inner.substring(bar + 1).trimEnd('|').substringBefore(',')
                        else -> ""
                    },
                )
                i = if (close < 0) s.length else close + 1
            } else {
                b.append(c)
                i++
            }
        }
        return b.toString()
    }

    /** The index of the `}` that closes the `{` at [open], or -1. */
    private fun closing(s: String, open: Int): Int {
        var depth = 0
        var i = open
        while (i < s.length) {
            when {
                s[i] == '\\' -> i++
                s[i] == '{' -> depth++
                s[i] == '}' -> if (--depth == 0) return i
            }
            i++
        }
        return -1
    }
}
