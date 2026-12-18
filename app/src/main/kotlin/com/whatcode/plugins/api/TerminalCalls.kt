package com.whatcode.plugins.api

import com.whatcode.plugins.PermissionCatalog
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** What one command came to. [exit] is null when it was stopped or never ended; [failed] says why it could not run at all. */
class TermRun(
    val exit: Int?,
    val output: String,
    val truncated: Boolean = false,
    val timedOut: Boolean = false,
    val failed: String? = null,
)

/**
 * Runs one program in the terminal environment, without a shell. Returns a way to stop it; [done] is called once, on
 * any thread, and the program is stopped when it takes longer than [timeoutMs].
 */
interface TerminalSurface {
    fun run(cwd: String, argv: List<String>, timeoutMs: Long, maxBytes: Int, done: (TermRun) -> Unit): () -> Unit
}

/**
 * `whatcode.terminal.run`. A plugin names a program and its arguments, never a command line: nothing is read by a
 * shell, so a word cannot become two commands, and the environment is the terminal's own (a plugin cannot set
 * variables such as `LD_PRELOAD`). The list of programs in the manifest is not what protects the person, because a
 * program such as `sh`, `node` or `python` runs whatever it is given; what does is that the full command is shown in a
 * question that the person answers before every single run. No Android here (unit tested).
 */
object TerminalCalls {

    const val PERMISSION = "terminal.run"

    const val MAX_ARGS = 100
    const val MAX_ARG = 4_000
    const val MAX_TOTAL = 8_000
    const val DEFAULT_TIMEOUT_MS = 60_000L
    const val MAX_TIMEOUT_MS = 600_000L
    const val MAX_OUTPUT = 64 * 1024

    fun handles(method: String) = method == "terminal.run"

    /** What to run, the question to ask first, and how to read the answer. */
    class Plan(
        val cwd: String,
        val argv: List<String>,
        val timeoutMs: Long,
        val confirm: String,
        val shape: (TermRun) -> ApiResult,
    )

    class Planned(val plan: Plan?, val error: ApiResult.Err?)

    private fun fail(error: ApiResult.Err) = Planned(null, error)

    /**
     * [root] is the open project's folder, or null; [closed] is the app's own folder, which is never reached;
     * [covered] tells whether the manifest's list holds the program.
     */
    fun plan(args: Any?, root: String?, closed: File, covered: (String) -> Boolean): Planned {
        val map = args as? Map<*, *> ?: return fail(ApiResult.invalid("Give the program to run."))
        val program = map["program"] as? String ?: return fail(ApiResult.invalid("\"program\" must be the name of a program."))
        if (program == PermissionCatalog.STAR_PROGRAM || !PermissionCatalog.validProgram(program)) {
            return fail(ApiResult.invalid("\"program\" is a program's name only, with no folder."))
        }
        if (!covered(program)) {
            return fail(ApiResult.denied(PERMISSION, "The plugin did not list the program \"$program\" in its plugin.json."))
        }
        val list = when (val a = map["args"]) {
            null -> emptyList<Any?>()
            is List<*> -> a
            else -> return fail(ApiResult.invalid("\"args\" must be a list of texts."))
        }
        if (list.size > MAX_ARGS) return fail(ApiResult.invalid("At most $MAX_ARGS arguments."))
        var total = program.length
        val words = ArrayList<String>()
        for (item in list) {
            val word = item as? String ?: return fail(ApiResult.invalid("Every argument is text."))
            if (word.length > MAX_ARG || '\u0000' in word) return fail(ApiResult.invalid("An argument is at most $MAX_ARG characters, with no null character."))
            total += word.length + 1
            words.add(word)
        }
        if (total > MAX_TOTAL) return fail(ApiResult.invalid("The command is longer than $MAX_TOTAL characters."))
        val timeout = when (val t = map["timeoutMs"]) {
            null -> DEFAULT_TIMEOUT_MS
            is Long -> t
            is Int -> t.toLong()
            is Double -> if (t.isFinite() && t == Math.floor(t)) t.toLong() else return fail(ApiResult.invalid("\"timeoutMs\" is a whole number."))
            else -> return fail(ApiResult.invalid("\"timeoutMs\" is a whole number."))
        }
        if (timeout !in 1_000..MAX_TIMEOUT_MS) return fail(ApiResult.invalid("\"timeoutMs\" is from 1000 to $MAX_TIMEOUT_MS."))
        val folder = folder(map["cwd"], root, closed)
        val where = folder.path ?: return fail(folder.error!!)
        val argv = listOf(program) + words
        val name = File(root!!).name.ifEmpty { root }
        val shown = if (map["cwd"] == null || (map["cwd"] as? String).isNullOrBlank()) "\"$name\"" else "\"${(map["cwd"] as String).trim()}\" in \"$name\""
        val question = "Run this command in $shown?\n\n" + display(argv) +
            "\n\nIt runs in the terminal environment and can do anything you can do there: read, change or delete your files and use the internet. " +
            "Run it only if you know what it does."
        return Planned(Plan(where, argv, timeout, question) { run -> shape(run) }, null)
    }

