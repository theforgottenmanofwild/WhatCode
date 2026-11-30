package com.whatcode.remote

/** The small, plain rules for paths on a remote server, which always use `/`. No Android here (unit tested). */
object RemotePaths {

    /** The path of [name] inside the folder [dir]. */
    fun child(dir: String, name: String): String = if (dir.endsWith("/")) dir + name else "$dir/$name"

    /** The folder above [path], or null for the top (`/`). */
    fun parent(path: String): String? {
        val p = path.trimEnd('/')
        if (p.isEmpty()) return null
        return p.substringBeforeLast('/').ifEmpty { "/" }
    }

    /** The last part of [path]; `/` for the top. */
    fun name(path: String): String {
        val p = path.trimEnd('/')
        return if (p.isEmpty()) "/" else p.substringAfterLast('/')
    }

    /**
     * [path] made tidy: `.` and empty parts dropped, `..` going up one folder (never above `/`), no slash at the end.
     * A path that does not begin with `/` is taken from [base].
     */
    fun normalize(path: String, base: String = "/"): String {
        val parts = arrayListOf<String>()
        val whole = if (path.startsWith("/")) path else child(base, path)
        for (part in whole.split('/')) {
            when (part) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(part)
            }
        }
        return "/" + parts.joinToString("/")
    }

    /** Why [name] cannot be the name of one file or folder, or null when it can. */
    fun nameProblem(name: String): String? = when {
        name.isBlank() -> "Type a name."
        name == "." || name == ".." -> "That name is not allowed."
        '/' in name -> "A name cannot have a / in it."
        name.any { it == '\u0000' || it == '\n' || it == '\r' } -> "That name has a character that cannot be used."
        else -> null
    }

    /** True when [path] is [folder] or lies inside it, so that a folder is never moved into itself. */
    fun isInside(path: String, folder: String): Boolean {
        val p = normalize(path)
        val f = normalize(folder)
        return p == f || f == "/" || p.startsWith("$f/")
    }

    /** One step of the path shown above the list: [label] is what is written, [path] where it leads. */
    class Crumb(val label: String, val path: String)

    /** `/` and then each folder on the way to [path], so that a tap on one goes straight there. */
    fun crumbs(path: String): List<Crumb> {
        val out = arrayListOf(Crumb("/", "/"))
        var at = ""
        for (part in normalize(path).split('/')) {
            if (part.isEmpty()) continue
            at = "$at/$part"
            out.add(Crumb(part, at))
        }
        return out
    }

    /** A name for a copy beside [name] when [name] is taken: `a.txt` becomes `a (1).txt`, then `a (2).txt`. */
    fun copyName(name: String, taken: Set<String>): String {
        if (name !in taken) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 1
        while ("$stem ($n)$ext" in taken) n++
        return "$stem ($n)$ext"
    }
}
