package com.whatcode.plugins.api

/** An open file as the editor API names it. [id] stays the same for as long as the file stays open. */
data class PluginFile(
    val id: Long,
    val name: String,
    val path: String?,
    val language: String,
    val modified: Boolean = false,
    val readOnly: Boolean = false,
) {
    /** What names the file in an answer or an event. */
    fun ref(): Map<String, Any?> = mapOf("id" to id, "name" to name, "path" to path, "language" to language)
}

/** [text] in place of the characters from [start] up to [end]. */
data class TextSpan(val start: Int, val end: Int, val text: String)

/**
 * The open files, as the screen with the editor lets them be reached. Offsets count UTF-16 units, the same as the
 * positions of a JavaScript string. Use it on the screen's thread only.
 */
interface EditorSurface {
    fun files(): List<PluginFile>

    fun activeId(): Long

    fun text(id: Long): CharSequence?

    /** The anchor and the head (where the cursor is) of the selection. */
    fun selection(id: Long): Pair<Int, Int>?

    /** A number that changes with every change of the file's text. */
    fun version(id: Long): Long

    /** Makes [spans] (in text order, none touching) as one undo step and puts the selection at [anchor] and [head]. */
    fun edit(id: Long, spans: List<TextSpan>, anchor: Int, head: Int, plugin: String): Boolean

    fun select(id: Long, anchor: Int, head: Int): Boolean
}

/** A line and column, both counting from 1. */
fun lineAndColumn(text: CharSequence, offset: Int): Pair<Int, Int> {
    val at = offset.coerceIn(0, text.length)
    var line = 1
    var start = 0
    for (i in 0 until at) {
        if (text[i] == '\n') {
            line++
            start = i + 1
        }
    }
    return line to at - start + 1
}

/**
 * The calls of `whatcode.editor` that read or change open files. Which permission a call needs is told by
 * [permission]; whether the plugin holds it is checked before [run], and how far its scope reaches is checked inside,
 * on the screen's thread, so that the file the person is editing cannot change in between. No Android here (unit
 * tested).
 */
object EditorCalls {

    const val MAX_EDITS = 1000
    const val MAX_INSERT_CHARS = 2_000_000
    const val MAX_SELECTION_CHARS = 200_000

    private const val READ = "editor.read"
    private const val EDIT = "editor.edit"

    fun permission(method: String): String? = when (method) {
        "editor.getOpenFiles", "editor.getText", "editor.getSelection" -> READ
        "editor.setSelection", "editor.edit", "editor.replaceSelection" -> EDIT
        else -> null
    }

    private class Refused(val error: ApiResult.Err) : Exception()

    private fun invalid(message: String): Nothing = throw Refused(ApiResult.invalid(message))

    private fun unavailable(message: String): Nothing = throw Refused(ApiResult.Err(ApiError.UNAVAILABLE, message))

    /** [wide] is true when the permission's scope is every open file, not only the one being edited. */
    fun run(method: String, args: Any?, wide: Boolean, surface: EditorSurface, plugin: String): ApiResult {
        val permission = permission(method) ?: return ApiResult.Err(ApiError.UNKNOWN_METHOD, "WhatCode has no call of that name.")
        return try {
            val a = args as? Map<*, *> ?: emptyMap<Any?, Any?>()
            if (method == "editor.getOpenFiles") openFiles(wide, permission, surface) else onFile(method, a, wide, permission, surface, plugin)
        } catch (e: Refused) {
            e.error
        }
    }

    private fun openFiles(wide: Boolean, permission: String, surface: EditorSurface): ApiResult {
        if (!wide) {
            return ApiResult.denied(permission, "Listing the open files needs \"$permission\" with the scope \"open\".")
        }
        val active = surface.activeId()
        return ApiResult.Ok(surface.files().map { it.ref() + mapOf("modified" to it.modified, "readOnly" to it.readOnly, "active" to (it.id == active)) })
    }

    private fun onFile(method: String, a: Map<*, *>, wide: Boolean, permission: String, surface: EditorSurface, plugin: String): ApiResult {
        val active = surface.activeId()
        val id = a["file"]?.let { whole(it) ?: invalid("\"file\" must be the id of an open file.") } ?: active
        // Said before looking for the file, so that a narrow scope cannot find out which other files are open.
        if (id != active && !wide) {
            return ApiResult.denied(permission, "\"$permission\" is limited to the file you are editing, and that is not this one.")
        }
        val file = surface.files().firstOrNull { it.id == id } ?: unavailable("That file is not open.")
        val text = surface.text(id) ?: unavailable("That file is not open.")
        a["version"]?.let {
            val version = whole(it) ?: invalid("\"version\" must be a number.")
            if (version != surface.version(id)) {
                return ApiResult.Err(ApiError.STALE, "The file changed since version $version. Read it again.")
            }
        }
        return when (method) {
            "editor.getText" -> {
                if (text.length > ActiveFile.MAX_CHARS) unavailable("The file is too long to hand to a plugin.")
                ApiResult.Ok(mapOf("file" to file.ref(), "text" to text.toString(), "version" to surface.version(id), "length" to text.length))
            }
            "editor.getSelection" -> selection(file, text, surface)
            "editor.setSelection" -> {
                val start = offset(a["start"], text.length, "start")
                val end = a["end"]?.let { offset(it, text.length, "end") } ?: start
                if (surface.select(id, start, end)) ApiResult.Ok() else unavailable("The selection could not be set.")
            }
            "editor.replaceSelection" -> {
                writable(file)
                val insert = a["text"] as? String ?: invalid("\"text\" must be text.")
                val (anchor, head) = surface.selection(id) ?: unavailable("That file has no selection.")
                val span = TextSpan(minOf(anchor, head).coerceIn(0, text.length), maxOf(anchor, head).coerceIn(0, text.length), insert)
                check(listOf(span), text.length)
                val caret = span.start + insert.length
                apply(id, listOf(span), caret, caret, surface, plugin)
            }
            else -> {
                writable(file)
                val spans = spans(a["edits"], text.length)
                val (anchor, head) = surface.selection(id) ?: (0 to 0)
                apply(id, spans, map(anchor, spans), map(head, spans), surface, plugin)
            }
        }
    }

