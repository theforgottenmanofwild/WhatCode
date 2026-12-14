package com.whatcode.tasks

import com.whatcode.lsp.Json

/**
 * One command saved with a project. [cwd] is a folder inside the project ("" for its top). [background] runs it as a
 * job of the terminal server instead of in the terminal. [matchers] say how its output is turned into problems.
 */
data class ProjectTask(
    val name: String,
    val command: String,
    val cwd: String = "",
    val background: Boolean = false,
    val matchers: List<Matcher> = listOf(Matcher.Auto),
)

/** How a task's output is read for problems. */
sealed class Matcher {
    /** Every built-in one. */
    object Auto : Matcher()

    /** One built-in one, by name; see [ProblemMatching.NAMES]. */
    data class Named(val name: String) : Matcher()

    /** The person's own regular expression; each number is the group that holds that part (0: not given). */
    data class Custom(
        val pattern: String,
        val file: Int,
        val line: Int,
        val column: Int = 0,
        val severity: Int = 0,
        val message: Int = 0,
    ) : Matcher()
}

/** The tasks of a project, or why its file cannot be used. */
class ParsedTasks(val tasks: List<ProjectTask>, val error: String? = null)

/**
 * The tasks file at the top of a project:
 *
 *     { "tasks": [ { "name": "Build", "command": "make", "cwd": "src", "run": "background", "matcher": "gcc" } ] }
 *
 * `run` is `terminal` (the default) or `background`. `matcher` is left out for every built-in one, is a name or a list
 * of names, `"none"`, or an object with `pattern`, `file`, `line` and optionally `column`, `severity` and `message`
 * group numbers. The file comes with the project, so nothing in it is trusted. No Android here (unit tested).
 */
object TasksFile {

    const val NAME = "whatcode.tasks.json"
    const val MAX_BYTES = 64 * 1024
    private const val MAX_TASKS = 50

    val TEMPLATE = """
        {
          "tasks": [
            { "name": "Hello", "command": "echo hello", "run": "terminal" },
            { "name": "Check in the background", "command": "echo done", "cwd": "", "run": "background", "matcher": "gcc" }
          ]
        }
    """.trimIndent() + "\n"

    private class Bad(message: String) : Exception(message)

    fun parse(text: String): ParsedTasks = try {
        val root = try {
            Json.parse(text.removePrefix("\uFEFF"))
        } catch (e: Json.ParseException) {
            throw Bad("It is not valid JSON: ${e.message}")
        }
        val list = (root as? Map<*, *>)?.get("tasks") as? List<*> ?: throw Bad("It needs a list called \"tasks\".")
        tasksOf(list)
    } catch (e: Bad) {
        ParsedTasks(emptyList(), e.message)
    }

    /** The tasks of an already parsed list of task objects, as a plugin's manifest has them. */
    fun fromList(list: List<*>): ParsedTasks = try {
        tasksOf(list)
    } catch (e: Bad) {
        ParsedTasks(emptyList(), e.message)
    }

    private fun tasksOf(list: List<*>): ParsedTasks {
        if (list.size > MAX_TASKS) throw Bad("It has more than $MAX_TASKS tasks.")
        val tasks = list.mapIndexed { i, item -> task(item, i + 1) }
        tasks.groupBy { it.name }.entries.firstOrNull { it.value.size > 1 }?.let { throw Bad("Two tasks are called \"${it.key}\".") }
        return ParsedTasks(tasks)
    }

    private fun task(item: Any?, number: Int): ProjectTask {
        val m = item as? Map<*, *> ?: throw Bad("Task $number is not an object.")
        val name = (m["name"] as? String)?.trim().orEmpty()
        if (name.isEmpty()) throw Bad("Task $number has no \"name\".")
        val command = (m["command"] as? String)?.trim().orEmpty()
        if (command.isEmpty()) throw Bad("\"$name\" has no \"command\".")
        val cwd = (m["cwd"] as? String)?.trim().orEmpty()
        if (cwd.startsWith("/") || cwd.split('/').contains("..")) throw Bad("\"$name\": \"cwd\" must be a folder inside the project.")
        val run = m["run"] ?: "terminal"
        if (run != "terminal" && run != "background") throw Bad("\"$name\": \"run\" is \"terminal\" or \"background\".")
        return ProjectTask(name, command, cwd.trim('/'), run == "background", matchers(m["matcher"], name))
    }

    private fun matchers(value: Any?, task: String): List<Matcher> = when (value) {
        null -> listOf(Matcher.Auto)
        is List<*> -> value.flatMap { matchers(it ?: "none", task) }
        "none" -> emptyList()
        "auto" -> listOf(Matcher.Auto)
        is String -> {
            if (value !in ProblemMatching.NAMES) throw Bad("\"$task\": there is no matcher \"$value\".")
            listOf(Matcher.Named(value))
        }
        is Map<*, *> -> listOf(custom(value, task))
        else -> throw Bad("\"$task\": \"matcher\" is not understood.")
    }

    private fun custom(m: Map<*, *>, task: String): Matcher {
        val pattern = m["pattern"] as? String ?: throw Bad("\"$task\": the matcher has no \"pattern\".")
        val groups = try {
            java.util.regex.Pattern.compile(pattern).matcher("").groupCount()
        } catch (_: java.util.regex.PatternSyntaxException) {
            throw Bad("\"$task\": the matcher's pattern is not a valid regular expression.")
        }
        fun group(key: String, needed: Boolean): Int {
            val n = (m[key] as? Number)?.toInt() ?: if (needed) throw Bad("\"$task\": the matcher needs \"$key\".") else 0
            if (n < 0 || n > groups || (needed && n == 0)) throw Bad("\"$task\": the pattern has no group $n for \"$key\".")
            return n
        }
        return Matcher.Custom(pattern, group("file", true), group("line", true), group("column", false), group("severity", false), group("message", false))
    }
}
