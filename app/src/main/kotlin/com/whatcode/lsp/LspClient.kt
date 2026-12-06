package com.whatcode.lsp

import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap

/**
 * The part of the protocol the editor uses, on one [LspConnection]: the handshake, telling the server which files are
 * open and what is in them (always the whole text, which every server accepts), and the questions the editor asks
 * (suggestions, information, signatures, definitions, references, fixes, outline, formatting and renaming). No
 * Android here (unit tested).
 *
 * A server at an address may be on another machine, so no folder of this phone is offered to it as the project: files
 * are opened by name and text alone. A server the app starts itself is told its project folder in [initialize].
 */
class LspClient(private val connection: LspConnection) : Closeable {

    /** What the server said it can do. */
    class Capabilities(
        val completion: Boolean,
        val hover: Boolean,
        val definition: Boolean,
        val formatting: Boolean,
        val rename: Boolean,
        val triggers: Set<Char>,
        val serverName: String?,
        val codeAction: Boolean = false,
        /** The server fills in the changes of a code action when it is asked again for the one chosen. */
        val codeActionResolve: Boolean = false,
        val signatureHelp: Boolean = false,
        val signatureTriggers: Set<Char> = emptySet(),
        val signatureRetriggers: Set<Char> = emptySet(),
        val references: Boolean = false,
        val typeDefinition: Boolean = false,
        val implementation: Boolean = false,
        val documentSymbol: Boolean = false,
        val rangeFormatting: Boolean = false,
        val commands: Set<String> = emptySet(),
        /** The server fills in a suggestion's extra changes (an import line) when it is asked again for the one chosen. */
        val completionResolve: Boolean = false,
        /** The server can say where else in the file the name at a place is used. */
        val documentHighlight: Boolean = false,
        /** The server colours names by what they are: for the whole file, for what changed since the last answer, or for a stretch. */
        val semanticFull: Boolean = false,
        val semanticDelta: Boolean = false,
        val semanticRange: Boolean = false,
        /** What the numbers in the server's semantic tokens stand for; only a single server's answer can be read with it. */
        val semanticLegend: SemanticLegend? = null,
        /** The server can say what to write beside the code (types, parameter names), and fill in a hint's explanation when asked for the one tapped. */
        val inlayHint: Boolean = false,
        val inlayHintResolve: Boolean = false,
        /** The server has small lines of words to put by the code (`3 references`, `Run test`), and fills in a lens's words when asked for it. */
        val codeLens: Boolean = false,
        val codeLensResolve: Boolean = false,
        /** The server can list the symbols of the whole project that fit some letters, and fill in where one is when asked for the one chosen. */
        val workspaceSymbol: Boolean = false,
        val workspaceSymbolResolve: Boolean = false,
        /** The server can say what calls the function at a place and what it calls, and what the parents and the children of a type are. */
        val callHierarchy: Boolean = false,
        val typeHierarchy: Boolean = false,
        /** The server can say what the nested stretches of text around a place are (a word, an expression, a statement, a block), which is what "expand selection" grows through. */
        val selectionRange: Boolean = false,
        /** The server can say which blocks of lines can be folded. */
        val foldingRange: Boolean = false,
        /** The server finds links in the text (a path in an `import`, an address in a comment), and says where one leads when asked for the one tapped. */
        val documentLink: Boolean = false,
        val documentLinkResolve: Boolean = false,
    ) {
        /** True when the server can colour names by what they are, in any of the three ways. */
        val semanticTokens: Boolean get() = semanticFull || semanticRange
    }

    var capabilities: Capabilities = Capabilities(false, false, false, false, false, emptySet(), null)
        private set

    private val versions = HashMap<String, Int>()

    @Volatile var onDiagnostics: (String, List<Diagnostic>) -> Unit = { _, _ -> }

    /** Called (on the reading thread) when the server's long jobs, such as indexing, begin, move on or end. */
    @Volatile var onProgress: () -> Unit = {}

    /**
     * Called (on the reading thread) when the server says that what it answered for one kind of question is out of
     * date, as it does after it has read the project or a setting changed: `semanticTokens`, `inlayHint` or `codeLens`.
     */
    @Volatile var onRefresh: (String) -> Unit = {}

    /** For each open file, the id and the numbers of the last semantic tokens, so the server can be asked only for what changed. */
    private val semantic = HashMap<String, SemanticData>()

    /**
     * Called (on the reading thread) when the server asks for changes to files, as a fix may do while it runs. Returns
     * whether they were made. A client with no answer for it refuses.
     */
    @Volatile var onApplyEdit: (Map<String, List<RangeEdit>>) -> Boolean = { false }

