package com.whatcode.termuxfiles

/** The small, plain rules behind the Termux files screen: paths, the way up, and what a file's bytes are. No Android here (unit tested). */
object TermuxPaths {

    /** A file is opened whole up to this size; a larger one only its first part, if the person says so. */
    const val TEXT_LIMIT = 2L * 1024 * 1024

    /** One step of the path shown above the list: [label] is what is written, [path] where it leads. */
    class Crumb(val label: String, val path: String)

    /** The folder above [path], or null for the top (`/`). */
    fun parent(path: String): String? {
        val p = path.trimEnd('/')
        if (p.isEmpty()) return null
        return p.substringBeforeLast('/').ifEmpty { "/" }
    }

    /** The last part of [path], the name of the file or folder (`/` for the top). */
    fun nameOf(path: String): String {
        val p = path.trimEnd('/')
        return if (p.isEmpty()) "/" else p.substringAfterLast('/')
    }

    /** The path of [name] inside the folder [dir]. */
    fun child(dir: String, name: String): String = if (dir.endsWith("/")) dir + name else "$dir/$name"

    /** `/` and then each folder on the way to [path], so that a tap on one goes straight there. */
    fun crumbs(path: String): List<Crumb> {
        val out = arrayListOf(Crumb("/", "/"))
        var at = ""
        for (part in path.split('/')) {
            if (part.isEmpty()) continue
            at = "$at/$part"
            out.add(Crumb(part, at))
        }
        return out
    }

    /** True when the start of [data] holds a zero byte, which text never does: the file is not text. */
    fun looksBinary(data: ByteArray, look: Int = 8000): Boolean {
        val end = minOf(data.size, look)
        for (i in 0 until end) if (data[i].toInt() == 0) return true
        return false
    }

    /** [data] without a UTF-8 character that was cut off at its end, as happens when only the first part of a file was read. */
    fun trimPartialUtf8(data: ByteArray): ByteArray {
        var i = data.size - 1
        var back = 0
        while (i >= 0 && back < 3 && (data[i].toInt() and 0xC0) == 0x80) {
            i--
            back++
        }
        if (i < 0) return data
        val lead = data[i].toInt() and 0xFF
        val need = when {
            lead >= 0xF0 -> 4
            lead >= 0xE0 -> 3
            lead >= 0xC0 -> 2
            else -> 1
        }
        return if (need > data.size - i) data.copyOf(i) else data
    }

    /** The text of a file's bytes; with [complete] false the last character may be cut and is left out. */
    fun text(data: ByteArray, complete: Boolean): String {
        val bytes = if (complete) data else trimPartialUtf8(data)
        return String(bytes, Charsets.UTF_8)
    }
}
