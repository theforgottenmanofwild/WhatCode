package com.whatcode.plugins.api

/** A small question or notice that a plugin wants shown. [ApiResult] answers for each are in [DialogCalls]. */
sealed class PluginDialog {
    class Toast(val text: String) : PluginDialog()

    /** Answered with true, or false when the person said no or closed it. */
    class Confirm(val title: String, val message: String, val ok: String = "OK") : PluginDialog()

    /** Answered with what was typed, or null when it was cancelled. */
    class Prompt(val title: String, val value: String, val hint: String) : PluginDialog()

    /** Answered with the item that was tapped, or null when it was cancelled. */
    class Pick(val title: String, val items: List<String>) : PluginDialog()
}

/** `whatcode.ui.toast`, `confirm`, `prompt` and `pick`: what they accept. No Android here (unit tested). */
object DialogCalls {

    const val MAX_TOAST = 200
    const val MAX_TITLE = 100
    const val MAX_MESSAGE = 2_000
    const val MAX_VALUE = 10_000
    const val MAX_ITEMS = 200
    const val MAX_ITEM = 200

    private val METHODS = setOf("ui.toast", "ui.confirm", "ui.prompt", "ui.pick")

    fun handles(method: String) = method in METHODS

    class Parsed(val dialog: PluginDialog?, val error: String?)

    private class Bad(message: String) : Exception(message)

    fun parse(method: String, args: Any?): Parsed {
        val map = args as? Map<*, *> ?: emptyMap<Any, Any>()

        fun text(key: String, max: Int, required: Boolean = true): String {
            val value = map[key] ?: if (required) throw Bad("\"$key\" must be text.") else return ""
            if (value !is String || required && value.isBlank()) throw Bad("\"$key\" must be text.")
            if (value.length > max) throw Bad("\"$key\" is limited to $max characters.")
            return value
        }

        return try {
            val dialog = when (method) {
                "ui.toast" -> PluginDialog.Toast(text("text", MAX_TOAST))
                "ui.confirm" -> PluginDialog.Confirm(text("title", MAX_TITLE, false), text("message", MAX_MESSAGE))
                "ui.prompt" -> PluginDialog.Prompt(text("title", MAX_TITLE), text("value", MAX_VALUE, false), text("hint", MAX_TITLE, false))
                "ui.pick" -> {
                    val title = text("title", MAX_TITLE)
                    val items = map["items"] as? List<*> ?: throw Bad("\"items\" must be a list of texts.")
                    if (items.isEmpty() || items.size > MAX_ITEMS) throw Bad("\"items\" holds 1 to $MAX_ITEMS texts.")
                    PluginDialog.Pick(title, items.map { (it as? String)?.takeIf { s -> s.length <= MAX_ITEM } ?: throw Bad("Every item is text of at most $MAX_ITEM characters.") })
                }
                else -> throw Bad("WhatCode has no call of that name.")
            }
            Parsed(dialog, null)
        } catch (e: Bad) {
            Parsed(null, e.message)
        }
    }
}