    private class Job(var title: String, var message: String?, var percentage: Int?, val order: Long)

    private val jobs = ConcurrentHashMap<String, Job>()
    private var jobCounter = 0L

    init {
        connection.onNotification = { method, params ->
            when (method) {
                "textDocument/publishDiagnostics" -> Lsp.diagnostics(params)?.let { (uri, list) -> onDiagnostics(uri, list) }
                "\$/progress" -> progress(params)
            }
        }
        connection.onRequest = { method, params -> serverAsks(method, params) }
    }

    val alive: Boolean get() = connection.alive

    // ------------------------------------------------------------------ what the server asks of us

    @Suppress("UNCHECKED_CAST")
    private fun serverAsks(method: String, params: Any?): Any? = when (method) {
        "workspace/applyEdit" -> {
            val edit = (params as? Map<String, Any?>)?.get("edit")
            val changes = Lsp.workspaceEdit(edit)
            val applied = changes.isNotEmpty() && onApplyEdit(changes)
            mapOf("applied" to applied)
        }
        // The server says what it answered before is out of date: whoever shows it asks again.
        "workspace/semanticTokens/refresh" -> {
            synchronized(semantic) { semantic.clear() }
            onRefresh("semanticTokens")
            null
        }
        "workspace/inlayHint/refresh" -> {
            onRefresh("inlayHint")
            null
        }
        "workspace/codeLens/refresh" -> {
            onRefresh("codeLens")
            null
        }
        "workspace/foldingRange/refresh" -> {
            onRefresh("foldingRange")
            null
        }
        else -> null
    }

    @Suppress("UNCHECKED_CAST")
    private fun progress(params: Any?) {
        val p = params as? Map<String, Any?> ?: return
        val token = p["token"]?.toString() ?: return
        val value = p["value"] as? Map<String, Any?> ?: return
        when (value["kind"]) {
            "begin" -> synchronized(this) {
                jobs[token] = Job(value["title"] as? String ?: "", value["message"] as? String, (value["percentage"] as? Number)?.toInt(), ++jobCounter)
            }
            "report" -> jobs[token]?.let {
                (value["message"] as? String)?.let { m -> it.message = m }
                (value["percentage"] as? Number)?.let { n -> it.percentage = n.toInt() }
            }
            "end" -> jobs.remove(token)
            else -> return
        }
        onProgress()
    }

    /** What the server is busy with, such as `Indexing 40%`, or null when it is idle. The most recent job is the one told. */
    fun progressText(): String? {
        val job = jobs.values.maxByOrNull { it.order } ?: return null
        val words = listOfNotNull(job.title.takeIf { it.isNotBlank() }, job.message?.takeIf { it.isNotBlank() }).joinToString(": ")
        val percent = job.percentage?.let { "$it%" }
        return listOfNotNull(words.takeIf { it.isNotEmpty() } ?: "Working", percent).joinToString(" ").take(60)
    }

    // ------------------------------------------------------------------ the handshake

