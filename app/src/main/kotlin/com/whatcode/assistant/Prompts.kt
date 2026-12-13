package com.whatcode.assistant

import com.whatcode.lsp.Problems

/**
 * One request, ready to be sent: the messages, and [notes] that say what was left out. [preview] is the text shown
 * before anything is sent, written from the same messages that the request is made of.
 */
class Prepared(val title: String, val messages: List<ChatMessage>, val notes: List<String> = emptyList()) {

    fun preview(endpoint: Endpoint, model: String): String = buildString {
        append("This is everything that will be sent.\n\n")
        append("To: ").append(endpoint.chatUrl).append('\n')
        append("Model: ").append(model).append('\n')
        append("Your key goes in a header, so it is not shown here.\n")
        for (note in notes) append('\n').append(note).append('\n')
        for (m in messages) {
            append("\n\u2014 ").append(m.role).append(" \u2014\n").append(m.content).append('\n')
        }
    }
}

/** The texts of the three things the assistant does. No Android here (unit tested). */
object Prompts {

    private const val AROUND = 25
    private const val LINE_CAP = 400

    private const val EXPLAIN =
        "You help a developer who is reading code on a phone. Explain the selected code in plain words: what it does and why, " +
            "short and concrete. Mention a bug or a surprise only if you see one. Do not repeat the code back."

    private const val FIX =
        "You help a developer fix a problem that an editor reports in a source file. Say in a sentence or two what causes it, " +
            "then show the corrected lines in a code block. Keep it short. If the lines shown are not enough to be sure, say what else you would need."

    private const val COMMIT =
        "You write git commit messages. Reply with only the message: a first line in the imperative mood, at most 72 characters, " +
            "that says what the change does; then, only if the change needs it, a blank line and a short body. " +
            "No quotes, no code fences, no trailers and no lines about who wrote it."

    fun explain(file: String, selection: String, max: Int): Prepared {
        val clip = Clip.head(selection, max)
        val notes = if (clip.dropped > 0) listOf("The selection is cut: the last ${clip.dropped} characters are not sent.") else emptyList()
        val user = "File: $file\n\nSelected code:\n" + block(clip.text)
        return Prepared("Explain the selection", listOf(ChatMessage("system", EXPLAIN), ChatMessage("user", user)), notes)
    }

    /** [text] is the whole file, [problem] one of its problems (its line and character count from 0). */
    fun fix(file: String, problem: Problems.Listed, text: String, max: Int): Prepared {
        val (first, lines) = window(text, problem.line)
        val shown = lines.mapIndexed { i, l ->
            val n = first + i
            (if (n == problem.line) ">> " else "   ") + (n + 1) + ": " + l
        }.joinToString("\n")
        val clip = Clip.head(shown, max)
        val origin = problem.origin.takeIf { it.isNotEmpty() }?.let { ", $it" } ?: ""
        val user = buildString {
            append("File: ").append(file).append('\n')
            append(Problems.name(problem.severity)).append(origin).append(": ").append(problem.message.trim()).append('\n')
            append("At line ").append(problem.line + 1).append(", column ").append(problem.character + 1).append(" (marked >>).\n\n")
            append("Lines ").append(first + 1).append(" to ").append(first + lines.size).append(" of the file:\n")
            append(block(clip.text))
        }
        val notes = ArrayList<String>()
        notes.add("Only the lines around the problem are sent, not the whole file.")
        if (clip.dropped > 0) notes.add("They are cut: the last ${clip.dropped} characters are not sent.")
        return Prepared("Fix a problem", listOf(ChatMessage("system", FIX), ChatMessage("user", user)), notes)
    }

    /** The message for the staged changes [diff]; null when there are none. */
    fun commit(diff: String, max: Int): Prepared? {
        if (diff.isBlank()) return null
        val clip = Clip.diff(diff, max)
        val notes = ArrayList<String>()
        if (clip.left.isNotEmpty()) {
            val names = clip.left.take(8).joinToString(", ") + if (clip.left.size > 8) " and ${clip.left.size - 8} more" else ""
            notes.add("These files are left out because of the size limit: $names.")
        }
        if (clip.dropped > 0) notes.add("The last file is cut: its last ${clip.dropped} characters are not sent.")
        val user = "Staged changes:\n" + block(clip.text.trimEnd(), "diff")
        return Prepared("Write a commit message", listOf(ChatMessage("system", COMMIT), ChatMessage("user", user)), notes)
    }

    /** [text] in a code block whose fence is longer than any run of backticks inside it. */
    internal fun block(text: String, language: String = ""): String {
        var longest = 0
        var run = 0
        for (c in text) {
            if (c == '`') run++ else run = 0
            if (run > longest) longest = run
        }
        val fence = "`".repeat(maxOf(3, longest + 1))
        return "$fence$language\n$text\n$fence"
    }

    /** The lines from [AROUND] before [line] to [AROUND] after it (counted from 0), cut to [LINE_CAP] characters each, with the number of the first. */
    internal fun window(text: String, line: Int): Pair<Int, List<String>> {
        var start = 0
        var first = 0
        val wanted = maxOf(0, line - AROUND)
        while (first < wanted) {
            val nl = text.indexOf('\n', start)
            if (nl < 0) break
            start = nl + 1
            first++
        }
        val out = ArrayList<String>()
        var at = start
        var n = first
        while (n <= line + AROUND) {
            val nl = text.indexOf('\n', at)
            val end = if (nl < 0) text.length else nl
            out.add(text.substring(at, end).trimEnd('\r').take(LINE_CAP))
            if (nl < 0) break
            at = nl + 1
            n++
            if (at >= text.length) break
        }
        return first to out
    }
}

/** The words a service wrote for a commit, made ready to be put in the message box. */
object CommitText {

    private val TRAILER = Regex("""(?i)^(co-authored-by|signed-off-by|generated-by|reviewed-by):.*""")

    fun clean(answer: String): String {
        var text = answer.trim()
        if (text.startsWith("```")) {
            text = text.removePrefix("```").substringAfter('\n', "").removeSuffix("```").trim()
        }
        val lines = text.lines().filterNot { TRAILER.matches(it.trim()) }.toMutableList()
        if (lines.isNotEmpty()) {
            val first = lines[0].trim().removePrefix("Commit message:").trim()
            lines[0] = if (first.length >= 2 && first.first() == first.last() && first.first() in "\"'`") first.substring(1, first.length - 1) else first
        }
        return lines.joinToString("\n").trim()
    }
}
