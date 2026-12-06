package com.whatcode.lsp

/**
 * One entry of the answer to `workspace/symbol`: a named thing (a class, a function, a constant) somewhere in the project.
 * [line] and [character] are where its name begins, or -1 when the server sent only the file and fills in the place when
 * it is asked for the one chosen (see [LspClient.resolveWorkspaceSymbol]); [raw] is the object as it was sent, which that
 * request has to hand back. [container] is what the symbol is in (a class, a module), when the server says.
 */
class WorkspaceSymbol(
    val name: String,
    val container: String?,
    val kind: Int,
    val uri: String,
    val line: Int,
    val character: Int,
    val deprecated: Boolean = false,
    val raw: Map<String, Any?>? = null,
) {
    /** The client that sent it, so the same server is asked to fill in its place. */
    @Volatile var owner: LspClient? = null

    /** True when the place of the name in its file is known. */
    val placed: Boolean get() = line >= 0
}

/**
 * Symbols in the whole project: joining the answers of several servers, putting them in the order a person looking for
 * one wants them, and the words written for each in a list. Servers filter by what was typed in their own way (some match
 * letters in order, some only the start), so the answers are put in order here and never thrown away because of how they
 * fit. No Android here (unit tested).
 */
object WorkspaceSymbols {

    /** The most symbols read from one server's answer; a server that sends the whole project for one letter is cut. */
    const val MAX_READ = 5000

    /** Milliseconds after the last letter typed before the servers are asked. */
    const val DEBOUNCE_MS = 300L

    /** The most symbols shown at once when nothing else is chosen, and the room for what the person may choose (see [LspUiSettings.symbolMax]). */
    const val DEFAULT_MAX = 100

    /** The symbols a server sends are kept apart from each other by name and place: two servers that both know a class list it once. */
    private data class Key(val name: String, val uri: String, val line: Int, val character: Int)

    /** The answers of every server, one list, with a symbol that two servers sent listed once (the first server's). */
    fun join(answers: List<List<WorkspaceSymbol>>): List<WorkspaceSymbol> =
        LspMerge.union(answers) { Key(it.name, it.uri, it.line, it.character) }

    /** The names the protocol gives to the numbers of a symbol's kind, for the words in a list; null for a number it has not got. */
    fun kindName(kind: Int): String? = when (kind) {
        1 -> "file"
        2 -> "module"
        3 -> "namespace"
        4 -> "package"
        5 -> "class"
        6 -> "method"
        7 -> "property"
        8 -> "field"
        9 -> "constructor"
        10 -> "enum"
        11 -> "interface"
        12 -> "function"
        13 -> "variable"
        14 -> "constant"
        15 -> "string"
        16 -> "number"
        17 -> "boolean"
        18 -> "array"
        19 -> "object"
        20 -> "key"
        21 -> "null"
        22 -> "enum member"
        23 -> "struct"
        24 -> "event"
        25 -> "operator"
        26 -> "type parameter"
        else -> null
    }

    /** True for the kinds that declare a type, a module or a callable thing, as against a variable, a field or a literal. */
    fun isDeclaration(kind: Int): Boolean = kind in DECLARATIONS

    private val DECLARATIONS = setOf(2, 3, 4, 5, 6, 9, 10, 11, 12, 23)

    /** 0 for a type or module, 1 for something that is called, 2 for the rest: types are looked for more often than the fields in them. */
    private fun group(kind: Int): Int = when (kind) {
        2, 3, 4, 5, 10, 11, 23 -> 0
        6, 9, 12 -> 1
        else -> 2
    }

    /**
     * How well [name] fits the [typed] letters, the lowest being the best: -2 is the very same name, -1 the same in other
     * capitals, 0 to 3 as [CompletionRank.rank] says, and 4 does not fit (a server may match in a way this does not know).
     */
    private fun fit(name: String, typed: String): Int {
        if (typed.isEmpty()) return 0
        if (name == typed) return -2
        if (name.equals(typed, ignoreCase = true)) return -1
        val r = CompletionRank.rank(name, typed, fuzzy = true)
        return if (r < 0) 4 else r
    }