    @Suppress("UNCHECKED_CAST")
    fun initialize(timeoutMs: Long = 15_000, rootUri: String? = null, options: Any? = null): Capabilities {
        val params = mapOf(
            "processId" to null,
            "clientInfo" to mapOf("name" to "WhatCode"),
            "rootUri" to rootUri,
            "workspaceFolders" to rootUri?.let { listOf(mapOf("uri" to it, "name" to it.trimEnd('/').substringAfterLast('/'))) },
            "initializationOptions" to options,
            "capabilities" to mapOf(
                "general" to mapOf("positionEncodings" to listOf("utf-16")),
                "textDocument" to mapOf(
                    "synchronization" to mapOf("didSave" to true, "dynamicRegistration" to false),
                    "publishDiagnostics" to mapOf(
                        "relatedInformation" to true, "tagSupport" to mapOf("valueSet" to listOf(1, 2)),
                        "codeDescriptionSupport" to true, "dataSupport" to true,
                    ),
                    "completion" to mapOf(
                        "completionItem" to mapOf(
                            // The CSS, HTML and JSON servers offer no suggestions at all to a client without snippets.
                            "snippetSupport" to true, "documentationFormat" to listOf("markdown", "plaintext"),
                            "deprecatedSupport" to true, "tagSupport" to mapOf("valueSet" to listOf(1)), "labelDetailsSupport" to true,
                        ),
                    ),
                    "hover" to mapOf("contentFormat" to listOf("markdown", "plaintext")),
                    "signatureHelp" to mapOf(
                        "signatureInformation" to mapOf(
                            "documentationFormat" to listOf("markdown", "plaintext"),
                            "parameterInformation" to mapOf("labelOffsetSupport" to true),
                            "activeParameterSupport" to true,
                        ),
                        "contextSupport" to true,
                    ),
                    "definition" to mapOf("linkSupport" to true),
                    "typeDefinition" to mapOf("linkSupport" to true),
                    "implementation" to mapOf("linkSupport" to true),
                    "references" to emptyMap<String, Any?>(),
                    "documentSymbol" to mapOf("hierarchicalDocumentSymbolSupport" to true),
                    "documentHighlight" to emptyMap<String, Any?>(),
                    "codeAction" to mapOf(
                        "isPreferredSupport" to true, "disabledSupport" to true, "dataSupport" to true,
                        "resolveSupport" to mapOf("properties" to listOf("edit")),
                        "codeActionLiteralSupport" to mapOf(
                            "codeActionKind" to mapOf(
                                "valueSet" to listOf("quickfix", "refactor", "refactor.extract", "refactor.inline", "refactor.rewrite", "source", "source.organizeImports", "source.fixAll"),
                            ),
                        ),
                    ),
                    "formatting" to mapOf("dynamicRegistration" to false),
                    "rangeFormatting" to mapOf("dynamicRegistration" to false),
                    "rename" to mapOf("prepareSupport" to false),
                    // Without this a server sends no colours at all. Overlapping and multi-line tokens are not asked for:
                    // the editor colours one stretch of one line at a time.
                    "semanticTokens" to mapOf(
                        "requests" to mapOf("range" to true, "full" to mapOf("delta" to true)),
                        "tokenTypes" to SemanticTokens.TYPES,
                        "tokenModifiers" to SemanticTokens.MODIFIERS,
                        "formats" to listOf("relative"),
                        "overlappingTokenSupport" to false,
                        "multilineTokenSupport" to false,
                        "augmentsSyntaxTokens" to true,
                    ),
                    "codeLens" to mapOf("dynamicRegistration" to false),
                    "callHierarchy" to mapOf("dynamicRegistration" to false),
                    "typeHierarchy" to mapOf("dynamicRegistration" to false),
                    "selectionRange" to mapOf("dynamicRegistration" to false),
                    // A link may come without its target, and may have a few words of its own.
                    "documentLink" to mapOf("dynamicRegistration" to false, "tooltipSupport" to true),
                    // Whole lines are folded, not stretches inside a line, and no more than the limit are read.
                    "foldingRange" to mapOf(
                        "dynamicRegistration" to false,
                        "lineFoldingOnly" to true,
                        "rangeLimit" to FoldingRanges.MAX_READ,
                    ),
                    // The label may come in parts, which is how a parameter name leads to where it is declared.
                    "inlayHint" to mapOf(
                        "dynamicRegistration" to false,
                        "resolveSupport" to mapOf("properties" to listOf("tooltip", "textEdits", "label.tooltip", "label.location", "label.command")),
                    ),
                ),
                "workspace" to mapOf(
                    "configuration" to true, "workspaceFolders" to false, "applyEdit" to true,
                    "workspaceEdit" to mapOf("documentChanges" to true),
                    "executeCommand" to mapOf("dynamicRegistration" to false),
                    "semanticTokens" to mapOf("refreshSupport" to true),
                    "inlayHint" to mapOf("refreshSupport" to true),
                    "codeLens" to mapOf("refreshSupport" to true),
                    "foldingRange" to mapOf("refreshSupport" to true),
                    // Every kind of symbol is understood, the deprecated tag is shown, and a symbol may come without its place (asked for later).
                    "symbol" to mapOf(
                        "dynamicRegistration" to false,
                        "symbolKind" to mapOf("valueSet" to (1..26).toList()),
                        "tagSupport" to mapOf("valueSet" to listOf(1)),
                        "resolveSupport" to mapOf("properties" to listOf("location.range")),
                    ),
                ),
                "window" to mapOf("workDoneProgress" to true),
            ),
        )
        val result = connection.request("initialize", params, timeoutMs) as? Map<String, Any?>
        val caps = result?.get("capabilities") as? Map<String, Any?> ?: emptyMap()
        fun has(key: String): Boolean = caps[key].let { it != null && it != false }
        fun chars(of: Any?): Set<Char> = (of as? List<*>)?.mapNotNull { (it as? String)?.singleOrNull() }?.toSet() ?: emptySet()
        val signature = caps["signatureHelpProvider"] as? Map<String, Any?>
        val tokens = caps["semanticTokensProvider"] as? Map<String, Any?>
        val tokensLegend = tokens?.get("legend") as? Map<String, Any?>
        val tokensFull = tokens?.get("full")
        capabilities = Capabilities(
            completion = has("completionProvider"),
            hover = has("hoverProvider"),
            definition = has("definitionProvider"),
            formatting = has("documentFormattingProvider"),
            rename = has("renameProvider"),
            triggers = chars((caps["completionProvider"] as? Map<String, Any?>)?.get("triggerCharacters")),
            serverName = (result?.get("serverInfo") as? Map<String, Any?>)?.get("name") as? String,
            codeAction = has("codeActionProvider"),
            codeActionResolve = (caps["codeActionProvider"] as? Map<String, Any?>)?.get("resolveProvider") == true,
            signatureHelp = has("signatureHelpProvider"),
            signatureTriggers = chars(signature?.get("triggerCharacters")),
            signatureRetriggers = chars(signature?.get("retriggerCharacters")),
            references = has("referencesProvider"),
            typeDefinition = has("typeDefinitionProvider"),
            implementation = has("implementationProvider"),
            documentSymbol = has("documentSymbolProvider"),
            rangeFormatting = has("documentRangeFormattingProvider"),
            commands = ((caps["executeCommandProvider"] as? Map<String, Any?>)?.get("commands") as? List<*>)?.filterIsInstance<String>()?.toSet() ?: emptySet(),
            completionResolve = (caps["completionProvider"] as? Map<String, Any?>)?.get("resolveProvider") == true,
            documentHighlight = has("documentHighlightProvider"),
            semanticFull = tokens != null && tokensFull != null && tokensFull != false,
            semanticDelta = (tokensFull as? Map<*, *>)?.get("delta") == true,
            semanticRange = tokens != null && tokens["range"].let { it != null && it != false },
            semanticLegend = tokens?.let {
                SemanticLegend(
                    (tokensLegend?.get("tokenTypes") as? List<*>)?.filterIsInstance<String>().orEmpty(),
                    (tokensLegend?.get("tokenModifiers") as? List<*>)?.filterIsInstance<String>().orEmpty(),
                )
            },
            inlayHint = has("inlayHintProvider"),
            inlayHintResolve = (caps["inlayHintProvider"] as? Map<String, Any?>)?.get("resolveProvider") == true,
            codeLens = has("codeLensProvider"),
            codeLensResolve = (caps["codeLensProvider"] as? Map<String, Any?>)?.get("resolveProvider") == true,
            workspaceSymbol = has("workspaceSymbolProvider"),
            workspaceSymbolResolve = (caps["workspaceSymbolProvider"] as? Map<String, Any?>)?.get("resolveProvider") == true,
            callHierarchy = has("callHierarchyProvider"),
            typeHierarchy = has("typeHierarchyProvider"),
            selectionRange = has("selectionRangeProvider"),
            foldingRange = has("foldingRangeProvider"),
            documentLink = has("documentLinkProvider"),
            documentLinkResolve = (caps["documentLinkProvider"] as? Map<String, Any?>)?.get("resolveProvider") == true,
        )
        connection.notify("initialized", emptyMap<String, Any?>())
        return capabilities
    }

