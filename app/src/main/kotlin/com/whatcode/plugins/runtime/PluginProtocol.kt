package com.whatcode.plugins.runtime

import com.whatcode.lsp.Json
import com.whatcode.plugins.PluginManifest
import com.whatcode.plugins.api.ApiResult
import com.whatcode.plugins.api.EditorEvent

/** One call of the `whatcode` API that a plugin made. [args] is whatever JSON it passed. */
class PluginCall(val id: Long, val method: String, val args: Any?)

/** One line a plugin wrote, or that the plugin's world wrote for it. [thrown] is set for an error that was not logged on purpose. */
class PluginLine(val level: LogLevel, val text: String, val thrown: Boolean)

/** What a plugin wants done after a turn. [wakeMs] is when it wants to be woken for its next timer, or null. */
class Outbox(val calls: List<PluginCall>, val lines: List<PluginLine>, val wakeMs: Long?)

/**
 * The messages between the app and a plugin's world, as JSON. The prelude (assets/plugins/prelude.js) reads the
 * messages that go in and writes the outbox that comes out. What comes out is read as untrusted: a plugin can change
 * the language's own objects in its world, so the outbox may not look as it should, and that is an error of the plugin
 * and never of the app. No Android here (unit tested).
 */
object PluginProtocol {

    const val MAX_CALLS_PER_TURN = 5000
    const val MAX_LINES_PER_TURN = 600

    class Malformed(message: String) : Exception(message)

    // ------------------------------------------------------------------ into the plugin

    fun init(manifest: PluginManifest, granted: Collection<String>): String = Json.write(
        mapOf(
            "t" to "init",
            "plugin" to mapOf("id" to manifest.id, "name" to manifest.name, "version" to manifest.version),
            "commands" to manifest.commands.map { it.id },
            "granted" to granted.sorted(),
        ),
    )

    fun permissions(granted: Collection<String>): String = Json.write(mapOf("t" to "permissions", "granted" to granted.sorted()))

    fun reply(id: Long, result: ApiResult): String = Json.write(mapOf("t" to "reply", "id" to id, "r" to result.toJson()))

    /** The plugin's settings were changed by the person; [values] is every one of them. */
    fun config(values: Map<String, Any>): String = Json.write(mapOf("t" to "config", "values" to values))

    fun command(id: String): String = Json.write(mapOf("t" to "command", "id" to id))

    fun event(event: EditorEvent): String = Json.write(
        mapOf(
            "t" to "event",
            "name" to event.name,
            "e" to mapOf("name" to event.name, "file" to event.file.ref(), "active" to event.active) + event.data,
        ),
    )

    fun hook(id: Long, name: String, event: Map<String, Any?>): String =
        Json.write(mapOf("t" to "hook", "id" to id, "name" to name, "e" to event))

    fun tick(): String = Json.write(mapOf("t" to "tick"))

    /** The person did something with a piece of the plugin's screen: [kind] is panel, screen, key or status, [source] its id. */
    fun action(kind: String, source: String, action: String, item: String?, values: Map<String, Any>): String = Json.write(
        mapOf("t" to "action", "kind" to kind, "source" to source, "action" to action, "item" to item, "values" to values),
    )

    /** The page of a screen sent [data]. */
    fun page(screen: String, data: Any?): String = Json.write(mapOf("t" to "page", "screen" to screen, "data" to data))

    /** Messages that already are JSON, as one batch. An empty batch is the empty text, which delivers nothing. */
    fun batch(messages: List<String>): String = if (messages.isEmpty()) "" else messages.joinToString(",", "[", "]")

    // ------------------------------------------------------------------ out of the plugin

    fun parseOutbox(text: String): Outbox {
        val root = try {
            Json.parse(text)
        } catch (e: Json.ParseException) {
            throw Malformed("The plugin's messages are not valid JSON.")
        } as? Map<*, *> ?: throw Malformed("The plugin's messages are not an object.")

        val rawCalls = root["calls"] as? List<*> ?: throw Malformed("The plugin's messages have no list of calls.")
        if (rawCalls.size > MAX_CALLS_PER_TURN) throw Malformed("The plugin made more than $MAX_CALLS_PER_TURN calls at once.")
        val calls = rawCalls.map { c ->
            val m = c as? Map<*, *> ?: throw Malformed("A call of the plugin is not an object.")
            val id = m["id"] as? Long ?: throw Malformed("A call of the plugin has no number.")
            val method = m["m"] as? String ?: throw Malformed("A call of the plugin has no name.")
            PluginCall(id, method, m["a"])
        }

        val rawLines = root["logs"] as? List<*> ?: emptyList<Any?>()
        val lines = rawLines.take(MAX_LINES_PER_TURN).mapNotNull { l ->
            val m = l as? Map<*, *> ?: return@mapNotNull null
            val message = m["m"] as? String ?: return@mapNotNull null
            PluginLine(LogLevel.of(m["l"] as? String), message, m["e"] == true)
        }

        val wake = when (val w = root["wake"]) {
            is Long -> w
            is Double -> w.toLong()
            else -> null
        }?.coerceIn(0L, MAX_WAKE_MS)
        return Outbox(calls, lines, wake)
    }

    private const val MAX_WAKE_MS = 24L * 60 * 60 * 1000
}
