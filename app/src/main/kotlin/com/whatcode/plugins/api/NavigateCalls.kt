package com.whatcode.plugins.api

import java.io.File

/**
 * What `whatcode.editor.open`, `goToLine` and `save` ask of the screen with the editor. Use it on the screen's thread
 * only. A plugin never gets more from these than the person could do with the editor in a moment.
 */
interface NavigateSurface {
    /** Shows [file], a real file inside the open project, with the cursor at [line] and [column] (both from 1). False when it cannot be opened. */
    fun open(file: File, line: Int, column: Int): Boolean

    /** Puts the cursor of the file being edited at [line] and [column] (both from 1), scrolled into view. */
    fun goTo(line: Int, column: Int): Boolean

    /**
     * Asks for the file being edited to be saved, as the person's own save is (plugins that step into saves are
     * asked first). Returns null when the save was started, or the reason it was not.
     */
    fun save(): String?
}

/** `whatcode.editor.open`, `goToLine` and `save`. No Android here (unit tested). */
object NavigateCalls {

    const val PERMISSION = "editor.navigate"

    private const val MAX_LINE = 100_000_000

    fun handles(method: String) = method == "editor.open" || method == "editor.goToLine" || method == "editor.save"

    /** The offset of [line] and [column] (both from 1) in [text], held inside the line and the text. */
    fun offsetOf(text: CharSequence, line: Int, column: Int): Int {
        var at = DecorateCalls.lineStart(text, line)
        var left = column - 1
        while (left > 0 && at < text.length && text[at] != '\n') {
            at++
            left--
        }
        return at
    }

    /** [root] is the open project's folder, or null; [closed] is the app's own folder, which is never reached. */
    fun run(method: String, args: Any?, root: String?, closed: File, surface: NavigateSurface?): ApiResult {
        val map = args as? Map<*, *> ?: emptyMap<Any, Any?>()
        if (surface == null) return ApiResult.Err(ApiError.UNAVAILABLE, "There is no editor on screen.")
        return when (method) {
            "editor.open" -> {
                val place = place(map) ?: return ApiResult.invalid("\"line\" and \"column\" must be whole numbers from 1.")
                val found = FileCalls.locate(PERMISSION, map["path"], root, closed)
                val file = found.file ?: return found.error!!
                if (surface.open(file, place.first, place.second)) ApiResult.Ok()
                else ApiResult.Err(ApiError.UNAVAILABLE, "That file could not be opened.")
            }
            "editor.goToLine" -> {
                val line = whole(map["line"], 1, MAX_LINE) ?: return ApiResult.invalid("\"line\" must be a whole number from 1.")
                val column = map["column"]?.let { whole(it, 1, MAX_LINE) ?: return ApiResult.invalid("\"column\" must be a whole number from 1.") } ?: 1
                if (surface.goTo(line, column)) ApiResult.Ok() else ApiResult.Err(ApiError.UNAVAILABLE, "No file is open.")
            }
            "editor.save" -> {
                val why = surface.save()
                if (why == null) ApiResult.Ok() else ApiResult.Err(ApiError.UNAVAILABLE, why)
            }
            else -> ApiResult.Err(ApiError.UNKNOWN_METHOD, "WhatCode has no call of that name.")
        }
    }

    /** The line and column asked for; 1 and 1 when neither is given, null when one is not a number in range. */
    private fun place(map: Map<*, *>): Pair<Int, Int>? {
        val line = map["line"]?.let { whole(it, 1, MAX_LINE) ?: return null } ?: 1
        val column = map["column"]?.let { whole(it, 1, MAX_LINE) ?: return null } ?: 1
        return line to column
    }

    private fun whole(v: Any?, min: Int, max: Int): Int? {
        val n = when (v) {
            is Long -> v
            is Int -> v.toLong()
            is Double -> if (v.isFinite() && v == Math.floor(v)) v.toLong() else return null
            else -> return null
        }
        return if (n in min..max) n.toInt() else null
    }
}