    // ------------------------------------------------------------------ keeping the server told

    fun open(uri: String, languageId: String, text: String) {
        val v = synchronized(versions) { ((versions[uri] ?: 0) + 1).also { versions[uri] = it } }
        connection.notify(
            "textDocument/didOpen",
            mapOf("textDocument" to mapOf("uri" to uri, "languageId" to languageId, "version" to v, "text" to text)),
        )
    }

    fun change(uri: String, text: String) {
        val v = synchronized(versions) { ((versions[uri] ?: 0) + 1).also { versions[uri] = it } }
        connection.notify(
            "textDocument/didChange",
            mapOf("textDocument" to mapOf("uri" to uri, "version" to v), "contentChanges" to listOf(mapOf("text" to text))),
        )
    }

    fun save(uri: String, text: String) {
        connection.notify("textDocument/didSave", mapOf("textDocument" to mapOf("uri" to uri), "text" to text))
    }

    fun close(uri: String) {
        synchronized(versions) { versions.remove(uri) }
        synchronized(semantic) { semantic.remove(uri) }
        connection.notify("textDocument/didClose", mapOf("textDocument" to mapOf("uri" to uri)))
    }

    // ------------------------------------------------------------------ asking

    private fun at(uri: String, line: Int, character: Int) =
        mapOf("textDocument" to mapOf("uri" to uri), "position" to mapOf("line" to line, "character" to character))