    private fun selection(file: PluginFile, text: CharSequence, surface: EditorSurface): ApiResult {
        val (a, h) = surface.selection(file.id) ?: unavailable("That file has no selection.")
        val anchor = a.coerceIn(0, text.length)
        val head = h.coerceIn(0, text.length)
        val start = minOf(anchor, head)
        val end = maxOf(anchor, head)
        val (line, column) = lineAndColumn(text, head)
        return ApiResult.Ok(
            mapOf(
                "file" to file.ref(),
                "anchor" to anchor,
                "head" to head,
                "start" to start,
                "end" to end,
                "line" to line,
                "column" to column,
                "version" to surface.version(file.id),
                "text" to if (end - start > MAX_SELECTION_CHARS) null else text.subSequence(start, end).toString(),
            ),
        )
    }

    private fun apply(id: Long, spans: List<TextSpan>, anchor: Int, head: Int, surface: EditorSurface, plugin: String): ApiResult {
        if (!surface.edit(id, spans, anchor, head, plugin)) unavailable("The file could not be changed.")
        return ApiResult.Ok(mapOf("version" to surface.version(id), "length" to (surface.text(id)?.length ?: 0)))
    }

    private fun writable(file: PluginFile) {
        if (file.readOnly) throw Refused(ApiResult.Err(ApiError.READ_ONLY, "${file.name} is open read-only."))
    }

    private fun whole(v: Any): Long? = when (v) {
        is Long -> v
        is Int -> v.toLong()
        is Double -> if (v.isFinite() && v == Math.floor(v)) v.toLong() else null
        else -> null
    }

    private fun offset(v: Any?, length: Int, name: String): Int {
        val n = v?.let { whole(it) } ?: invalid("\"$name\" must be a whole number.")
        if (n < 0 || n > length) invalid("\"$name\" is $n, which is outside the text (0 to $length).")
        return n.toInt()
    }

    /** The edits a plugin gave, checked, in text order, with those that touch joined into one. */
    private fun spans(v: Any?, length: Int): List<TextSpan> {
        val list = v as? List<*> ?: invalid("\"edits\" must be a list.")
        if (list.isEmpty()) invalid("\"edits\" is empty.")
        if (list.size > MAX_EDITS) invalid("More than $MAX_EDITS edits at once.")
        val spans = list.map { item ->
            val m = item as? Map<*, *> ?: invalid("Every edit must be an object with \"start\", \"end\" and \"text\".")
            val start = offset(m["start"], length, "start")
            val end = m["end"]?.let { offset(it, length, "end") } ?: start
            if (end < start) invalid("An edit ends before it starts.")
            TextSpan(start, end, m["text"] as? String ?: invalid("Every edit needs \"text\"."))
        }.sortedWith(compareBy({ it.start }, { it.end }))
        check(spans, length)
        val joined = ArrayList<TextSpan>()
        for (span in spans) {
            val last = joined.lastOrNull()
            if (last != null && span.start < last.end) invalid("Two edits overlap.")
            if (last != null && span.start == last.end) joined[joined.lastIndex] = TextSpan(last.start, span.end, last.text + span.text)
            else joined.add(span)
        }
        return joined
    }

    private fun check(spans: List<TextSpan>, length: Int) {
        var inserted = 0L
        var removed = 0L
        for (s in spans) {
            inserted += s.text.length
            removed += s.end - s.start
        }
        if (inserted > MAX_INSERT_CHARS) invalid("The new text is too long.")
        val result = length - removed + inserted
        if (result > maxOf(length, ActiveFile.MAX_CHARS)) invalid("The file would become too long.")
    }

    /** Where [offset] of the text before [spans] is after them. Text put in at the cursor goes before it. */
    fun map(offset: Int, spans: List<TextSpan>): Int {
        var delta = 0
        for (s in spans) {
            if (offset < s.start || (offset == s.start && s.end > s.start)) break
            if (offset < s.end) return s.start + delta + s.text.length
            delta += s.text.length - (s.end - s.start)
        }
        return offset + delta
    }
}
