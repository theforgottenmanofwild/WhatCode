package com.whatcode.tasks

import android.app.Activity
import android.graphics.Typeface
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.files.Workspace
import com.whatcode.palette.Command
import com.whatcode.plugins.PluginContributions
import com.whatcode.plugins.TaskEntry
import com.whatcode.run.RunController
import com.whatcode.ui.AppTheme
import java.io.File

/**
 * The screen's side of the project's tasks: reading and making the tasks file, running a task, and showing what a
 * background one printed.
 */
class TaskController(
    private val activity: Activity,
    private val workspace: Workspace,
    private val runner: RunController,
    private val open: (Uri) -> Unit,
    private val showProblemList: () -> Unit,
    /** Runs the block once the person allows the tasks of that plugin, asking on first use. */
    private val allowPluginTask: (plugin: String, then: () -> Unit) -> Unit,
) {
    /** The tasks plugins bring, for a folder that can run tasks. */
    fun pluginTasks(): List<TaskEntry> = if (root() == null) emptyList() else PluginContributions.current.tasks

    fun run(entry: TaskEntry) {
        if (entry.approved) run(entry.task) else allowPluginTask(entry.plugin) { run(entry.task) }
    }

    /** The open folder's path when it can have tasks: a folder of this phone that the terminal can reach. */
    fun root(): String? = workspace.localPath?.takeIf { workspace.hasFolder && workspace.canSearch }?.trimEnd('/')

    private fun fileUri(): Uri? {
        val id = workspace.rootId ?: return null
        val entry = workspace.listChildren(id).firstOrNull { !it.isDir && it.name == TasksFile.NAME } ?: return null
        return workspace.uriFor(entry.id)
    }

    /** The project's tasks; null when it has no tasks file (or no folder that can have one). */
    fun load(): ParsedTasks? {
        if (root() == null) return null
        return try {
            val uri = fileUri() ?: return null
            val bytes = activity.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(TasksFile.MAX_BYTES + 1)
                var n = 0
                while (n < buffer.size) {
                    val read = input.read(buffer, n, buffer.size - n)
                    if (read < 0) break
                    n += read
                }
                buffer.copyOf(n)
            } ?: return null
            if (bytes.size > TasksFile.MAX_BYTES) ParsedTasks(emptyList(), "The file is too big.")
            else TasksFile.parse(String(bytes, Charsets.UTF_8))
        } catch (e: Exception) {
            ErrorLog.log(activity, "Reading the tasks file", e)
            ParsedTasks(emptyList(), "The file could not be read.")
        }
    }

    /** Opens the tasks file in the editor, making it with examples first when there is none. */
    fun edit() {
        try {
            val id = workspace.rootId ?: return
            var uri = fileUri()
            if (uri == null) {
                // A folder of the phone is named by its path; a picked folder by a document id.
                uri = if (id.startsWith("/")) {
                    Uri.fromFile(File(id, TasksFile.NAME).apply { writeText(TasksFile.TEMPLATE) })
                } else {
                    val tree = workspace.uriFor(id) ?: error("The folder has no address")
                    val cr = activity.contentResolver
                    val made = DocumentsContract.createDocument(cr, tree, "application/octet-stream", TasksFile.NAME)
                        ?: error("The file could not be made")
                    (cr.openOutputStream(made, "wt") ?: error("The file could not be written")).use {
                        it.write(TasksFile.TEMPLATE.toByteArray())
                    }
                    made
                }
            }
            open(uri)
        } catch (e: Exception) {
            ErrorLog.log(activity, "Making the tasks file", e)
            toast("The tasks file could not be opened: ${e.message}")
        }
    }

    fun isRunning(task: ProjectTask): Boolean = root()?.let { TaskRunner.run(it, task.name)?.running } == true

    fun hasOutput(task: ProjectTask): Boolean = root()?.let { TaskRunner.run(it, task.name) } != null

    fun problemCount(): Int = TaskProblemList.shared.listed().size

    fun showProblems() = showProblemList()

    /** Runs [task]; for a background task that is running already, shows it instead. */
    fun run(task: ProjectTask) {
        val root = root() ?: return
        if (isRunning(task)) return showOutput(task)
        val dir = if (task.cwd.isEmpty()) root else "$root/${task.cwd}"
        if (task.background) {
            runner.whenReady {
                TaskRunner.startBackground(activity, root, task, dir)
                toast("Task \"${task.name}\" started in the background")
            }
        } else {
            val plain = task.command.trimEnd()
            // A command that ends in & or ; cannot have another after it; its tab is then read until the next run.
            val after = if (plain.endsWith("&") || plain.endsWith(";")) "" else TaskRunner.AFTER_COMMAND
            runner.runTerminal(dir, task.command, after) { TaskRunner.watchTerminal(it, task, dir) }
        }
    }

    /** What a background task has printed so far, with a button to stop it while it runs. */
    fun showOutput(task: ProjectTask) {
        val run = root()?.let { TaskRunner.run(it, task.name) } ?: return
        val palette = AppTheme.palette(activity)
        val pad = (16 * activity.resources.displayMetrics.density).toInt()
        val text = TextView(activity).apply {
            this.text = run.output().takeLast(SHOWN).split('\n').joinToString("\n") { OutputLines.clean(it) }.ifEmpty { run.failure ?: "Nothing printed yet." }
            setTextColor(palette.text)
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextIsSelectable(true)
            setPadding(pad, pad / 2, pad, 0)
        }
        val scroll = ScrollView(activity).apply { addView(text) }
        val builder = AppTheme.dialogBuilder(activity)
            .setTitle(task.name + if (run.running) " (running)" else "")
            .setView(scroll)
            .setPositiveButton("Close", null)
        if (run.running) builder.setNegativeButton("Stop") { _, _ -> TaskRunner.stop(run) }
        if (TaskProblemList.shared.count(task.name) > 0) builder.setNeutralButton("Problems") { _, _ -> showProblemList() }
        builder.show().also { AppTheme.styleDialog(it, activity) }
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    /** The palette's commands for the tasks. */
    fun commands(): List<Command> = buildList {
        if (root() == null) return@buildList
        val tasks = load()?.tasks.orEmpty()
        for (task in tasks) add(Command("task.run.${task.name}", "Run task: ${task.name}") { run(task) })
        for (e in pluginTasks()) {
            add(Command("task.plugin.${e.plugin}.${e.task.name}", "Run task: ${e.task.name}") { run(e) })
            if (e.task.background && hasOutput(e.task)) add(Command("task.pluginoutput.${e.plugin}.${e.task.name}", "Task output: ${e.task.name}") { showOutput(e.task) })
        }
        for (task in tasks) {
            if (task.background && hasOutput(task)) add(Command("task.output.${task.name}", "Task output: ${task.name}") { showOutput(task) })
        }
        add(Command("task.edit", "Edit the project's tasks") { edit() })
        if (problemCount() > 0) add(Command("task.problems", "Problems from tasks") { showProblemList() })
    }

    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

    private companion object {
        const val SHOWN = 20_000
    }
}
