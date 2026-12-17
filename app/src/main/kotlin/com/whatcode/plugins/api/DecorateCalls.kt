package com.whatcode.plugins.api

/**
 * `whatcode.editor.decorate` and `undecorate`: highlights, marks beside the line numbers and notes after lines, in the
 * files the plugin's permission reaches. Works on the screen's thread with the open files, like [EditorCalls]. No
 * Android here (unit tested).
 */
object DecorateCalls {

    const val PERMISSION = "editor.decorate"
    const val MAX_ITEMS = 500
    const val MAX_NOTE = 160
    const val MAX_KEY = 40

    fun handles(method: String) = method == "editor.decorate" || method == "editor.undecorate"

    private class Bad(message: String) : Exception(message)

    /** [wide] is true when the permission's scope is every open file, not only the one being edited. */
    fun run(
        method: String, args: Any?, wide: Boolean, surface: EditorSurface, plugin: String, pluginName: String, store: PluginDecorations,
    ): ApiResult {
        val a = args as? Map<*, *> ?: emptyMap<Any?, Any?>()
        return try {
            val active = surface.activeId()
            val id = a["file"]?.let { whole(it) ?: throw Bad("\"file\" must be the id of an open file.") } ?: active
            // Said before looking for the file, so that a narrow scope cannot find out which other files are open.
            if (id != active && !wide) {
                return ApiResult.denied(PERMISSION, "\"$PERMISSION\" is limited to the file you are editing, and that is not this one.")
            }
            if (surface.files().none { it.id == id }) return ApiResult.Err(ApiError.UNAVAILABLE, "That file is not open.")
            if (method == "editor.undecorate") {
                val key = a["key"]?.let { key(it) }
                store.clear(plugin, id, key)
                return ApiResult.Ok()
            }
            val key = key(a["key"])
            val text = surface.text(id) ?: return ApiResult.Err(ApiError.UNAVAILABLE, "That file is not open.")
            a["version"]?.let {
                val version = whole(it) ?: throw Bad("\"version\" must be a number.")
                if (version != surface.version(id)) {
                    return ApiResult.Err(ApiError.STALE, "The file changed since version $version. Look at it again.")
                }
            }
            val set = DecorationSet(highlights(a["highlights"], text), gutter(a["gutter"], text), notes(a["notes"], text))
            store.put(plugin, pluginName, id, key, set)?.let { return ApiResult.Err(ApiError.QUOTA_EXCEEDED, it) }
            ApiResult.Ok()
        } catch (e: Bad) {
            ApiResult.invalid(e.message.orEmpty())
        }
    }

    private fun key(v: Any?): String {
        val s = v as? String ?: throw Bad("\"key\" must be text.")
        if (s.isEmpty() || s.length > MAX_KEY || s.any { it <= ' ' || it == '\u007F' }) throw Bad("\"key\" is 1 to $MAX_KEY characters with no spaces.")
        return s
    }

    private fun items(v: Any?, what: String): List<Map<*, *>> {
        if (v == null) return emptyList()
        val list = v as? List<*> ?: throw Bad("\"$what\" must be a list.")
        if (list.size > MAX_ITEMS) throw Bad("\"$what\" holds at most $MAX_ITEMS entries.")
        return list.map { it as? Map<*, *> ?: throw Bad("Every entry of \"$what\" must be an object.") }
    }

    private fun kind(v: Any?): String {
        if (v == null) return Decoration.DEFAULT_KIND
        val s = v as? String
        if (s == null || s !in Decoration.KINDS) throw Bad("\"kind\" is one of ${Decoration.KINDS.joinToString(", ")}.")
        return s
    }

    private fun highlights(v: Any?, text: CharSequence): List<Highlight> = items(v, "highlights").map { m ->
        val start = offset(m["start"], text.length, "start")
        val end = offset(m["end"], text.length, "end")
        if (end <= start) throw Bad("A highlight must end after it starts.")
        Highlight(start, end, kind(m["kind"]))
    }.sortedBy { it.start }

    private fun gutter(v: Any?, text: CharSequence): List<GutterMark> =
        items(v, "gutter").map { m -> GutterMark(lineStart(text, line(m["line"], text)), kind(m["kind"])) }.sortedBy { it.offset }

    private fun notes(v: Any?, text: CharSequence): List<LineNote> = items(v, "notes").map { m ->
        val words = m["text"] as? String ?: throw Bad("Every note needs \"text\".")
        val one = words.map { if (it < ' ' || it == '\u007F') ' ' else it }.joinToString("").trim()
        if (one.isEmpty()) throw Bad("A note cannot be empty.")
        if (one.length > MAX_NOTE) throw Bad("A note is limited to $MAX_NOTE characters.")
        LineNote(lineStart(text, line(m["line"], text)), one, kind(m["kind"]))
    }.sortedBy { it.offset }

    private fun offset(v: Any?, length: Int, name: String): Int {
        val n = v?.let { whole(it) } ?: throw Bad("\"$name\" must be a whole number.")
        if (n < 0 || n > length) throw Bad("\"$name\" is $n, which is outside the text (0 to $length).")
        return n.toInt()
    }

    private fun line(v: Any?, text: CharSequence): Int {
        val n = v?.let { whole(it) } ?: throw Bad("\"line\" must be a whole number from 1.")
        val lines = 1 + text.count { it == '\n' }
        if (n < 1 || n > lines) throw Bad("\"line\" is $n, but the file has $lines lines.")
        return n.toInt()
    }

    /** The offset where line [line] (from 1) begins. */
    fun lineStart(text: CharSequence, line: Int): Int {
        var seen = 1
        var i = 0
        while (seen < line && i < text.length) {
            if (text[i] == '\n') seen++
            i++
        }
        return i
    }

    private fun whole(v: Any): Long? = when (v) {
        is Long -> v
        is Int -> v.toLong()
        is Double -> if (v.isFinite() && v == Math.floor(v)) v.toLong() else null
        else -> null
    }
}