    private class Folder(val path: String?, val error: ApiResult.Err?)

    /** The folder to run in: the project's own, or one inside it that is not reached through a link or Git's folder. */
    private fun folder(value: Any?, root: String?, closed: File): Folder {
        if (root == null) return Folder(null, ApiResult.Err(ApiError.UNAVAILABLE, "Open a folder of this phone first. Termux and server folders cannot be reached."))
        val top = try {
            File(root).toPath().toRealPath()
        } catch (e: Exception) {
            return Folder(null, ApiResult.Err(ApiError.UNAVAILABLE, "The project's folder could not be reached."))
        }
        if (value == null || (value is String && value.isBlank())) return Folder(top.toString(), null)
        if (value !is String) return Folder(null, ApiResult.invalid("\"cwd\" must be text."))
        val found = FileCalls.inside(PERMISSION, value, root, closed)
        found.error?.let { return Folder(null, it) }
        val dir = top.resolve(found.path!!)
        // The name was checked part by part; the folder itself must be a real folder, not a link to one.
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return Folder(null, ApiResult.invalid("There is no folder of that name."))
        return Folder(dir.toString(), null)
    }

    /** The answer for a run that ended. */
    fun shape(run: TermRun): ApiResult {
        run.failed?.let { return ApiResult.Err(ApiError.UNAVAILABLE, "The command could not be run: ${it.take(500)}") }
        return ApiResult.Ok(
            linkedMapOf(
                "exit" to run.exit?.toLong(), "output" to run.output, "truncated" to run.truncated, "timedOut" to run.timedOut,
            ),
        )
    }

    // ------------------------------------------------------------------ showing the command

    private fun plainWord(s: String) = s.isNotEmpty() && s.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "_@%+=:,./-" }

    /** A character that would hide or change what is read: a control, or one that changes the direction or has no width. */
    private fun hidden(c: Char) = c < ' ' || c == '\u007F' || c in '\u0080'..'\u009F' || c in '\u200B'..'\u200F' ||
        c in '\u202A'..'\u202E' || c in '\u2060'..'\u206F' || c == '\uFEFF' || c == '\u2028' || c == '\u2029'

    private fun quote(word: String): String {
        if (plainWord(word)) return word
        if (word.none(::hidden)) return "'" + word.replace("'", "'\\''") + "'"
        val out = StringBuilder("$'")
        for (c in word) {
            when {
                c == '\n' -> out.append("\\n")
                c == '\t' -> out.append("\\t")
                c == '\\' -> out.append("\\\\")
                c == '\'' -> out.append("\\'")
                hidden(c) -> out.append("\\u").append(String.format("%04x", c.code))
                else -> out.append(c)
            }
        }
        return out.append('\'').toString()
    }

    /** The command as one line a shell would read back as the same words, with anything unseen written out. */
    fun display(argv: List<String>): String = "$ " + argv.joinToString(" ") { quote(it) }
}
