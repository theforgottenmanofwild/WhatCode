package com.whatcode.lsp

/**
 * What particular servers need to be told before they do their work, each found by talking to the real server:
 * the CSS, HTML and JSON servers only format when asked for it at the start, the ESLint server checks nothing until
 * it is given its settings, and then only says what it found when it is asked, and the servers that can write types
 * and parameter names beside the code send none until their settings allow it. No Android here (unit tested).
 */
object ServerQuirks {

    private val FORMATTERS = setOf("css", "html", "json")

    /**
     * The TypeScript server's hints, found by asking the real server: with none of these set it answers a request for
     * hints with an empty list. Parameter names are written for literal arguments only (`connect("host", port)` gets one
     * for the text but not for `port`), which keeps a phone screen readable; a person who wants them all changes
     * `includeInlayParameterNameHints` to `all` in the server's initialization options.
     */
    private val TYPESCRIPT_PREFERENCES: Map<String, Any?> = mapOf(
        "includeInlayParameterNameHints" to "literals",
        "includeInlayParameterNameHintsWhenArgumentMatchesName" to false,
        "includeInlayFunctionParameterTypeHints" to true,
        "includeInlayVariableTypeHints" to true,
        "includeInlayVariableTypeHintsWhenTypeMatchesName" to false,
        "includeInlayPropertyDeclarationTypeHints" to true,
        "includeInlayFunctionLikeReturnTypeHints" to true,
        "includeInlayEnumMemberValueHints" to true,
    )

    /**
     * The TypeScript server's code lens, found by asking the real server: it sends none until it is told these, and it
     * is told by a `workspace/didChangeConfiguration` after it started (it never asks for them). References are shown
     * on classes, interfaces, methods and properties but not on every function, which would fill a phone screen.
     * (Declared before the maps that use it: an object's values are made in the order they are written.)
     */
    private val TYPESCRIPT_LENSES: Map<String, Any?> = mapOf(
        "implementationsCodeLens" to mapOf("enabled" to true),
        "referencesCodeLens" to mapOf("enabled" to true, "showOnAllFunctions" to false),
    )

    /** The same choices under the names the VS Code settings of `typescript` and `javascript` give them, for the servers that read those (VTSLS and the native TypeScript). */
    private val VSCODE_TYPESCRIPT_HINTS: Map<String, Any?> = mapOf(
        "inlayHints" to mapOf(
            "parameterNames" to mapOf("enabled" to "literals", "suppressWhenArgumentMatchesName" to true),
            "parameterTypes" to mapOf("enabled" to true),
            "variableTypes" to mapOf("enabled" to true, "suppressWhenTypeMatchesName" to true),
            "propertyDeclarationTypes" to mapOf("enabled" to true),
            "functionLikeReturnTypes" to mapOf("enabled" to true),
            "enumMemberValues" to mapOf("enabled" to true),
        ),
    ) + TYPESCRIPT_LENSES

    /**
     * The settings a server has to be sent after it started, because it reads them from the client's
     * `workspace/didChangeConfiguration` and not from its start options; null when it needs none.
     */
    fun pushedSettings(id: String): Any? = when (id) {
        "typescript" -> mapOf("typescript" to TYPESCRIPT_LENSES, "javascript" to TYPESCRIPT_LENSES)
        else -> null
    }

    /** gopls writes none until its `hints` are switched on. Composite literal names and types are left off: they fill a line. */
    private val GO_HINTS: Map<String, Any?> = mapOf(
        "hints" to mapOf(
            "assignVariableTypes" to true,
            "compositeLiteralFields" to false,
            "compositeLiteralTypes" to false,
            "constantValues" to true,
            "functionTypeParameters" to true,
            "parameterNames" to true,
            "rangeVariableTypes" to true,
        ),
    )

    /** The Lua server's `Lua.hint` settings. */
    private val LUA_HINTS: Map<String, Any?> = mapOf(
        "hint" to mapOf("enable" to true, "paramName" to "Literal", "paramType" to true, "setType" to false, "arrayIndex" to "Disable", "await" to true),
    )

    /** The Luau server's `luau-lsp.inlayHints` settings. */
    private val LUAU_HINTS: Map<String, Any?> = mapOf(
        "inlayHints" to mapOf("parameterNames" to "literals", "variableTypes" to false, "parameterTypes" to true, "functionReturnTypes" to false),
    )

    /**
     * The initialization options for server [id]: what it needs, with whatever the person typed ([user]) on top. An
     * object in both is joined, with the person's choice winning wherever both say something.
     */
    fun initOptions(id: String, user: Any?): Any? {
        val base: Map<String, Any?> = when {
            id in FORMATTERS -> mapOf("provideFormatter" to true)
            id == "typescript" -> mapOf("preferences" to TYPESCRIPT_PREFERENCES)
            id == "gopls" -> GO_HINTS
            else -> return user
        }
        return joined(base, user as? Map<*, *>)
    }

    /** [base] with [over] on top, joining the objects that both have. */
    private fun joined(base: Map<String, Any?>, over: Map<*, *>?): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>(base)
        over?.forEach { (k, v) ->
            val key = k.toString()
            val have = out[key]
            out[key] = if (have is Map<*, *> && v is Map<*, *>) {
                @Suppress("UNCHECKED_CAST")
                joined(have as Map<String, Any?>, v)
            } else {
                v
            }
        }
        return out
    }

    /**
     * The answer to one item of `workspace/configuration`, which names a [section] (or none). An empty object means
     * "your own defaults" (a null makes the CSS server drop its check altogether). ESLint wants the settings its editor
     * extension would send; the servers that read their hint settings from here get them for their section.
     */
    fun configuration(id: String, root: String, section: String? = null): Any? {
        when (id) {
            "eslint" -> return eslintSettings(root)
            "vtsls", "tsgo" -> if (section == "typescript" || section == "javascript") return VSCODE_TYPESCRIPT_HINTS
            "lua-ls" -> if (section == "Lua") return LUA_HINTS
            "luau-lsp" -> if (section == "luau-lsp") return LUAU_HINTS
        }
        return emptyMap<String, Any?>()
    }

    private fun eslintSettings(root: String): Map<String, Any?> = mapOf(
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

    /** True for a server that must be asked for the problems of a file after it was told about it. */
    fun pullsDiagnostics(id: String): Boolean = id == "eslint"
}
