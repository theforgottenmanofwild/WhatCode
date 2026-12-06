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
    /** The server's own name for the problem, such as `2322` or `no-unused-vars`. */
    val code: String? = null,
    /** Other places the problem points at, such as where a name was first declared. */
    val related: List<RelatedInfo> = emptyList(),
    /** 1 means the code is not used (it can be shown faded), 2 means it is deprecated. */
    val tags: Set<Int> = emptySet(),
    /** A page that explains the problem, when the server gives one. */
    val docUrl: String? = null,
    /** What the server sent, as it sent it: a request for fixes has to hand it back unchanged. */
    val raw: Map<String, Any?>? = null,
) {
    companion object {
        const val ERROR = 1
        const val WARNING = 2
        const val INFO = 3
        const val HINT = 4
        const val UNNECESSARY = 1
        const val DEPRECATED = 2
    }
}

/** A place a problem points at, with a few words about why. */
class RelatedInfo(val uri: String, val line: Int, val character: Int, val message: String)

/**
 * One suggestion: what is shown ([label]), what is put in the text ([insert]) and a short note ([detail]). The rest is
 * what a server may add: the [kind] (the numbers of the protocol), words of [documentation], the words that [sortText]
 * and [filterText] put it in order and match it by, and [additional] changes to make elsewhere in the file, such as
 * the line of an import.
 */
class CompletionEntry(
    val label: String,
    val insert: String,
    val detail: String?,
    val kind: Int = 0,
    val documentation: String? = null,
    val sortText: String? = null,
    val filterText: String? = null,
    val additional: List<RangeEdit> = emptyList(),
    val deprecated: Boolean = false,
    /** What the server sent, as it sent it: a request to fill in the rest (see [LspClient.completionExtras]) has to hand it back. */
    val raw: Map<String, Any?>? = null,
    /** Where the cursor goes inside [insert] (the first stop of a snippet); null for its end. */
    val insertCursor: Int? = null,
    /** Where the stretch the server wants replaced begins (line and character), or -1 to replace the typed word. */
    val replaceLine: Int = -1,
    val replaceChar: Int = -1,
) {
    /** The client that offered it, so the same server is asked again. */
    @Volatile var owner: LspClient? = null
}

/** A place in a file named by the server: its [uri], and the line and character where it begins. */
class Location(val uri: String, val line: Int, val character: Int)

/** A stretch of a file by line and character. */
class TextSpan(val startLine: Int, val startChar: Int, val endLine: Int, val endChar: Int)

/** One change a server asks for: replace the stretch from the start to the end with [newText]. */
class RangeEdit(val startLine: Int, val startChar: Int, val endLine: Int, val endChar: Int, val newText: String)

/** A command a server runs for a fix, with the arguments it wants handed back. */
class LspCommand(val title: String, val command: String, val arguments: List<Any?>)

/**
 * One thing a server offers to do about a place in the text: a quick fix, a refactoring or a source action such as
 * organizing imports. It has [edit] changes to make, a [command] to run, or neither when the server wants it asked
 * again ([data], see [LspClient.resolveAction]). [owner] is the client that offered it, so that it is asked again, and
 * its command run, by the same server.
 */
class CodeAction(
    val title: String,
    val kind: String?,
    val preferred: Boolean,
    /** Why the server does not allow it now, or null when it does. */
    val disabled: String?,
    val edit: Map<String, List<RangeEdit>>?,
    val command: LspCommand?,
    val raw: Map<String, Any?>?,
) {
    @Volatile var owner: LspClient? = null

    val isQuickFix: Boolean get() = kind == null || kind.startsWith("quickfix")
}

/** One way to call a function: its text ([label]), the stretches of it that are its parameters, and words about it. */
class SignatureInfo(
    val label: String,
    val documentation: String?,
    /** For each parameter, where it begins and ends in [label]. */
    val parameters: List<IntRange>,
    val parameterDocs: List<String?>,
    val activeParameter: Int?,
)