    private val WORDS = Regex("[\\s.:/]+")

    /**
     * The [symbols] in the order to list them, at most [limit] of them, leaving out those whose kind [kinds] refuses. What
     * was typed in [query] is split at spaces, dots and slashes: the last word is the name looked for and the words before it
     * name where it is (`User.save` for `save` in `User`), which only moves a symbol up and never takes one away. Then
     * come the better fit of the name, a symbol that is not deprecated, a type before a function before the rest, a symbol
     * in the file [here] being edited, the shorter name and at last the order of the project.
     */
    fun rank(
        symbols: List<WorkspaceSymbol>,
        query: String,
        here: String?,
        limit: Int,
        kinds: (Int) -> Boolean = { true },
    ): List<WorkspaceSymbol> {
        val words = query.trim().split(WORDS).filter { it.isNotEmpty() }
        val name = words.lastOrNull().orEmpty()
        val before = words.dropLast(1)
        class Scored(val s: WorkspaceSymbol, val fit: Int, val where: Int)
        val scored = ArrayList<Scored>()
        for (s in symbols) {
            if (!kinds(s.kind)) continue
            val place = Lsp.pathOf(s.uri) ?: s.uri
            val inside = before.all { w -> s.container?.contains(w, ignoreCase = true) == true || place.contains(w, ignoreCase = true) }
            scored.add(Scored(s, fit(s.name, name), if (inside) 0 else 1))
        }
        val order = compareBy<Scored>(
            { it.fit }, { it.where }, { it.s.deprecated }, { group(it.s.kind) },
            { it.s.uri != here }, { it.s.name.length }, { it.s.name.lowercase() }, { it.s.uri }, { it.s.line },
        )
        return scored.sortedWith(order).take(maxOf(0, limit)).map { it.s }
    }

    // ------------------------------------------------------------------ words in a list

    /**
     * One short line for why a server gave no symbols. A server that has not read the project yet (the TypeScript server,
     * asked before it has a project) answers with an error that is a page of a stack trace: only its first line is kept,
     * and that one is put in words.
     */
    fun explain(reason: String?): String {
        val first = reason.orEmpty().lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return "The server did not answer."
        if (reason!!.contains("No Project", ignoreCase = true)) return "The server has not loaded this project yet. Try again in a moment."
        return first.take(MAX_REASON)
    }

    private const val MAX_REASON = 120

    /** The path of [uri] from the project folder [workspace] on, or its last parts when it is outside it (or the folder is not known). */
    fun relativePath(uri: String, workspace: String?): String {
        val path = Lsp.pathOf(uri) ?: return uri
        val root = workspace?.trimEnd('/')
        if (!root.isNullOrEmpty() && path.startsWith("$root/")) return path.substring(root.length + 1)
        val parts = path.split('/').filter { it.isNotEmpty() }
        return if (parts.size <= 3) parts.joinToString("/") else "\u2026/" + parts.takeLast(3).joinToString("/")
    }

    /** The first line of a symbol in a list: its name and what it is. */
    fun title(s: WorkspaceSymbol): String = s.name + (kindName(s.kind)?.let { "  \u00B7  $it" } ?: "")

    /** The second line: what it is in, where its file is and the line, when that is known. */
    fun where(s: WorkspaceSymbol, workspace: String?): String {
        val file = relativePath(s.uri, workspace) + if (s.placed) ":${s.line + 1}" else ""
        return if (s.container.isNullOrBlank()) file else "${s.container}  \u00B7  $file"
    }

    /** The two lines of [title] and [where] as one label, which a list shows with the second line smaller. */
    fun label(s: WorkspaceSymbol, workspace: String?): String = title(s) + "\n" + where(s, workspace)
}
