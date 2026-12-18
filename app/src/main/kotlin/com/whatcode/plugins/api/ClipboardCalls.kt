package com.whatcode.plugins.api

/**
 * What `whatcode.clipboard` asks of the screen with the editor. Use it on the screen's thread only. Only plain text
 * is ever handed over: not a link to a file, and not what an app put there as something else.
 */
interface ClipboardSurface {
    /** False while WhatCode is not the app in front: the phone then hides the clipboard from it. */
    val canRead: Boolean

    /** The text that was last copied, or null when there is none. */
    fun read(): String?

    /** Puts [text] on the clipboard. False when the phone refused. */
    fun write(text: String): Boolean
}

/** `whatcode.clipboard.readText` and `writeText`. No Android here (unit tested). */
object ClipboardCalls {

    const val READ = "clipboard.read"
    const val WRITE = "clipboard.write"

    /** The most characters that are read or written at once. */
    const val MAX_TEXT = 200_000

    fun permission(method: String): String? = when (method) {
        "clipboard.readText" -> READ
        "clipboard.writeText" -> WRITE
        else -> null
    }

    fun run(method: String, args: Any?, surface: ClipboardSurface?): ApiResult {
        if (surface == null) return ApiResult.Err(ApiError.UNAVAILABLE, "There is no screen to reach the clipboard from.")
        return when (method) {
            "clipboard.readText" -> {
                if (!surface.canRead) return ApiResult.Err(ApiError.UNAVAILABLE, "The clipboard can be read only while WhatCode is in front.")
                val text = surface.read()
                when {
                    text == null -> ApiResult.Ok(null)
                    text.length > MAX_TEXT -> ApiResult.Err(ApiError.UNAVAILABLE, "The copied text is longer than $MAX_TEXT characters.")
                    else -> ApiResult.Ok(text)
                }
            }
            "clipboard.writeText" -> {
                val text = (args as? Map<*, *>)?.get("text") as? String ?: return ApiResult.invalid("\"text\" must be text.")
                if (text.length > MAX_TEXT) return ApiResult.invalid("At most $MAX_TEXT characters are copied at once.")
                if (surface.write(text)) ApiResult.Ok() else ApiResult.Err(ApiError.UNAVAILABLE, "The phone did not allow the text to be copied.")
            }
            else -> ApiResult.Err(ApiError.UNKNOWN_METHOD, "WhatCode has no call of that name.")
        }
    }
}
