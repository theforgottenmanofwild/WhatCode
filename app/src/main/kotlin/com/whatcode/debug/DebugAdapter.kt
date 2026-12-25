package com.whatcode.debug

import com.whatcode.settings.Tweaks

/**
 * The debuggers that can be used: what each one debugs, and the shell scripts that check for it, install it and run it
 * in Termux or the built-in Linux. Nothing of them is part of the app: they are downloaded when the person taps
 * Install. No Android here (unit tested).
 */
enum class DebugAdapter(val label: String, val download: String, val extensions: Set<String>) {
    PYTHON("Python debugger", "debugpy (MIT licence, 5.4 MB)", setOf("py", "pyw")),
    NODE("Node.js debugger", "js-debug (MIT licence, 1.3 MB)", setOf("js", "mjs", "cjs"));

    /** What this debugger calls the exceptions to stop on, for a choice of [Tweaks.DEBUG_BREAK]. */
    fun exceptionFilters(choice: Int): List<String> = when (choice) {
        Tweaks.BREAK_NONE -> emptyList()
        Tweaks.BREAK_ALL -> if (this == PYTHON) listOf("raised", "uncaught") else listOf("all", "uncaught")
        else -> listOf("uncaught")
    }

    /** Ends with code 0 when the debugger can be run. */
    fun checkScript(): String = when (this) {
        PYTHON -> "python3 -c 'import debugpy'"
        NODE -> "command -v node >/dev/null && test -f \"$SERVER\""
    }

    /** Installs the debugger, and what it needs, at the version this app was tried with. */
    fun installScript(termux: Boolean): String {
        fun need(program: String, pkg: String, apk: String) =
            "command -v $program >/dev/null 2>&1 || " + (if (termux) "pkg install -y $pkg" else "apk add --no-progress --no-cache $apk")
        return when (this) {
            PYTHON -> listOf(
                "set -e",
                need("python3", "python", "python3"),
                need("pip", "python-pip", "py3-pip"),
                "pip install --no-input --progress-bar off --break-system-packages debugpy==1.8.22",
            )
            NODE -> listOf(
                "set -e",
                need("node", "nodejs", "nodejs"),
                need("curl", "curl", "curl"),
                "mkdir -p \"$FOLDER\"",
                "cd \"$FOLDER\"",
                "curl -fsSL -o js-debug.tar.gz $JS_URL",
                "echo '$JS_SHA256  js-debug.tar.gz' | sha256sum -c -",
                "rm -rf js-debug",
                "tar xzf js-debug.tar.gz",
                "rm js-debug.tar.gz",
            )
        }.joinToString("\n")
    }

    /** Removes the debugger. The program it runs on stays, as other things may use it. */
    fun removeScript(): String = when (this) {
        PYTHON -> "pip uninstall -y --break-system-packages debugpy"
        NODE -> "rm -rf \"$FOLDER/js-debug\""
    }

    /** Runs the adapter. Python's talks over its pipes; Node's says which port of this phone it listens on. */
    fun runScript(): String = when (this) {
        PYTHON -> "exec python3 -m debugpy.adapter"
        NODE -> "exec node \"$SERVER\" 0 127.0.0.1"
    }

    fun launch(program: String, folder: String): Map<String, Any?> {
        val common = mapOf("name" to "Debug", "program" to program, "cwd" to folder, "console" to "internalConsole")
        return when (this) {
            PYTHON -> common + mapOf("redirectOutput" to true, "justMyCode" to true)
            NODE -> common + mapOf("type" to "pwa-node", "request" to "launch")
        }
    }

    companion object {
        private const val FOLDER = "\$HOME/.whatcode/debug"
        private const val SERVER = "$FOLDER/js-debug/src/dapDebugServer.js"
        private const val JS_URL = "https://github.com/microsoft/vscode-js-debug/releases/download/v1.151.0/js-debug-dap-v1.151.0.tar.gz"
        private const val JS_SHA256 = "e106f4b93e28240a6d02587709c9b243b866f0fa4a2db3fc44d6e7f69bef27d4"

        fun forFile(path: String): DebugAdapter? {
            val ext = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()
            return values().firstOrNull { ext in it.extensions }
        }

        /** The port in the line Node's adapter prints when it is ready, or null for another line. */
        fun port(line: String): Int? =
            if (line.startsWith("Debug server listening at ")) line.trim().substringAfterLast(':').toIntOrNull() else null
    }
}