/** What `textDocument/signatureHelp` answers: the ways to call the function and which one and which parameter is in use. */
class SignatureHelp(val signatures: List<SignatureInfo>, val activeSignature: Int, val activeParameter: Int)

/** One entry of the outline a server gives: a name, what it is, and where it is (the start of its name). */
class DocSymbol(val name: String, val detail: String?, val kind: Int, val line: Int, val character: Int, val depth: Int)

/**
 * One entry of the outline a server gives, with the whole stretch it covers (not only where its name is): what
 * breadcrumbs need to say which entries hold the cursor. Places are lines and characters from 0, as the protocol has them.
 */
class ScopeSymbol(
    val name: String, val kind: Int,
    val startLine: Int, val startCharacter: Int, val endLine: Int, val endCharacter: Int,
    val nameLine: Int, val nameCharacter: Int,
)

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
    /** The answer to a request for the problems of [uri]; null when it says they are as they were, or is no report. */
    fun diagnosticReport(uri: String, result: Any?): List<Diagnostic>? {
        val r = result.obj() ?: return null
        if (r["kind"] != "full") return null
        return diagnostics(mapOf("uri" to uri, "diagnostics" to r["items"]))?.second
    }

    /** The answer to `textDocument/documentHighlight`. */
    fun highlights(result: Any?): List<TextSpan> = result.list().orEmpty().mapNotNull { item ->
        val r = item.obj()?.range() ?: return@mapNotNull null
        TextSpan(r[0], r[1], r[2], r[3])
    }

    /**
     * The hints of a `textDocument/inlayHint` answer (or of one `inlayHint/resolve` answer in a list). A label that is a
     * list of parts is joined; the first part that says where it leads gives [InlayHint.place], and the first words of
     * explanation, from the hint or from a part, are its tooltip. Anything that is not a hint is left out, and no more
     * than [InlayHints.MAX_HINTS] are read.
     */
    fun inlayHints(result: Any?): List<InlayHint> {
        val out = ArrayList<InlayHint>()
        for (item in result.list().orEmpty()) {
            if (out.size >= InlayHints.MAX_HINTS) break
            val m = item.obj() ?: continue
            val at = m["position"].obj() ?: continue
            var place: Location? = null
            var partTip: String? = null
            val label = when (val l = m["label"]) {
                is String -> l
                is List<*> -> {
                    val b = StringBuilder()
                    for (part in l) {
                        val pm = part.obj() ?: continue
                        b.append(pm["value"] as? String ?: "")
                        if (place == null) place = pm["location"]?.let { locations(it).firstOrNull() }
                        if (partTip == null) partTip = markup(pm["tooltip"])
                    }
                    b.toString()
                }
                else -> continue
            }
            if (label.isBlank()) continue
            out.add(
                InlayHint(
                    at["line"].int(), at["character"].int(), label, (m["kind"] as? Number)?.toInt() ?: 0,
                    markup(m["tooltip"]) ?: partTip, place,
                    m["textEdits"].list().orEmpty().mapNotNull { edit(it) }, m,
                ),
            )
        }
        return out
    }

    /**
     * The lenses of a `textDocument/codeLens` answer (or of one `codeLens/resolve` answer in a list). A lens whose
     * command is missing is kept, because a server may fill it in when asked ([CodeLens.raw] is what it is handed back).
     * Anything that is not a lens, with no range, is left out, and no more than [CodeLenses.MAX_LENSES] are read.
     */
    fun codeLenses(result: Any?): List<CodeLens> {
        val out = ArrayList<CodeLens>()
        for (item in result.list().orEmpty()) {
            if (out.size >= CodeLenses.MAX_LENSES) break
            val m = item.obj() ?: continue
            val range = m["range"].obj() ?: continue
            val start = range["start"].obj() ?: continue
            val end = range["end"].obj() ?: start
            val command = m["command"].obj()?.let { command(it) }
            out.add(CodeLens(start["line"].int(), start["character"].int(), end["line"].int(), end["character"].int(), command, m))
        }
        return out
    }

    /** The tag of a symbol that says it is deprecated (not the number a problem's tag of that meaning has). */
    private const val SYMBOL_TAG_DEPRECATED = 1

    /**
     * The symbols of a `workspace/symbol` answer (or of one `workspaceSymbol/resolve` answer in a list). Both forms are
     * read: a symbol that says where it is, and one whose location is only a file, which has [WorkspaceSymbol.line] -1
     * until the server fills it in. Anything with no name or file is left out, and no more than
     * [WorkspaceSymbols.MAX_READ] are read.
     */
    fun workspaceSymbols(result: Any?): List<WorkspaceSymbol> {
        val out = ArrayList<WorkspaceSymbol>()
        for (item in result.list().orEmpty()) {
            if (out.size >= WorkspaceSymbols.MAX_READ) break
            val m = item.obj() ?: continue
            val name = m["name"] as? String ?: continue
            if (name.isEmpty()) continue
            val location = m["location"].obj() ?: continue
            val uri = location["uri"] as? String ?: continue
            val start = location["range"].obj()?.get("start").obj()
            val tags = m["tags"].list().orEmpty().mapNotNull { (it as? Number)?.toInt() }
            out.add(
                WorkspaceSymbol(
                    name, m["containerName"] as? String, (m["kind"] as? Number)?.toInt() ?: 0, uri,
                    (start?.get("line") as? Number)?.toInt() ?: -1, (start?.get("character") as? Number)?.toInt() ?: 0,
                    m["deprecated"] == true || SYMBOL_TAG_DEPRECATED in tags, m,
                ),
            )
        }
        return out
    }

    /** One entry of a call or type hierarchy; null when it has no name or file. The name is where its selection range begins (its range when there is none). */
    private fun hierarchyItem(x: Any?): HierarchyItem? {
        val m = x.obj() ?: return null
        val name = m["name"] as? String ?: return null
        val uri = m["uri"] as? String ?: return null
        if (name.isEmpty()) return null
        val start = (m["selectionRange"].obj() ?: m["range"].obj())?.get("start").obj()
        val tags = m["tags"].list().orEmpty().mapNotNull { (it as? Number)?.toInt() }
        return HierarchyItem(
            name, m["detail"] as? String, m["kind"].int(), uri, start?.get("line").int(), start?.get("character").int(),
            SYMBOL_TAG_DEPRECATED in tags, m,
        )
    }

    /**
     * The entries of an answer to `textDocument/prepareCallHierarchy`, `textDocument/prepareTypeHierarchy`, or to a request
     * for the parents or children of a type (a list of entries; null and anything that is not a list are no entries). No
     * more than [Hierarchies.MAX_READ] are read.
     */
    fun hierarchyItems(result: Any?): List<HierarchyItem> = result.list().orEmpty().asSequence().take(Hierarchies.MAX_READ).mapNotNull { hierarchyItem(it) }.toList()

    /**
     * The steps of an answer to `callHierarchy/incomingCalls` (the entry is the caller, under `from`) or to
     * `callHierarchy/outgoingCalls` (the entry is the one called, under `to`), each with how many places make the call.
     */
    fun callEdges(result: Any?, incoming: Boolean): List<HierarchyEdge> {
        val out = ArrayList<HierarchyEdge>()
        for (x in result.list().orEmpty()) {
            if (out.size >= Hierarchies.MAX_READ) break
            val m = x.obj() ?: continue
            val item = hierarchyItem(m[if (incoming) "from" else "to"]) ?: continue
            out.add(HierarchyEdge(item, m["fromRanges"].list()?.size ?: 0))
        }
        return out
    }

    /**
     * The answer to `textDocument/selectionRange` for one place: the ranges around it, the smallest first (each one's
     * `parent` is the next bigger). Only the first place of the answer is read, because one was asked about. A range that
     * has no start and end is where the chain stops, and no more than [SelectionRanges.MAX_LEVELS] are read.
     */
    fun selectionChain(result: Any?): List<TextSpan> {
        var node = result.list()?.firstOrNull().obj()
        val out = ArrayList<TextSpan>()
        while (node != null && out.size < SelectionRanges.MAX_LEVELS) {
            val r = node["range"].obj() ?: break
            val s = r["start"].obj() ?: break
            val e = r["end"].obj() ?: break
            out.add(TextSpan(s["line"].int(), s["character"].int(), e["line"].int(), e["character"].int()))
            node = node["parent"].obj()
        }
        return out
    }

    /**
     * The answer to `textDocument/foldingRange`: the stretches of lines that can be folded. An entry without a start line
     * and an end line is left out, and no more than [FoldingRanges.MAX_READ] are read.
     */
    fun foldingSpans(result: Any?): List<FoldSpan> {
        val out = ArrayList<FoldSpan>()
        for (x in result.list().orEmpty()) {
            if (out.size >= FoldingRanges.MAX_READ) break
            val m = x.obj() ?: continue
            val start = (m["startLine"] as? Number)?.toInt() ?: continue
            val end = (m["endLine"] as? Number)?.toInt() ?: continue
            out.add(FoldSpan(start, end, m["kind"] as? String))
        }
        return out
    }

    /**
     * The links of a `textDocument/documentLink` answer (or of one `documentLink/resolve` answer in a list). A link with
     * no target is kept, because a server may say where it leads when asked ([DocLink.raw] is what it is handed back);
     * one with no range is left out, and no more than [DocumentLinks.MAX_READ] are read.
     */
    fun documentLinks(result: Any?): List<DocLink> {
        val out = ArrayList<DocLink>()
        for (item in result.list().orEmpty()) {
            if (out.size >= DocumentLinks.MAX_READ) break
            val m = item.obj() ?: continue
            val range = m["range"].obj() ?: continue
            val start = range["start"].obj() ?: continue
            val end = range["end"].obj() ?: start
            out.add(
                DocLink(
                    start["line"].int(), start["character"].int(), end["line"].int(), end["character"].int(),
                    (m["target"] as? String)?.takeIf { it.isNotBlank() }, (m["tooltip"] as? String)?.takeIf { it.isNotBlank() }, m,
                ),
            )
        }
        return out
    }

    /** A list of whole numbers, or null when it is not one (or, with a [limit], is longer than that). */
    private fun numbers(x: Any?, limit: Int = Int.MAX_VALUE): IntArray? {
        val l = x.list() ?: return null
        if (l.size > limit) return null
        return IntArray(l.size) { (l[it] as? Number)?.toInt() ?: return null }
    }

    /**
     * The answer to `textDocument/semanticTokens/full` or `/range`: the numbers and the id to ask for later changes with,
     * or null when it is no list of tokens (a server with nothing to say answers null).
     */
    fun semanticData(result: Any?): SemanticData? {
        val m = result.obj() ?: return null
        val data = numbers(m["data"], SemanticTokens.MAX_TOKENS * 5) ?: return null
        return SemanticData(m["resultId"] as? String, data)
    }

    /** The answer to `textDocument/semanticTokens/full/delta`: every token again, or the edits to the list asked from. */
    fun semanticDelta(result: Any?): SemanticDelta? {
        val m = result.obj() ?: return null
        val id = m["resultId"] as? String
        if (m["data"] != null) return SemanticDelta(id, numbers(m["data"], SemanticTokens.MAX_TOKENS * 5) ?: return null, emptyList())
        val edits = ArrayList<SemanticEdit>()
        for (e in m["edits"].list() ?: return null) {
            val em = e.obj() ?: return null
            edits.add(SemanticEdit(em["start"].int(), em["deleteCount"].int(), numbers(em["data"]) ?: IntArray(0)))
        }
        return SemanticDelta(id, null, edits)
    }

    fun diagnostics(params: Any?): Pair<String, List<Diagnostic>>? {
        val p = params.obj() ?: return null
        val uri = p["uri"] as? String ?: return null
        val out = ArrayList<Diagnostic>()
        for (d in p["diagnostics"].list().orEmpty()) {
            val m = d.obj() ?: continue
            val r = m.range() ?: continue
            out.add(diagnostic(m, r))
        }
        return uri to out
    }

    /** One problem from its JSON object [m] whose range is already read as [r]. */
    private fun diagnostic(m: Map<String, Any?>, r: IntArray): Diagnostic {
        val code = when (val c = m["code"]) {
            is String -> c.takeIf { it.isNotEmpty() }
            is Number -> if (c.toDouble() == c.toLong().toDouble()) c.toLong().toString() else c.toString()
            else -> null
        }
        val related = ArrayList<RelatedInfo>()
        for (x in m["relatedInformation"].list().orEmpty()) {
            val info = x.obj() ?: continue
            val loc = info["location"].obj() ?: continue
            val uri = loc["uri"] as? String ?: continue
            val start = loc["range"].obj()?.get("start").obj() ?: continue
            related.add(RelatedInfo(uri, start["line"].int(), start["character"].int(), info["message"] as? String ?: ""))
        }
        val tags = m["tags"].list().orEmpty().mapNotNull { (it as? Number)?.toInt() }.toSet()
        return Diagnostic(
            r[0], r[1], r[2], r[3], (m["severity"] as? Number)?.toInt() ?: Diagnostic.ERROR, m["message"] as? String ?: "",
            m["source"] as? String, code, related, tags, m["codeDescription"].obj()?.get("href") as? String, m,
        )
    }

    /** The suggestions of a `textDocument/completion` answer (a list, or an object with `items`). */
    fun completions(result: Any?): List<CompletionEntry> {
        val items = result.list() ?: result.obj()?.get("items").list() ?: return emptyList()
        val out = ArrayList<CompletionEntry>()
        for (i in items) {
            val m = i.obj() ?: continue
            val label = m["label"] as? String ?: continue
            val isSnippet = (m["insertTextFormat"] as? Number)?.toInt() == 2
            val textEdit = m["textEdit"].obj()
            var text = textEdit?.get("newText") as? String ?: m["insertText"] as? String ?: label
            var stop: Int? = null
            if (isSnippet) {
                val parsed = snippet(text)
                text = parsed.first
                stop = parsed.second
            }
            // A plain edit has a range; one that offers to insert or replace has both, and inserting is what is done.
            val from = (textEdit?.get("range") ?: textEdit?.get("insert")).obj()?.get("start").obj()
            val extra = ArrayList<RangeEdit>()
            for (e in m["additionalTextEdits"].list().orEmpty()) edit(e)?.let { extra.add(it) }
            val tags = m["tags"].list().orEmpty().mapNotNull { (it as? Number)?.toInt() }
            out.add(
                CompletionEntry(
                    label, text, m["detail"] as? String ?: m["labelDetails"].obj()?.get("detail") as? String,
                    kind = (m["kind"] as? Number)?.toInt() ?: 0,
                    documentation = markup(m["documentation"]),
                    sortText = m["sortText"] as? String,
                    filterText = m["filterText"] as? String,
                    additional = extra,
                    deprecated = m["deprecated"] == true || 1 in tags,
                    raw = m,
                    insertCursor = stop,
                    replaceLine = (from?.get("line") as? Number)?.toInt() ?: -1,
                    replaceChar = (from?.get("character") as? Number)?.toInt() ?: -1,
                ),
            )
        }
        return out
    }

    /** The words of a `MarkupContent`, a plain string or a list of those, or null when there are none. */
    fun markup(x: Any?): String? {
        val parts = ArrayList<String>()
        fun add(v: Any?) {
            when (v) {
                is String -> parts.add(v)
                is Map<*, *> -> (v["value"] as? String)?.let { parts.add(it) }
                is List<*> -> v.forEach { add(it) }
            }
        }
        add(x)
        val text = parts.joinToString("\n\n").trim()
        return text.ifEmpty { null }
    }

    /** The words of a `textDocument/hover` answer as the server wrote them (Markdown with its code blocks), or null. */
    fun hoverMarkdown(result: Any?): String? {
        val contents = result.obj()?.get("contents") ?: return null
        val parts = ArrayList<String>()
        fun add(x: Any?) {
            when (x) {
                is String -> parts.add(x)
                is Map<*, *> -> {
                    val value = x["value"] as? String ?: return
                    // The old form, a language and a piece of code, is written as a code block.
                    val language = x["language"] as? String
                    parts.add(if (language != null) "```$language\n$value\n```" else value)
                }
                is List<*> -> x.forEach { add(it) }
            }
        }
        add(contents)
        val text = parts.joinToString("\n\n---\n\n").trim()
        return text.ifEmpty { null }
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

    /**
     * The things a server offers in answer to `textDocument/codeAction`: each item is a code action, or an old style
     * command (which has a `command` that is a text). The edits are read as for a rename.
     */
    fun codeActions(result: Any?): List<CodeAction> {
        val out = ArrayList<CodeAction>()
        for (i in result.list().orEmpty()) {
            val m = i.obj() ?: continue
            val title = m["title"] as? String ?: continue
            val bare = m["command"] is String
            val command = if (bare) command(m) else m["command"].obj()?.let { command(it) }
            val edit = m["edit"].obj()?.let { workspaceEdit(it) }
            out.add(
                CodeAction(
                    title, m["kind"] as? String, m["isPreferred"] == true, m["disabled"].obj()?.get("reason") as? String ?: if (m["disabled"] != null) "" else null,
                    edit?.takeIf { it.isNotEmpty() }, command, if (bare) null else m,
                ),
            )
        }
        return out
    }

    private fun command(m: Map<String, Any?>): LspCommand? {
        val name = m["command"] as? String ?: return null
        return LspCommand(m["title"] as? String ?: name, name, m["arguments"].list().orEmpty())
    }

    /** The answer of `textDocument/signatureHelp`, or null when the cursor is in no call. */
    fun signatureHelp(result: Any?): SignatureHelp? {
        val m = result.obj() ?: return null
        val signatures = ArrayList<SignatureInfo>()
        for (s in m["signatures"].list().orEmpty()) {
            val sm = s.obj() ?: continue
            val label = sm["label"] as? String ?: continue
            val ranges = ArrayList<IntRange>()
            val docs = ArrayList<String?>()
            for (p in sm["parameters"].list().orEmpty()) {
                val pm = p.obj() ?: continue
                val l = pm["label"]
                val range = when (l) {
                    is String -> label.indexOf(l).takeIf { it >= 0 && l.isNotEmpty() }?.let { it until it + l.length }
                    is List<*> -> {
                        val a = (l.getOrNull(0) as? Number)?.toInt()
                        val b = (l.getOrNull(1) as? Number)?.toInt()
                        if (a != null && b != null && a in 0..b && b <= label.length) a until b else null
                    }
                    else -> null
                }
                ranges.add(range ?: IntRange.EMPTY)
                docs.add(markup(pm["documentation"]))
            }
            signatures.add(SignatureInfo(label, markup(sm["documentation"]), ranges, docs, (sm["activeParameter"] as? Number)?.toInt()))
        }
        if (signatures.isEmpty()) return null
        val active = ((m["activeSignature"] as? Number)?.toInt() ?: 0).coerceIn(0, signatures.size - 1)
        return SignatureHelp(signatures, active, (m["activeParameter"] as? Number)?.toInt() ?: 0)
    }

    /**
     * The outline in answer to `textDocument/documentSymbol`, as one list in the order of the file with each entry's
     * depth. Both forms are read: a tree of symbols, and a flat list that says where each one is.
     */
    fun documentSymbols(result: Any?, uri: String? = null): List<DocSymbol> {
        val out = ArrayList<DocSymbol>()
        fun walk(items: List<Any?>, depth: Int) {
            for (i in items) {
                val m = i.obj() ?: continue
                val name = m["name"] as? String ?: continue
                val kind = (m["kind"] as? Number)?.toInt() ?: 0
                val at = (m["selectionRange"] ?: m["range"]).obj()?.get("start").obj()
                    ?: m["location"].obj()?.let { loc ->
                        if (uri != null && loc["uri"] != uri) null else loc["range"].obj()?.get("start").obj()
                    }
                    ?: continue
                out.add(DocSymbol(name, m["detail"] as? String ?: m["containerName"] as? String, kind, at["line"].int(), at["character"].int(), depth))
                walk(m["children"].list().orEmpty(), depth + 1)
            }
        }
        walk(result.list().orEmpty(), 0)
        return out
    }

    /**
     * The outline in answer to `textDocument/documentSymbol` with the stretch of every entry, for breadcrumbs: a tree of
     * symbols (each with its `range` and the `selectionRange` of its name) or a flat list that says where each one is
     * (its `location.range`, which then also stands for the name). An entry without a name or a place, one of another
     * file, and every entry after the first [Breadcrumbs.MAX_READ] are left out. Nesting is not read from the answer but
     * worked out from the stretches (see [ScopeTree]), so both forms come out the same.
     */
    fun scopeSymbols(result: Any?, uri: String? = null): List<ScopeSymbol> {
        val out = ArrayList<ScopeSymbol>()
        fun walk(items: List<Any?>) {
            for (i in items) {
                if (out.size >= Breadcrumbs.MAX_READ) return
                val m = i.obj() ?: continue
                val name = m["name"] as? String ?: continue
                val kind = (m["kind"] as? Number)?.toInt() ?: 0
                val loc = m["location"].obj()
                if (loc != null && uri != null && loc["uri"] != uri) continue
                val range = (m["range"] ?: loc?.get("range")).obj() ?: continue
                val start = range["start"].obj() ?: continue
                val end = range["end"].obj() ?: continue
                val nameAt = m["selectionRange"].obj()?.get("start").obj() ?: start
                out.add(
                    ScopeSymbol(
                        name, kind, start["line"].int(), start["character"].int(), end["line"].int(), end["character"].int(),
                        nameAt["line"].int(), nameAt["character"].int(),
                    ),
                )
                walk(m["children"].list().orEmpty())
            }
        }
        walk(result.list().orEmpty())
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
    fun plainSnippet(s: String): String = snippet(s).first

    /** [plainSnippet] of [s], with where its first stop is (`$1`, else `$0`) in that text; null when it has none. */
    fun snippet(s: String): Pair<String, Int?> {
        val out = StringBuilder()
        val stops = HashMap<Int, Int>()
        readSnippet(s, out, stops)
        val first = stops.keys.filter { it > 0 }.minOrNull() ?: 0
        return out.toString() to stops[first]
    }

    private fun readSnippet(s: String, b: StringBuilder, stops: HashMap<Int, Int>) {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length && s[i + 1] in "\\$}") {
                b.append(s[i + 1])
                i += 2
            } else if (c == '$' && i + 1 < s.length && s[i + 1].isDigit()) {
                i++
                var n = 0
                while (i < s.length && s[i].isDigit()) n = minOf(10_000, n * 10 + (s[i++] - '0'))
                stops.putIfAbsent(n, b.length)
            } else if (c == '$' && i + 1 < s.length && s[i + 1] == '{') {
                val close = closing(s, i + 1)
                val inner = s.substring(i + 2, if (close < 0) s.length else close)
                val colon = inner.indexOf(':')
                val bar = inner.indexOf('|')
                val number = inner.takeWhile { it.isDigit() }.toIntOrNull()
                if (number != null) stops.putIfAbsent(number, b.length)
                when {
                    colon >= 0 && inner.substring(0, colon).all { it.isDigit() } -> readSnippet(inner.substring(colon + 1), b, stops)
                    bar >= 0 && inner.substring(0, bar).all { it.isDigit() } -> b.append(inner.substring(bar + 1).trimEnd('|').substringBefore(','))
                }
                i = if (close < 0) s.length else close + 1
            } else {
                b.append(c)
                i++
            }
        }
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
