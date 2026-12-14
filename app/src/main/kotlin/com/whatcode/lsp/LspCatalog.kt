package com.whatcode.lsp

import com.whatcode.settings.TerminalSettings

/** How a server's program gets onto the device: through a package manager, or as a file from a GitHub release. */
enum class InstallKind { APK, PKG, NPM, PIP, GITHUB_RELEASE }

/**
 * One way to install a server. [packages] are the names handed to the package manager (for a GitHub release, the
 * repository as `owner/name` and [asset] the file name with `{arch}` standing for the device architecture).
 * [verified] is false when the name or the build for this backend could not be confirmed by research: the app still
 * offers it, and says so.
 */
class InstallSource(
    val kind: InstallKind,
    val packages: List<String>,
    val asset: String = "",
    val verified: Boolean = true,
    val note: String = "",
)

/** A server the app knows how to install and launch, with the editor languages and project markers it serves. */
class ServerDef(
    val spec: ServerSpec,
    /** The program that must exist after an install; its presence is what "installed" means. */
    val binary: String,
    /** The command that starts the server speaking LSP over stdin and stdout. */
    val launch: List<String>,
    /** Install sources by backend, in the order they are tried. */
    val sources: Map<TerminalSettings.Backend, List<InstallSource>>,
    val description: String = "",
    /** Switched on for a new install of the app. */
    val defaultEnabled: Boolean = true,
    val preview: Boolean = false,
    /** Brought by a plugin: the app cannot install it, and it is local only (never started over SSH). */
    val external: Boolean = false,
) {
    val id: String get() = spec.id

    fun sourcesFor(backend: TerminalSettings.Backend): List<InstallSource> = sources[backend].orEmpty()
}

object LspCatalog {

    private val B = TerminalSettings.Backend.BUILTIN
    private val T = TerminalSettings.Backend.TERMUX

    private val WEB = setOf("JavaScript", "TypeScript")
    private val TS_MARKERS = listOf("tsconfig.json", "jsconfig.json", "package.json")
    private val VSCODE_PKG = InstallSource(InstallKind.NPM, listOf("vscode-langservers-extracted"))

    /**
     * TypeScript 7 is the native build and has no `lib/tsserver.js`, which the JavaScript servers below start, so they
     * answer `initialize` with "Could not find a valid TypeScript installation". They get TypeScript 6, the last
     * release that has it. A name with `@` and a range is a pin: [InstallScripts] never moves it to `latest`.
     */
    const val TYPESCRIPT_PIN = "typescript@6"