    private fun range(startLine: Int, startChar: Int, endLine: Int, endChar: Int) = mapOf(
        "start" to mapOf("line" to startLine, "character" to startChar),
        "end" to mapOf("line" to endLine, "character" to endChar),
    )

    fun completion(uri: String, line: Int, character: Int, triggerCharacter: Char? = null): List<CompletionEntry> {
        val params = at(uri, line, character).toMutableMap<String, Any?>()
        params["context"] = if (triggerCharacter != null) mapOf("triggerKind" to 2, "triggerCharacter" to triggerCharacter.toString()) else mapOf("triggerKind" to 1)
        val entries = Lsp.completions(connection.request("textDocument/completion", params))
        for (e in entries) e.owner = this
        return entries
    }

    /**
     * The changes elsewhere in the file that [entry] asks for, such as the line of an import. Some servers send them
     * with the suggestion, others only when they are asked again for the one chosen.
     */
    fun completionExtras(entry: CompletionEntry): List<RangeEdit> {
        if (entry.additional.isNotEmpty()) return entry.additional
        val raw = entry.raw ?: return emptyList()
        if (!capabilities.completionResolve) return emptyList()
        val answer = connection.request("completionItem/resolve", raw, 5_000)
        return Lsp.completions(listOf(answer)).firstOrNull()?.additional.orEmpty()
    }

    /** The words about the name at the place, as plain text with the code blocks taken out of the Markdown. */
    fun hover(uri: String, line: Int, character: Int): String? = Lsp.hover(connection.request("textDocument/hover", at(uri, line, character)))

    /** The words about the name at the place as the server wrote them, in Markdown. */
    fun hoverMarkdown(uri: String, line: Int, character: Int): String? = Lsp.hoverMarkdown(connection.request("textDocument/hover", at(uri, line, character)))

    /** The ways to call the function the cursor is in, or null when it is in no call. */
    fun signatureHelp(uri: String, line: Int, character: Int, triggerCharacter: Char? = null, retrigger: Boolean = false): SignatureHelp? {
        val params = at(uri, line, character).toMutableMap<String, Any?>()
        val context = mutableMapOf<String, Any?>(
            "triggerKind" to if (triggerCharacter != null) 2 else 1,
            "isRetrigger" to retrigger,
        )
        if (triggerCharacter != null) context["triggerCharacter"] = triggerCharacter.toString()
        params["context"] = context
        return Lsp.signatureHelp(connection.request("textDocument/signatureHelp", params))
    }

    /** The places in the file where the name at the place is used. */
    fun documentHighlights(uri: String, line: Int, character: Int): List<TextSpan> =
        Lsp.highlights(connection.request("textDocument/documentHighlight", at(uri, line, character), 5_000))

    /**
     * What each name in [uri] is (a class, a parameter, a constant), as the server's numbers, or null when the server has
     * nothing for the file. When the last answer is known and the server can tell what changed since, only that is asked
     * for and the list is made up from it; when that fails, all of it is asked for.
     */
    fun semanticTokens(uri: String): SemanticResult? {
        val caps = capabilities
        val legend = caps.semanticLegend ?: return null
        if (!caps.semanticFull) return null
        val file = mapOf("uri" to uri)
        val known = synchronized(semantic) { semantic[uri] }
        val since = known?.resultId
        if (known != null && since != null && caps.semanticDelta) {
            val delta = try {
                Lsp.semanticDelta(connection.request("textDocument/semanticTokens/full/delta", mapOf("textDocument" to file, "previousResultId" to since), 30_000))
            } catch (_: LspException) {
                null // the server forgot that answer, or the connection is gone (the full request below then says so)
            }
            val data = delta?.let { it.full ?: SemanticTokens.applyEdits(known.data, it.edits) }
            if (delta != null && data != null) {
                synchronized(semantic) { semantic[uri] = SemanticData(delta.resultId, data) }
                return SemanticResult(data, legend)
            }
        }
        val answer = Lsp.semanticData(connection.request("textDocument/semanticTokens/full", mapOf("textDocument" to file), 30_000))
        synchronized(semantic) { if (answer == null) semantic.remove(uri) else semantic[uri] = answer }
        return answer?.let { SemanticResult(it.data, legend) }
    }

