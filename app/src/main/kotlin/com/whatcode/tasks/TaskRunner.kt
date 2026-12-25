package com.whatcode.tasks

import com.whatcode.settings.Tweaks
import com.whatcode.settings.TweakSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.background.BackgroundKeeper
import com.whatcode.lsp.BuiltinJobEnvironment
import com.whatcode.lsp.TermuxJobEnvironment
import com.whatcode.lsp.ensureTerminalServer
import com.whatcode.lsp.followJob
import com.whatcode.lsp.jobEnvironmentFor
import com.whatcode.terminal.BuiltinEnv
import com.whatcode.terminal.JobClient
import com.whatcode.terminal.TerminalHub
import com.whatcode.terminal.TerminalSession

/**
 * The tasks that are running, kept for the whole app: a background one goes on when the screen is left. A background
 * task is a job of the terminal server; a terminal one only has its output read for problems.
 */
object TaskRunner {

    /** The start of a background task's job id, which the list of processes knows it by. */
    const val JOB_PREFIX = "task-"

    /** Printed after a terminal task, so that what is typed later is not read as its output. */
    private const val DONE_MARK = "\u001B]7777;whatcode-task-done\u0007"
    const val AFTER_COMMAND = "printf '\\033]7777;whatcode-task-done\\007'"

    /** One background run. Its fields are written by its own thread and read by the screen. */
    class Run(val key: String, val name: String, private val kept: Int) {
        @Volatile var running = true
        @Volatile var exitCode: Int? = null
        @Volatile var failure: String? = null
        @Volatile var serverId: String? = null
        @Volatile var stopAsked = false
        private val text = StringBuilder()

        fun output(): String = synchronized(text) { text.toString() }

        fun append(more: String) = synchronized(text) {
            text.append(more)
            if (text.length > kept) text.delete(0, text.length - kept)
            Unit
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val runs = LinkedHashMap<String, Run>()

    private fun key(root: String, name: String) = "$root\n$name"

    /** The last background run of the task, running or not. */
    @Synchronized
    fun run(root: String, name: String): Run? = runs[key(root, name)]

    /** Starts [task] of the project at [root] as a job, in [dir]. One that is still running is left alone. */
    @Synchronized
    fun startBackground(context: Context, root: String, task: ProjectTask, dir: String) {
        val key = key(root, task.name)
        if (runs[key]?.running == true) return
        val app = context.applicationContext
        val run = Run(key, task.name, TweakSettings(app)[Tweaks.TASK_OUTPUT])
        runs[key] = run
        TaskProblemList.shared.clear(task.name)
        Thread({ follow(app, run, root, task, dir) }, "task").apply { isDaemon = true }.start()
    }

    private fun follow(app: Context, run: Run, root: String, task: ProjectTask, dir: String) {
        val matching = ProblemMatching(task.matchers)
        val lines = OutputLines()
        fun read(found: List<String>) {
            for (line in found) matching.feed(line)?.let { TaskProblemList.shared.add(task.name, dir, it) }
        }
        try {
            ensureTerminalServer()
            val environment = jobEnvironmentFor(
                TerminalHub.settings.backend,
                BuiltinJobEnvironment({ BuiltinEnv.proot(app) }, { BuiltinEnv.hostEnv() }),
                TermuxJobEnvironment(),
            )
            val client = JobClient({ TerminalHub.currentEndpoint() })
            val spec = environment.spec(
                id = JOB_PREFIX + System.currentTimeMillis(), kind = "other", name = task.name, belongsTo = root,
                command = environment.shell("exec 2>&1\n" + task.command), cwd = dir, binds = listOf(root),
                leaseSeconds = TweakSettings(app)[Tweaks.TASK_LEASE],
            )
            if (run.stopAsked) return end(app, run)
            val id = client.run(spec)
            run.serverId = id
            BackgroundKeeper.poke()
            if (run.stopAsked) client.stop(id, false)
            followJob(client, id, "task", { Thread.sleep(it) }, TweakSettings(app)[Tweaks.TASK_POLL].toLong(), { chunk ->
                run.append(chunk)
                read(lines.feed(chunk.toByteArray(Charsets.UTF_8)))
            }) { code, failure ->
                run.exitCode = code
                run.failure = failure
            }
            read(lines.finish())
        } catch (e: Exception) {
            run.failure = e.message ?: e.javaClass.simpleName
            ErrorLog.log(app, "Running a task", e)
        }
        end(app, run)
    }

    private fun end(app: Context, run: Run) {
        run.running = false
        BackgroundKeeper.poke()
        val problems = TaskProblemList.shared.count(run.name)
        val message = TaskWords.finished(run.name, run.exitCode, run.failure, run.stopAsked, problems)
        main.post { Toast.makeText(app, message, Toast.LENGTH_LONG).show() }
    }

    /** Stops a background run: politely, and the server ends it by force if it does not go. */
    fun stop(run: Run) {
        run.stopAsked = true
        val id = run.serverId ?: return
        Thread { runCatching { JobClient({ TerminalHub.currentEndpoint() }).stop(id, false) } }.start()
    }

    /** Reads what [session] prints from now on for the problems of [task], until the task's command has ended. */
    fun watchTerminal(session: TerminalSession, task: ProjectTask, dir: String) {
        TaskProblemList.shared.clear(task.name)
        val matching = ProblemMatching(task.matchers)
        val lines = OutputLines()
        var tail = "" // the end of the last piece, as the mark can be cut in two
        session.outputTap = { bytes ->
            for (line in lines.feed(bytes)) matching.feed(line)?.let { TaskProblemList.shared.add(task.name, dir, it) }
            val seen = tail + String(bytes, Charsets.ISO_8859_1)
            if (seen.contains(DONE_MARK)) session.outputTap = null
            tail = seen.takeLast(DONE_MARK.length - 1)
        }
    }
}