    private val builtIn: List<ServerDef> = listOf(
        ServerDef(
            ServerSpec("typescript", "TypeScript language server", WEB, TS_MARKERS, priority = 0, looseFiles = true),
            binary = "typescript-language-server", launch = listOf("typescript-language-server", "--stdio"),
            sources = mapOf(
                B to listOf(InstallSource(InstallKind.NPM, listOf("typescript-language-server", TYPESCRIPT_PIN))),
                T to listOf(InstallSource(InstallKind.NPM, listOf("typescript-language-server", TYPESCRIPT_PIN))),
            ),
            description = "JavaScript and TypeScript.",
        ),
        ServerDef(
            ServerSpec("vtsls", "VTSLS (TypeScript)", WEB, TS_MARKERS, priority = 1, looseFiles = true),
            binary = "vtsls", launch = listOf("vtsls", "--stdio"),
            sources = mapOf(
                B to listOf(InstallSource(InstallKind.NPM, listOf("@vtsls/language-server", TYPESCRIPT_PIN))),
                T to listOf(InstallSource(InstallKind.NPM, listOf("@vtsls/language-server", TYPESCRIPT_PIN))),
            ),
            description = "Another TypeScript server; use it instead of the one above, not with it.",
            defaultEnabled = false,
        ),
        ServerDef(
            ServerSpec("tsgo", "TypeScript 7 (native preview)", WEB, TS_MARKERS, priority = 1, looseFiles = true),
            binary = "tsgo", launch = listOf("tsgo", "--lsp", "--stdio"),
            sources = mapOf(
                B to listOf(InstallSource(InstallKind.NPM, listOf("@typescript/native-preview"), verified = false, note = "Needs a native build for this device; not confirmed for Linux on ARM.")),
                T to listOf(InstallSource(InstallKind.NPM, listOf("@typescript/native-preview"), verified = false, note = "Needs a native build for Android; not confirmed.")),
            ),
            description = "The new native TypeScript. A preview.", defaultEnabled = false, preview = true,
        ),
        ServerDef(
            ServerSpec("css", "CSS", setOf("CSS", "SCSS", "Less"), emptyList(), priority = 0),
            binary = "vscode-css-language-server", launch = listOf("vscode-css-language-server", "--stdio"),
            sources = mapOf(B to listOf(VSCODE_PKG), T to listOf(VSCODE_PKG)),
            description = "Part of the VS Code language servers.",
        ),
        ServerDef(
            ServerSpec("html", "HTML", setOf("HTML"), emptyList(), priority = 0),
            binary = "vscode-html-language-server", launch = listOf("vscode-html-language-server", "--stdio"),
            sources = mapOf(B to listOf(VSCODE_PKG), T to listOf(VSCODE_PKG)),
            description = "Part of the VS Code language servers.",
        ),
        ServerDef(
            ServerSpec("json", "JSON", setOf("JSON", "JSON with comments"), emptyList(), priority = 0),
            binary = "vscode-json-language-server", launch = listOf("vscode-json-language-server", "--stdio"),
            sources = mapOf(B to listOf(VSCODE_PKG), T to listOf(VSCODE_PKG)),
            description = "Part of the VS Code language servers.",
        ),
        ServerDef(
            ServerSpec("eslint", "ESLint", WEB, listOf(".eslintrc*", "eslint.config.*", "package.json"), priority = 5),
            binary = "vscode-eslint-language-server", launch = listOf("vscode-eslint-language-server", "--stdio"),
            sources = mapOf(B to listOf(VSCODE_PKG), T to listOf(VSCODE_PKG)),
            description = "Lint problems for JavaScript and TypeScript. Needs ESLint in the project.",
        ),
        ServerDef(
            ServerSpec("tailwind", "Tailwind CSS", setOf("HTML", "CSS", "JavaScript", "TypeScript"), listOf("tailwind.config.*", "postcss.config.*"), priority = 5),
            binary = "tailwindcss-language-server", launch = listOf("tailwindcss-language-server", "--stdio"),
            sources = mapOf(
                B to listOf(InstallSource(InstallKind.NPM, listOf("@tailwindcss/language-server"))),
                T to listOf(InstallSource(InstallKind.NPM, listOf("@tailwindcss/language-server"))),
            ),
            description = "Class name completion and colours for Tailwind projects.",
        ),
        ServerDef(
            ServerSpec("gopls", "gopls", setOf("Go", "Go module"), listOf("go.mod", "go.work"), priority = 0, looseFiles = true),
            binary = "gopls", launch = listOf("gopls"),
            sources = mapOf(
                B to listOf(InstallSource(InstallKind.APK, listOf("gopls"))),
                T to listOf(InstallSource(InstallKind.PKG, listOf("gopls"), verified = false, note = "Package name not confirmed for Termux.")),
            ),
            description = "Go. Needs the Go toolchain for most features.",
        ),
        ServerDef(
            ServerSpec("rust-analyzer", "rust-analyzer", setOf("Rust"), listOf("Cargo.toml"), priority = 0),
            binary = "rust-analyzer", launch = listOf("rust-analyzer"),
            sources = mapOf(
                B to listOf(InstallSource(InstallKind.APK, listOf("rust-analyzer"), verified = false, note = "Seen for ARM 64 on Alpine 3.22 and 3.23, not confirmed for 3.24.")),
                T to listOf(InstallSource(InstallKind.PKG, listOf("rust-analyzer"), verified = false, note = "Package name not confirmed for Termux.")),
            ),
            description = "Rust. Needs the Rust toolchain for most features.",
        ),
        ServerDef(
            ServerSpec("clangd", "clangd", setOf("C", "C++"), listOf("compile_commands.json", "compile_flags.txt", ".clangd"), priority = 0, looseFiles = true),
            binary = "clangd", launch = listOf("clangd", "--background-index=false"),
            sources = mapOf(
                B to listOf(InstallSource(InstallKind.APK, listOf("clang-extra-tools"), verified = false, note = "Package not confirmed for ARM 64 on Alpine 3.24.")),
                T to listOf(InstallSource(InstallKind.PKG, listOf("clang"), verified = false, note = "Comes with the clang package; not confirmed.")),
            ),
            description = "C and C++. Needs a compile_commands.json in the project.",
        ),
        ServerDef(
            ServerSpec("lua-ls", "Lua language server", setOf("Lua"), emptyList(), priority = 0),
            binary = "lua-language-server", launch = listOf("lua-language-server"),
            sources = mapOf(
                B to listOf(InstallSource(InstallKind.APK, listOf("lua-language-server"), verified = false, note = "Seen for x86_64 on Alpine 3.24; ARM 64 not confirmed.")),
                T to listOf(InstallSource(InstallKind.PKG, listOf("lua-language-server"), verified = false, note = "Package name not confirmed for Termux.")),
            ),
            description = "Lua.",
        ),
        ServerDef(
            ServerSpec("luau-lsp", "Luau language server", setOf("Luau"), listOf("*.project.json", ".luaurc", "default.project.json"), priority = 0, looseFiles = true),
            binary = "luau-lsp", launch = listOf("luau-lsp", "lsp"),
            sources = mapOf(
                B to listOf(InstallSource(InstallKind.GITHUB_RELEASE, listOf("JohnnyMorganz/luau-lsp"), asset = "luau-lsp-linux-{arch}.zip", verified = false, note = "Builds for Linux on ARM 64 not confirmed.")),
                T to listOf(InstallSource(InstallKind.GITHUB_RELEASE, listOf("JohnnyMorganz/luau-lsp"), asset = "luau-lsp-linux-{arch}.zip", verified = false, note = "No Android build known.")),
            ),
            description = "Luau (Roblox).",
        ),
        ServerDef(
            ServerSpec("pylsp", "Python (pylsp)", setOf("Python"), listOf("pyproject.toml", "setup.py", "setup.cfg", "requirements.txt"), priority = 0, looseFiles = true),
            binary = "pylsp", launch = listOf("pylsp"),
            sources = mapOf(
                B to listOf(InstallSource(InstallKind.PIP, listOf("python-lsp-server"))),
                T to listOf(InstallSource(InstallKind.PIP, listOf("python-lsp-server"))),
            ),
            description = "Python.",
        ),
        ServerDef(
            ServerSpec("ty", "ty (Python)", setOf("Python"), listOf("pyproject.toml", "ty.toml"), priority = 1, looseFiles = true),
            binary = "ty", launch = listOf("ty", "server"),
            sources = mapOf(
                B to listOf(InstallSource(InstallKind.PIP, listOf("ty"), verified = false, note = "Needs a build for Linux on ARM 64 with musl; not confirmed.")),
                T to listOf(InstallSource(InstallKind.PIP, listOf("ty"), verified = false, note = "Needs a build for Android; not confirmed.")),
            ),
            description = "A fast Python checker. A preview.", defaultEnabled = false, preview = true,
        ),
    )

    @Volatile
    private var fromPlugins: List<ServerDef> = emptyList()

    /** Every server: the ones of the app, then the ones plugins bring (see [setPluginServers]). */
    val all: List<ServerDef> get() = builtIn + fromPlugins

    /** The servers of plugins that may be started. One with the id of a server of the app is left out, so a plugin cannot replace one. */
    fun setPluginServers(list: List<ServerDef>) {
        fromPlugins = list.filter { d -> d.external && builtIn.none { it.id == d.id } }
    }

    /** The servers that can be started over SSH: a server of a plugin is local only. */
    val remote: List<ServerDef> get() = builtIn

    fun byId(id: String): ServerDef? = all.firstOrNull { it.id == id }

    /** The servers that serve [language], best first. */
    fun forLanguage(language: String): List<ServerDef> =
        all.filter { language in it.spec.languages }.sortedBy { it.spec.priority }

    /** Every server with a source that could not be confirmed, for [backend]: what the app reports as unverified. */
    fun unverified(backend: TerminalSettings.Backend): List<Pair<ServerDef, InstallSource>> =
        all.flatMap { d -> d.sourcesFor(backend).filter { !it.verified }.map { d to it } }
}