    /** The same for the stretch from ([startLine], [startChar]) to ([endLine], [endChar]) only, for a file too long to ask about whole. Not remembered. */
    fun semanticTokensRange(uri: String, startLine: Int, startChar: Int, endLine: Int, endChar: Int): SemanticResult? {
        val caps = capabilities
        val legend = caps.semanticLegend ?: return null
        if (!caps.semanticRange) return null
        val params = mapOf("textDocument" to mapOf("uri" to uri), "range" to range(startLine, startChar, endLine, endChar))
        return Lsp.semanticData(connection.request("textDocument/semanticTokens/range", params, 30_000))?.let { SemanticResult(it.data, legend) }
    }

    /**
     * The hints (types, parameter names) the server has for the stretch from ([startLine], [startChar]) to ([endLine],
     * [endChar]) of [uri]. Empty when the server cannot give hints or has none; a server that refuses or is too slow throws.
     */
    fun inlayHints(uri: String, startLine: Int, startChar: Int, endLine: Int, endChar: Int): List<InlayHint> {
        if (!capabilities.inlayHint) return emptyList()
        val params = mapOf("textDocument" to mapOf("uri" to uri), "range" to range(startLine, startChar, endLine, endChar))
        val hints = Lsp.inlayHints(connection.request("textDocument/inlayHint", params, 15_000))
        for (h in hints) h.owner = this
        return hints
    }

    /** Asks the server to fill in the explanation, the place it leads to and the changes of [hint], when it can; otherwise [hint] itself. */
    fun resolveInlayHint(hint: InlayHint): InlayHint {
        val raw = hint.raw
        if (raw == null || !capabilities.inlayHintResolve) return hint
        val resolved = Lsp.inlayHints(listOf(connection.request("inlayHint/resolve", raw, 5_000))).firstOrNull() ?: return hint
        resolved.owner = this
        return resolved
    }

    /**
     * The lenses the server has for [uri]; those it did not fill in are asked for again with [resolveCodeLens]. Empty
     * when the server has none; a server that refuses or is too slow throws.
     */
    fun codeLenses(uri: String): List<CodeLens> {
        if (!capabilities.codeLens) return emptyList()
        val lenses = Lsp.codeLenses(connection.request("textDocument/codeLens", mapOf("textDocument" to mapOf("uri" to uri)), 15_000))
        for (l in lenses) l.owner = this
        return lenses
    }

    /** Asks the server to fill in the words and the command of [lens], when it has none and the server can; otherwise [lens] itself. */
    fun resolveCodeLens(lens: CodeLens): CodeLens {
        val raw = lens.raw
        if (raw == null || lens.command != null && !lens.stale || !capabilities.codeLensResolve) return lens
        val resolved = Lsp.codeLenses(listOf(connection.request("codeLens/resolve", raw, 10_000))).firstOrNull() ?: return lens
        resolved.owner = this
        return resolved
    }

    /**
     * The symbols of the whole project whose names fit [query], as the server matches them (the editor puts the answers of
     * all servers in order, see [WorkspaceSymbols.rank]). Empty when the server cannot do it; a server that refuses or is
     * too slow throws.
     */
    fun workspaceSymbols(query: String): List<WorkspaceSymbol> {
        if (!capabilities.workspaceSymbol) return emptyList()
        val symbols = Lsp.workspaceSymbols(connection.request("workspace/symbol", mapOf("query" to query), 15_000))
        for (s in symbols) s.owner = this
        return symbols
    }

    /** Asks the server to say where [symbol] is, when it sent only the file and the server can; otherwise [symbol] itself. */
    fun resolveWorkspaceSymbol(symbol: WorkspaceSymbol): WorkspaceSymbol {
        val raw = symbol.raw
        if (symbol.placed || raw == null || !capabilities.workspaceSymbolResolve) return symbol
        val resolved = Lsp.workspaceSymbols(listOf(connection.request("workspaceSymbol/resolve", raw, 10_000))).firstOrNull() ?: return symbol
        resolved.owner = this
        return resolved
    }

    /**
     * What the cursor is on, as the starting point of a call hierarchy: usually one function, several when the server cannot
     * tell which is meant, none when the cursor is not on one. Empty when the server cannot do it; a server that refuses or
     * is too slow throws.
     */
    fun prepareCallHierarchy(uri: String, line: Int, character: Int): List<HierarchyItem> {
        if (!capabilities.callHierarchy) return emptyList()
        val items = Lsp.hierarchyItems(connection.request("textDocument/prepareCallHierarchy", at(uri, line, character), 15_000))
        for (i in items) i.owner = this
        return items
    }

