package com.whatcode.plugins.runtime

import com.whatcode.plugins.api.PluginFile

/** One suggestion a plugin made. */
class PluginCompletion(val label: String, val insert: String, val detail: String?, val kind: String?)

/** What a plugin says about the word under the finger or pointer. */
class PluginHover(val title: String?, val text: String)

/** One plugin's suggestions or explanation, with whose they are. */
class ProviderAnswer(val plugin: String, val pluginName: String, val answer: Any?)

/**
 * The questions the editor puts to plugins that make suggestions or explain names (the hooks `completion.request` and
 * `hover.request`), and how their answers are read. Plugins are asked together, each with the same deadline, and every
 * answer that comes in time is used; one that does not, fails or cannot be understood is passed over. No Android here
 * (unit tested).
 */
object Providers {

    const val MAX_COMPLETIONS = 50
    const val MAX_LABEL = 100
    const val MAX_INSERT = 2_000
    const val MAX_DETAIL = 100
    const val MAX_HOVER = 4_000
    const val MAX_TITLE = 80

    /** The kinds of suggestion a plugin can name; the editor shows them as it shows those of a language server. */
    val KINDS = listOf("text", "method", "function", "constructor", "field", "variable", "class", "interface", "module", "property", "keyword", "snippet", "constant", "struct", "enum", "type")

    fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '_'

    /** The letters of the word that ends at [offset]. */
    fun wordBefore(text: CharSequence, offset: Int): String {
        val end = offset.coerceIn(0, text.length)
        var start = end
        while (start > 0 && isWordChar(text[start - 1])) start--
        return text.subSequence(start, end).toString()
    }

    /** The word that [offset] is in or at the end of, or "". */
    fun wordAt(text: CharSequence, offset: Int): String {
        val at = offset.coerceIn(0, text.length)
        var start = at
        while (start > 0 && isWordChar(text[start - 1])) start--
        var end = at
        while (end < text.length && isWordChar(text[end])) end++
        return text.subSequence(start, end).toString()
    }

    private fun lineOf(text: CharSequence, offset: Int): Triple<Int, Int, String> {
        val at = offset.coerceIn(0, text.length)
        var line = 1
        var start = 0
        for (i in 0 until at) if (text[i] == '\n') {
            line++
            start = i + 1
        }
        var end = at
        while (end < text.length && text[end] != '\n') end++
        return Triple(line, at - start + 1, text.subSequence(start, end).toString())
    }

    /** What a plugin is told when the person types: the word so far and the place; the line itself only when it may read the file. */
    fun completionEvent(file: PluginFile, text: CharSequence, offset: Int, version: Long, trigger: Char?, reads: Boolean): Map<String, Any?> {
        val (line, column, lineText) = lineOf(text, offset)
        val event = linkedMapOf<String, Any?>(
            "file" to file.ref(), "version" to version, "offset" to offset, "line" to line, "column" to column,
            "prefix" to wordBefore(text, offset), "trigger" to trigger?.toString(),
        )
        if (reads && lineText.length <= MAX_LINE) event["lineText"] = lineText
        return event
    }

    /** What a plugin is told when the person rests on a word: the word and the place; the line only when it may read the file. */
    fun hoverEvent(file: PluginFile, text: CharSequence, offset: Int, version: Long, reads: Boolean): Map<String, Any?> {
        val (line, column, lineText) = lineOf(text, offset)
        val event = linkedMapOf<String, Any?>(
            "file" to file.ref(), "version" to version, "offset" to offset, "line" to line, "column" to column,
            "word" to wordAt(text, offset),
        )
        if (reads && lineText.length <= MAX_LINE) event["lineText"] = lineText
        return event
    }

    private const val MAX_LINE = 4_000

