package com.whatcode.lsp

/**
 * What particular servers need to be told before they do their work, each found by talking to the real server:
 * the CSS, HTML and JSON servers only format when asked for it at the start, and the ESLint server checks nothing until
 * it is given its settings, and then only says what it found when it is asked. No Android here (unit tested).
 */
object ServerQuirks {

    private val FORMATTERS = setOf("css", "html", "json")

    /** The initialization options for server [id]: what it needs, with whatever the person typed ([user]) on top. */
    fun initOptions(id: String, user: Any?): Any? {
        if (id !in FORMATTERS) return user
        val out = LinkedHashMap<String, Any?>()
        out["provideFormatter"] = true
        (user as? Map<*, *>)?.forEach { (k, v) -> out[k.toString()] = v }
        return out
    }

    /**
     * The answer to one item of `workspace/configuration`. An empty object means "your own defaults" (a null makes the
     * CSS server drop its check altogether). ESLint wants the settings its editor extension would send.
     */
    fun configuration(id: String, root: String): Any? {
        if (id != "eslint") return emptyMap<String, Any?>()
        return mapOf(
            "validate" to "on",
            "run" to "onType",
            "quiet" to false,
            "onIgnoredFiles" to "off",
            "rulesCustomizations" to emptyList<Any?>(),
            "format" to false,
            "useESLintClass" to false,
            "experimental" to emptyMap<String, Any?>(),
            "problems" to emptyMap<String, Any?>(),
            "workingDirectory" to mapOf("mode" to "location"),
            "workspaceFolder" to mapOf("uri" to Lsp.fileUri(root), "name" to root.trimEnd('/').substringAfterLast('/')),
            "nodePath" to null,
            "options" to emptyMap<String, Any?>(),
            "codeActionOnSave" to mapOf("enable" to false, "mode" to "all"),
            "codeAction" to mapOf(
                "disableRuleComment" to mapOf("enable" to true, "location" to "separateLine"),
                "showDocumentation" to mapOf("enable" to true),
            ),
        )
    }

    /** True for a server that must be asked for the problems of a file after it was told about it. */
    fun pullsDiagnostics(id: String): Boolean = id == "eslint"
}
