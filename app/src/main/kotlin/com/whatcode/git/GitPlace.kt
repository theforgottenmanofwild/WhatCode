package com.whatcode.git

/**
 * Where a folder stands in its repository. git names files from the top of the repository, so the screens run there:
 * [top] is the opened folder with git's way up (`../../`) applied to it, which keeps the way the folder was named, and
 * [below] is the opened folder as seen from the top (`app/src/`, or empty). No Android here (unit tested).
 */
class GitPlace(val top: String, val below: String) {
    /** [path], which counts from the top, as a path from the opened folder, or null when it is outside it. */
    fun fromFolder(path: String): String? = if (path.startsWith(below)) path.substring(below.length) else null

    companion object {
        /** [out] is what `rev-parse --show-cdup --show-prefix` printed for [folder]. */
        fun of(folder: String, out: String): GitPlace {
            val lines = out.split('\n')
            val up = lines.getOrNull(0).orEmpty().trim().split('/').count { it == ".." }
            var top = folder.trimEnd('/')
            repeat(up) { top = top.substringBeforeLast('/') }
            return GitPlace(top.ifEmpty { "/" }, lines.getOrNull(1).orEmpty().trimEnd('\r'))
        }
    }
}