    /** The suggestions in an answer `{ items: [{ label, insert?, detail?, kind? }] }`, or null when it is not one. */
    fun completions(answer: Any?): List<PluginCompletion>? {
        val items = (answer as? Map<*, *>)?.get("items") as? List<*> ?: return null
        val out = ArrayList<PluginCompletion>()
        for (item in items) {
            if (out.size >= MAX_COMPLETIONS) break
            val m = item as? Map<*, *> ?: continue
            val label = (m["label"] as? String)?.takeIf { it.isNotBlank() && it.length <= MAX_LABEL && '\n' !in it } ?: continue
            val insert = (m["insert"] as? String ?: label).takeIf { it.length <= MAX_INSERT } ?: continue
            val detail = (m["detail"] as? String)?.take(MAX_DETAIL)?.replace('\n', ' ')
            val kind = (m["kind"] as? String)?.takeIf { it in KINDS }
            out.add(PluginCompletion(label, insert, detail, kind))
        }
        return out
    }

    /**
     * The suggestions of every answer that fit the letters typed, those that begin with them first, each with the name
     * of the plugin that made it.
     */
    fun matching(answers: List<ProviderAnswer>, prefix: String): List<Pair<String, PluginCompletion>> =
        answers.flatMap { a -> completions(a.answer).orEmpty().map { a.pluginName to it } }
            .filter { (_, c) -> c.label.contains(prefix, ignoreCase = true) || c.insert.startsWith(prefix, ignoreCase = true) }
            .sortedBy { (_, c) -> if (c.label.startsWith(prefix, ignoreCase = true)) 0 else 1 }

    /** The number the protocol of language servers gives a kind of [KINDS], or 0; the list marks them by it. */
    fun kindNumber(kind: String?): Int = when (kind) {
        "text" -> 1
        "method" -> 2
        "function" -> 3
        "constructor" -> 4
        "field" -> 5
        "variable" -> 6
        "class" -> 7
        "interface" -> 8
        "module" -> 9
        "property" -> 10
        "enum" -> 13
        "keyword" -> 14
        "snippet" -> 15
        "constant" -> 21
        "struct" -> 22
        "type" -> 25
        else -> 0
    }

    /** The explanation in an answer `{ text, title? }` (plain words), or null when it is not one. */
    fun hover(answer: Any?): PluginHover? {
        val m = answer as? Map<*, *> ?: return null
        val text = (m["text"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return PluginHover((m["title"] as? String)?.trim()?.take(MAX_TITLE)?.takeIf { it.isNotEmpty() }, text.take(MAX_HOVER))
    }
}

/**
 * Asks several plugins at once and hands over what came back. Use it on the screen's thread. No Android here (unit
 * tested).
 */
class ProviderChain(
    private val clock: HookClock,
    private val logs: PluginLogs,
    private val deadlineMs: Long = DEADLINE_MS,
) {
    fun ask(participants: List<HookParticipant>, hook: Hook, eventFor: (HookParticipant) -> Map<String, Any?>, done: (List<ProviderAnswer>) -> Unit) {
        if (participants.isEmpty()) {
            done(emptyList())
            return
        }
        val answers = arrayOfNulls<ProviderAnswer>(participants.size)
        val settled = BooleanArray(participants.size)
        var left = participants.size
        var over = false
        var cancel: () -> Unit = {}

        fun finish() {
            over = true
            cancel()
            done(answers.filterNotNull())
        }

        cancel = clock.later(deadlineMs) {
            if (over) return@later
            for ((i, who) in participants.withIndex()) {
                if (!settled[i]) logs.add(who.id, LogKind.HOOK, LogLevel.INFO, "Passed over for this time: it did not answer the \"${hook.key}\" hook in $deadlineMs ms.")
            }
            finish()
        }
        for ((i, who) in participants.withIndex()) {
            who.ask(hook, eventFor(who)) { reply ->
                clock.post {
                    if (over || settled[i]) return@post
                    settled[i] = true
                    if (reply != null && !reply.failed && reply.answer != null) answers[i] = ProviderAnswer(who.id, who.name, reply.answer)
                    if (--left == 0) finish()
                }
            }
        }
    }

    companion object {
        const val DEADLINE_MS = 800L
    }
}