    /** The same for the starting point of a type hierarchy (a class, an interface). */
    fun prepareTypeHierarchy(uri: String, line: Int, character: Int): List<HierarchyItem> {
        if (!capabilities.typeHierarchy) return emptyList()
        val items = Lsp.hierarchyItems(connection.request("textDocument/prepareTypeHierarchy", at(uri, line, character), 15_000))
        for (i in items) i.owner = this
        return items
    }

    /**
     * What calls [item] ([incoming]) or what it calls. The entry is handed back to the server as it was sent. A server that
     * refuses or is too slow throws; an entry that did not come from a server has no answer.
     */
    fun calls(item: HierarchyItem, incoming: Boolean): List<HierarchyEdge> {
        val raw = item.raw ?: return emptyList()
        val method = if (incoming) "callHierarchy/incomingCalls" else "callHierarchy/outgoingCalls"
        val edges = Lsp.callEdges(connection.request(method, mapOf("item" to raw), 30_000), incoming)
        for (e in edges) e.item.owner = this
        return edges
    }

    /** The parents ([supertypes]) or the children of the type [item]. */
    fun types(item: HierarchyItem, supertypes: Boolean): List<HierarchyEdge> {
        val raw = item.raw ?: return emptyList()
        val method = if (supertypes) "typeHierarchy/supertypes" else "typeHierarchy/subtypes"
        val items = Lsp.hierarchyItems(connection.request(method, mapOf("item" to raw), 30_000))
        for (i in items) i.owner = this
        return items.map { HierarchyEdge(it) }
    }

    /**
     * The stretches of text around a place, the smallest first, each inside the next. Empty when the server cannot do it
     * or has nothing for the place; a server that refuses or is too slow throws.
     */
    fun selectionRanges(uri: String, line: Int, character: Int): List<TextSpan> {
        if (!capabilities.selectionRange) return emptyList()
        val params = mapOf("textDocument" to mapOf("uri" to uri), "positions" to listOf(mapOf("line" to line, "character" to character)))
        return Lsp.selectionChain(connection.request("textDocument/selectionRange", params, 5_000))
    }

    /**
     * The blocks of lines of a file that can be folded. Empty when the server cannot do it or has none for the file; a
     * server that refuses or is too slow throws.
     */
    fun foldingRanges(uri: String): List<FoldSpan> {
        if (!capabilities.foldingRange) return emptyList()
        return Lsp.foldingSpans(connection.request("textDocument/foldingRange", mapOf("textDocument" to mapOf("uri" to uri)), 10_000))
    }

    /**
     * The links the server finds in [uri]; one that has no target is asked for again with [resolveDocumentLink]. Empty
     * when the server cannot do it or has none; a server that refuses or is too slow throws.
     */
    fun documentLinks(uri: String): List<DocLink> {
        if (!capabilities.documentLink) return emptyList()
        val links = Lsp.documentLinks(connection.request("textDocument/documentLink", mapOf("textDocument" to mapOf("uri" to uri)), 10_000))
        for (l in links) l.owner = this
        return links
    }

    /** Asks the server where [link] leads, when it has no target and the server can say; otherwise [link] itself. */
    fun resolveDocumentLink(link: DocLink): DocLink {
        val raw = link.raw
        if (raw == null || link.target != null || !capabilities.documentLinkResolve) return link
        val resolved = Lsp.documentLinks(listOf(connection.request("documentLink/resolve", raw, 5_000))).firstOrNull() ?: return link
        resolved.owner = this
        return resolved
    }

    /** Tells the server settings it reads from the client (see [ServerQuirks.pushedSettings]); it does not answer. */
    fun changeConfiguration(settings: Any?) {
        connection.notify("workspace/didChangeConfiguration", mapOf("settings" to settings))
    }

    /** Asks for the problems of [uri], for a server that does not send them by itself; null when nothing changed. */
    fun pullDiagnostics(uri: String): List<Diagnostic>? =
        Lsp.diagnosticReport(uri, connection.request("textDocument/diagnostic", mapOf("textDocument" to mapOf("uri" to uri)), 30_000))

    fun definition(uri: String, line: Int, character: Int): List<Location> =
        Lsp.locations(connection.request("textDocument/definition", at(uri, line, character)))

    fun typeDefinition(uri: String, line: Int, character: Int): List<Location> =
        Lsp.locations(connection.request("textDocument/typeDefinition", at(uri, line, character)))

    fun implementation(uri: String, line: Int, character: Int): List<Location> =
        Lsp.locations(connection.request("textDocument/implementation", at(uri, line, character)))

