package com.whatcode.lsp

import java.io.Closeable

/**
 * The part of the protocol the editor uses, on one [LspConnection]: the handshake, telling the server which files are
 * open and what is in them (always the whole text, which every server accepts), and the five questions the editor
 * asks (suggestions, information, definition, formatting and renaming). No Android here (unit tested).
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
    )

    var capabilities: Capabilities = Capabilities(false, false, false, false, false, emptySet(), null)
        private set

    private val versions = HashMap<String, Int>()

    @Volatile var onDiagnostics: (String, List<Diagnostic>) -> Unit = { _, _ -> }

    init {
        connection.onNotification = { method, params ->
            if (method == "textDocument/publishDiagnostics") Lsp.diagnostics(params)?.let { (uri, list) -> onDiagnostics(uri, list) }
        }
    }

    val alive: Boolean get() = connection.alive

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
                    "publishDiagnostics" to mapOf("relatedInformation" to false),
                    "completion" to mapOf(
                        "completionItem" to mapOf("snippetSupport" to false, "documentationFormat" to listOf("plaintext")),
                    ),
                    "hover" to mapOf("contentFormat" to listOf("plaintext", "markdown")),
                    "definition" to mapOf("linkSupport" to true),
                    "formatting" to mapOf("dynamicRegistration" to false),
                    "rename" to mapOf("prepareSupport" to false),
                ),
                "workspace" to mapOf("configuration" to true, "workspaceFolders" to false),
            ),
        )
        val result = connection.request("initialize", params, timeoutMs) as? Map<String, Any?>
        val caps = result?.get("capabilities") as? Map<String, Any?> ?: emptyMap()
        fun has(key: String): Boolean = caps[key].let { it != null && it != false }
        val triggers = ((caps["completionProvider"] as? Map<String, Any?>)?.get("triggerCharacters") as? List<*>)
            ?.mapNotNull { (it as? String)?.singleOrNull() }?.toSet() ?: emptySet()
        capabilities = Capabilities(
            completion = has("completionProvider"),
            hover = has("hoverProvider"),
            definition = has("definitionProvider"),
            formatting = has("documentFormattingProvider"),
            rename = has("renameProvider"),
            triggers = triggers,
            serverName = (result?.get("serverInfo") as? Map<String, Any?>)?.get("name") as? String,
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
        connection.notify("textDocument/didClose", mapOf("textDocument" to mapOf("uri" to uri)))
    }

    // ------------------------------------------------------------------ asking

    private fun at(uri: String, line: Int, character: Int) =
        mapOf("textDocument" to mapOf("uri" to uri), "position" to mapOf("line" to line, "character" to character))

    fun completion(uri: String, line: Int, character: Int, triggerCharacter: Char? = null): List<CompletionEntry> {
        val params = at(uri, line, character).toMutableMap<String, Any?>()
        params["context"] = if (triggerCharacter != null) mapOf("triggerKind" to 2, "triggerCharacter" to triggerCharacter.toString()) else mapOf("triggerKind" to 1)
        return Lsp.completions(connection.request("textDocument/completion", params))
    }

    fun hover(uri: String, line: Int, character: Int): String? = Lsp.hover(connection.request("textDocument/hover", at(uri, line, character)))

    fun definition(uri: String, line: Int, character: Int): List<Location> =
        Lsp.locations(connection.request("textDocument/definition", at(uri, line, character)))

    fun formatting(uri: String, tabSize: Int, insertSpaces: Boolean): List<RangeEdit> = Lsp.edits(
        connection.request(
            "textDocument/formatting",
            mapOf("textDocument" to mapOf("uri" to uri), "options" to mapOf("tabSize" to tabSize, "insertSpaces" to insertSpaces)),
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
