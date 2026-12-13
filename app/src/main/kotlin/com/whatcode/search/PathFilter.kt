package com.whatcode.search

import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/** A glob that could not be read. Its message is written to be shown to the person as it is. */
class PathFilterException(message: String) : IllegalArgumentException(message)

/**
 * Which files Search in files looks at, from the "files to include" and "files to leave out" boxes. Each box holds
 * globs separated by commas or new lines:
 *
 *  - `*` is any run of characters inside one name, `?` is one character, `**` goes through any number of folders,
 *    `[abc]` is one of some characters, and `{kt,java}` is a choice (so `*.{kt,java}` is two globs in one).
 *  - A glob with no `/` in it (apart from a last one) matches a file or folder of that name anywhere: `*.log`,
 *    `node_modules`. A glob with a `/` inside, or one that starts with `/`, is counted from the opened folder:
 *    `app/src`, `/docs`. A last `/` says that only folders match.
 *  - A glob that matches a folder takes in everything inside it, so `docs` leaves out `docs/guide/a.md`.
 *
 * Capital letters do not matter. With nothing in the include box every file is included. The folders that are never
 * searched (see [SearchLogic.isSkippedFolder]) are left out whatever is written here. Paths are relative to the
 * opened folder and use `/`. No Android here (unit tested).
 */
class PathFilter private constructor(private val include: List<Glob>, private val exclude: List<Glob>) {

    /** True when there is nothing to include or leave out, so every path is let through. */
    val isEmpty: Boolean get() = include.isEmpty() && exclude.isEmpty()

    /** Whether the files inside the folder [path] are looked at at all; false for a folder that is left out. */
    fun allowsFolder(path: String): Boolean = exclude.none { it.matches(path, isDir = true) }

    /** Whether the file at [path] is looked at: not left out, and (when anything is included) included. */
    fun allowsFile(path: String): Boolean {
        if (exclude.any { it.matches(path, isDir = false) }) return false
        return include.isEmpty() || include.any { it.matches(path, isDir = false) }
    }

    private class Glob(private val regex: Pattern, private val dirOnly: Boolean) {

        /** True if [path], or a folder it is inside, matches. A glob for folders only is tried on folders only. */
        fun matches(path: String, isDir: Boolean): Boolean {
            var end = path.length
            var dir = isDir
            while (end > 0) {
                if ((dir || !dirOnly) && regex.matcher(path.substring(0, end)).matches()) return true
                end = path.lastIndexOf('/', end - 1)
                if (end < 0) break
                dir = true // what is left is a folder of the path
            }
            return false
        }
    }

    companion object {

        /** Lets everything through. */
        val NONE = PathFilter(emptyList(), emptyList())

        /** The filter for the two boxes. Throws [PathFilterException] for a glob that cannot be read. */
        fun parse(include: String, exclude: String): PathFilter =
            PathFilter(split(include).map(::glob), split(exclude).map(::glob))

        /** The globs of a box: cut at commas and new lines that are not inside braces, trimmed, without empty ones. */
        fun split(text: String): List<String> {
            val out = ArrayList<String>()
            val cur = StringBuilder()
            var depth = 0
            for (c in text) {
                when {
                    c == '{' -> { depth++; cur.append(c) }
                    c == '}' -> { if (depth > 0) depth--; cur.append(c) }
                    (c == ',' && depth == 0) || c == '\n' || c == '\r' -> {
                        out.add(cur.toString())
                        cur.setLength(0)
                        depth = 0
                    }
                    else -> cur.append(c)
                }
            }
            out.add(cur.toString())
            return out.map { it.trim() }.filter { it.isNotEmpty() && it != "/" }
        }

        private fun glob(raw: String): Glob {
            var p = raw
            val dirOnly = p.endsWith("/")
            p = p.trimEnd('/')
            val anchored = p.contains('/')
            p = p.trimStart('/')
            if (p.isEmpty()) throw PathFilterException("Not a valid pattern: $raw")
            val body = translate(p, 0, p.length)
            val expr = if (anchored) "^$body$" else "^(?:.*/)?$body$"
            return try {
                Glob(Pattern.compile(expr, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE), dirOnly)
            } catch (_: PatternSyntaxException) {
                throw PathFilterException("Not a valid pattern: $raw")
            }
        }

        /** The regular expression for the part [from, to) of a glob. */
        private fun translate(g: String, from: Int, to: Int): String {
            val out = StringBuilder()
            var i = from
            while (i < to) {
                val c = g[i]
                when {
                    c == '*' && i + 1 < to && g[i + 1] == '*' -> {
                        var j = i
                        while (j < to && g[j] == '*') j++
                        val atStart = i == from || g[i - 1] == '/'
                        if (atStart && j < to && g[j] == '/') {
                            out.append("(?:.*/)?") // `**/`: no folder, or any number of them
                            i = j + 1
                        } else {
                            out.append(if (atStart && j == to) ".*" else "[^/]*")
                            i = j
                        }
                    }
                    c == '*' -> { out.append("[^/]*"); i++ }
                    c == '?' -> { out.append("[^/]"); i++ }
                    c == '\\' && i + 1 < to -> { out.append(Pattern.quote(g[i + 1].toString())); i += 2 }
                    c == '[' -> {
                        val close = g.indexOf(']', i + 2).takeIf { it in 0 until to }
                        if (close == null) {
                            out.append("\\[")
                            i++
                        } else {
                            var set = g.substring(i + 1, close)
                            if (set.startsWith("!")) set = "^" + set.substring(1)
                            out.append('[').append(set.replace("\\", "\\\\").replace("[", "\\[")).append(']')
                            i = close + 1
                        }
                    }
                    c == '{' -> {
                        val close = closingBrace(g, i, to)
                        if (close < 0) {
                            out.append("\\{")
                            i++
                        } else {
                            val choices = split(g.substring(i + 1, close), keepEmpty = true)
                            out.append("(?:")
                            choices.forEachIndexed { k, choice ->
                                if (k > 0) out.append('|')
                                out.append(translate(choice.trim(), 0, choice.trim().length))
                            }
                            out.append(')')
                            i = close + 1
                        }
                    }
                    else -> { out.append(Pattern.quote(c.toString())); i++ }
                }
            }
            return out.toString()
        }

        private fun closingBrace(g: String, open: Int, to: Int): Int {
            var depth = 0
            for (i in open until to) {
                if (g[i] == '{') depth++
                if (g[i] == '}' && --depth == 0) return i
            }
            return -1
        }

        /** The choices inside braces: cut at commas that are not in a deeper brace. */
        private fun split(text: String, keepEmpty: Boolean): List<String> {
            val out = ArrayList<String>()
            val cur = StringBuilder()
            var depth = 0
            for (c in text) {
                when {
                    c == '{' -> { depth++; cur.append(c) }
                    c == '}' -> { depth--; cur.append(c) }
                    c == ',' && depth == 0 -> { out.add(cur.toString()); cur.setLength(0) }
                    else -> cur.append(c)
                }
            }
            out.add(cur.toString())
            return if (keepEmpty) out else out.filter { it.isNotEmpty() }
        }
    }
}