    fun references(uri: String, line: Int, character: Int, includeDeclaration: Boolean = true): List<Location> {
        val params = at(uri, line, character).toMutableMap<String, Any?>()
        params["context"] = mapOf("includeDeclaration" to includeDeclaration)
        return Lsp.locations(connection.request("textDocument/references", params, 30_000))
    }

    fun documentSymbols(uri: String): List<DocSymbol> =
        Lsp.documentSymbols(connection.request("textDocument/documentSymbol", mapOf("textDocument" to mapOf("uri" to uri)), 15_000), uri)

    /**
     * The outline of a file with the stretch of each entry, for breadcrumbs. Empty when the server cannot give an outline
     * or has none for the file; a server that refuses or is too slow throws.
     */
    fun scopeSymbols(uri: String): List<ScopeSymbol> {
        if (!capabilities.documentSymbol) return emptyList()
        return Lsp.scopeSymbols(connection.request("textDocument/documentSymbol", mapOf("textDocument" to mapOf("uri" to uri)), 10_000), uri)
    }

    /**
     * What the server offers to do about the stretch from ([startLine], [startChar]) to ([endLine], [endChar]). The
     * [problems] there are handed over as the server sent them. [only] limits the kinds, such as `quickfix`.
     */
    fun codeActions(
        uri: String, startLine: Int, startChar: Int, endLine: Int, endChar: Int,
        problems: List<Diagnostic>, only: List<String>? = null,
    ): List<CodeAction> {
        val context = mutableMapOf<String, Any?>("diagnostics" to problems.map { sent(it) }, "triggerKind" to 1)
        if (only != null) context["only"] = only
        val params = mapOf(
            "textDocument" to mapOf("uri" to uri),
            "range" to range(startLine, startChar, endLine, endChar),
            "context" to context,
        )
        val actions = Lsp.codeActions(connection.request("textDocument/codeAction", params, 15_000))
        for (a in actions) a.owner = this
        return actions
    }

    /** A problem as it goes back to the server: the object it sent, or one made from what is known of it. */
    private fun sent(d: Diagnostic): Map<String, Any?> = d.raw ?: buildMap {
        put("range", range(d.startLine, d.startChar, d.endLine, d.endChar))
        put("severity", d.severity)
        put("message", d.message)
        d.source?.let { put("source", it) }
        d.code?.let { put("code", it) }
    }

    /** Asks the server to fill in the changes of [action], when it has none and the server can; otherwise [action] itself. */
    fun resolveAction(action: CodeAction): CodeAction {
        val raw = action.raw
        if (action.edit != null || action.command != null || raw == null || !capabilities.codeActionResolve) return action
        val resolved = Lsp.codeActions(listOf(connection.request("codeAction/resolve", raw, 15_000))).firstOrNull() ?: return action
        resolved.owner = this
        return resolved
    }

    /** Runs a server command (the server may ask for changes to files while it does, see [onApplyEdit]). */
    fun executeCommand(command: LspCommand) {
        connection.request("workspace/executeCommand", mapOf("command" to command.command, "arguments" to command.arguments), 30_000)
    }

    fun formatting(uri: String, tabSize: Int, insertSpaces: Boolean): List<RangeEdit> = Lsp.edits(
        connection.request(
            "textDocument/formatting",
            mapOf("textDocument" to mapOf("uri" to uri), "options" to mapOf("tabSize" to tabSize, "insertSpaces" to insertSpaces)),
            30_000,
        ),
    )

    fun rangeFormatting(
        uri: String, startLine: Int, startChar: Int, endLine: Int, endChar: Int, tabSize: Int, insertSpaces: Boolean,
    ): List<RangeEdit> = Lsp.edits(
        connection.request(
            "textDocument/rangeFormatting",
            mapOf(
                "textDocument" to mapOf("uri" to uri), "range" to range(startLine, startChar, endLine, endChar),
                "options" to mapOf("tabSize" to tabSize, "insertSpaces" to insertSpaces),
            ),
            30_000,
        ),
    )

    fun rename(uri: String, line: Int, character: Int, newName: String): Map<String, List<RangeEdit>> {
        val params = at(uri, line, character).toMutableMap<String, Any?>()
        params["newName"] = newName
        return Lsp.workspaceEdit(connection.request("textDocument/rename", params, 30_000))
    }

    /** Says goodbye and closes the connection. Does not wait long: a server that does not answer is closed anyway. */
    override fun close() {
        try {
            connection.request("shutdown", null, 1_500)
            connection.notify("exit", null)
        } catch (_: Exception) {
            // closed below
        }
        connection.close()
    }
}
