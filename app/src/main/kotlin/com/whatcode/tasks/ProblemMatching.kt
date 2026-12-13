package com.whatcode.tasks

import com.whatcode.lsp.Diagnostic
import com.whatcode.lsp.Lsp
import java.util.regex.Pattern

/** A problem read from output. [path] is as the program wrote it; [line] counts from 1, [column] too (0: not said). */
data class Found(val path: String, val line: Int, val column: Int, val severity: Int, val message: String)

/**
 * Reads a program's output a line at a time and picks out the problems in it. Some programs say one problem over
 * several lines, so it remembers what came before: use one for each run. No Android here (unit tested).
 */
class ProblemMatching(matchers: List<Matcher>) {

    private fun interface Reader {
        fun read(line: String): Found?
    }

    private val readers: List<Reader> = matchers.flatMap { m ->
        when (m) {
            Matcher.Auto -> NAMES.map { reader(it) }
            is Matcher.Named -> listOf(reader(m.name))
            is Matcher.Custom -> listOf(custom(m))
        }
    }

    /** The problem that [line] completes, or null. */
    fun feed(line: String): Found? {
        if (line.length > MAX_LINE) return null
        var found: Found? = null
        // Every reader sees every line, so that those that remember stay right; the first answer counts.
        for (r in readers) {
            val f = r.read(line)
            if (found == null) found = f
        }
        return found
    }

    private fun severity(word: String?): Int = when (word?.lowercase()) {
        "warning", "warn", "w" -> Diagnostic.WARNING
        "note", "info", "i" -> Diagnostic.INFO
        else -> Diagnostic.ERROR
    }

    private fun match(p: Pattern, line: String): java.util.regex.Matcher? = p.matcher(line).takeIf { it.find() }

    private fun one(pattern: Pattern, make: (java.util.regex.Matcher) -> Found?): Reader = Reader { line -> match(pattern, line)?.let(make) }

    private fun found(path: String, line: String, column: String?, severity: Int, message: String): Found? {
        val n = line.toIntOrNull() ?: return null
        return Found(path.trim(), n, column?.toIntOrNull() ?: 0, severity, message.trim())
    }

    private fun custom(c: Matcher.Custom): Reader {
        val pattern = Pattern.compile(c.pattern)
        return one(pattern) { m ->
            fun part(i: Int): String? = if (i == 0) null else m.group(i)
            val path = part(c.file)
            val line = part(c.line)
            if (path == null || line == null) null
            else found(path, line, part(c.column), severity(part(c.severity)), part(c.message) ?: m.group())
        }
    }

    private fun reader(name: String): Reader = when (name) {
        "gcc" -> one(GCC) { m -> found(m.group(1)!!, m.group(2)!!, m.group(3), severity(m.group(4)), m.group(5)!!) }
        "go" -> one(GO) { m -> found(m.group(1)!!, m.group(2)!!, m.group(3), Diagnostic.ERROR, m.group(4)!!) }
        "javac" -> one(JAVAC) { m -> found(m.group(1)!!, m.group(2)!!, null, severity(m.group(3)), m.group(4)!!) }
        "tsc" -> {
            val old = one(TSC) { m -> found(m.group(1)!!, m.group(2)!!, m.group(3), severity(m.group(4)), m.group(5)!!) }
            val pretty = one(TSC_PRETTY) { m -> found(m.group(1)!!, m.group(2)!!, m.group(3), severity(m.group(4)), m.group(5)!!) }
            Reader { old.read(it) ?: pretty.read(it) }
        }
        "kotlin" -> one(KOTLIN) { m ->
            var path = m.group(2)!!
            if (path.startsWith("file://")) path = Lsp.pathOf(path) ?: path.removePrefix("file://")
            found(path, m.group(3) ?: m.group(5)!!, m.group(4) ?: m.group(6), severity(m.group(1)), m.group(7)!!)
        }
        "eslint" -> eslint()
        "python" -> python()
        "rust" -> rust()
        else -> Reader { null }
    }

    /** ESLint writes a file's name alone on a line, then its problems indented below. */
    private fun eslint(): Reader {
        var file: String? = null
        return Reader { line ->
            val m = match(ESLINT, line)
            when {
                m != null -> file?.let { found(it, m.group(1)!!, m.group(2), severity(m.group(3)), m.group(4)!!) }
                else -> {
                    if (match(ESLINT_FILE, line) != null) file = line else if (line.isBlank()) file = null
                    null
                }
            }
        }
    }

    /** A Python traceback ends with what went wrong; the place is the last frame before it. pytest says both at once. */
    private fun python(): Reader {
        var frame: Pair<String, String>? = null
        return Reader { line ->
            val at = match(PY_FRAME, line)
            if (at != null) {
                frame = at.group(1)!! to at.group(2)!!
                return@Reader null
            }
            val here = frame
            if (here != null && match(PY_ERROR, line) != null) {
                frame = null
                return@Reader found(here.first, here.second, null, Diagnostic.ERROR, line)
            }
            match(PYTEST, line)?.let { found(it.group(1)!!, it.group(2)!!, null, Diagnostic.ERROR, it.group(3)!!) }
        }
    }

    /** Rust says what is wrong first and where on the next `-->` line. */
    private fun rust(): Reader {
        var head: Pair<Int, String>? = null
        return Reader { line ->
            val h = match(RUST_HEAD, line)
            if (h != null) {
                head = severity(h.group(1)) to h.group(2)!!
                return@Reader null
            }
            val at = match(RUST_AT, line) ?: return@Reader null
            val (severity, message) = head ?: return@Reader null
            head = null
            found(at.group(1)!!, at.group(2)!!, at.group(3), severity, message)
        }
    }

    companion object {
        private const val MAX_LINE = 2000

        /** The built-in matchers, in the order they are tried: the more exact ones first. */
        val NAMES = listOf("kotlin", "tsc", "javac", "gcc", "rust", "eslint", "python", "go")

        private fun re(p: String) = Pattern.compile(p)

        private val GCC = re("^\\s*(.+?):(\\d+):(\\d+): (fatal error|error|warning|note): (.*)$")
        private val GO = re("^\\s*(?:vet: )?([^\\s:][^:]*\\.go):(\\d+):(?:(\\d+):)? (.*)$")
        private val JAVAC = re("^\\s*([^:]+\\.java):(\\d+): (error|warning): (.*)$")
        private val TSC = re("^(.+?)\\((\\d+),(\\d+)\\): (error|warning) (TS\\d+: .*)$")
        private val TSC_PRETTY = re("^(.+?):(\\d+):(\\d+) - (error|warning) (TS\\d+: .*)$")
        private val KOTLIN = re("^([ew]): ((?:file://)?/.+?):(?:(\\d+):(\\d+):?| \\((\\d+), (\\d+)\\):) (.*)$")
        private val ESLINT = re("^\\s+(\\d+):(\\d+)\\s+(error|warning)\\s+(.*)$")
        private val ESLINT_FILE = re("^(?:/|\\./)?[^\\s:][^:]*\\.(?:js|jsx|ts|tsx|mjs|cjs|vue|svelte)$")
        private val PY_FRAME = re("^\\s*File \"([^\"<>]+)\", line (\\d+)")
        private val PY_ERROR = re("^[A-Za-z_][\\w.]*(?:Error|Exception|Warning|Interrupt|Exit)\\b")
        private val PYTEST = re("^([^\\s:][^:]*\\.py):(\\d+): (.+)$")
        private val RUST_HEAD = re("^(error|warning)(?:\\[\\w+])?: (.+)$")
        private val RUST_AT = re("^\\s*--> (.+):(\\d+):(\\d+)$")
    }
}
