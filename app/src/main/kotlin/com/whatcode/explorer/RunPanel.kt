package com.whatcode.explorer

import android.app.Activity
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.tasks.TaskController
import com.whatcode.tasks.TasksFile
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Badges
import com.whatcode.ui.Loading

/**
 * The sidebar's Run and terminal panel: run the open file, change its command, open the terminal, and the tools the
 * project offers (install, build, test...). Each tool runs once in the terminal, which is where anything else is done.
 */
internal class RunPanel(
    private val activity: Activity,
    private val palette: AppTheme.Palette,
    private val host: SidebarHost,
    private val close: () -> Unit,
) {
    val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 0, 0, dp(16))
    }

    /** Counts the renders, so that a slow answer for an older file is dropped. */
    private var serial = 0

    init {
        view.addView(
            TextView(activity).apply {
                text = "Run and terminal"
                setTextColor(palette.text)
                textSize = 16f
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(14), 0)
                setBackgroundColor(palette.surface)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)),
        )
        view.addView(ScrollView(activity).apply { addView(content) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    fun render() {
        val mine = ++serial
        content.removeAllViews()

        section("RUN")
        val runRow = row("Run", "Working it out…", mono = true) { host.runFile(false) }
        row("Change the run command", null) { host.runFile(true) }

        val terminal = host.terminalEnabled()
        section("TERMINAL")
        if (terminal) {
            row("Open the terminal panel", "Under the editor") { host.openTerminalPanel() }
            row("Open the terminal screen", null) { host.showTerminal() }
            row("New terminal tab", "In the open file's folder") { host.newTerminalTab() }
        } else {
            note("The terminal is off. Turn it on to run commands and the tools below.")
            row("Settings", null) { host.explorerAction(ExplorerAction.SETTINGS) }
        }

        renderTasks(host.tasks())

        section("PROJECT TOOLS")
        val tools = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        content.addView(tools)
        tools.addView(Loading.row(activity, palette, "Looking at the project…"))
        note("Anything else, like installing packages, git or your own scripts, is typed in the terminal.")

        host.runTools { found ->
            if (mine != serial) return@runTools
            (runRow.getChildAt(1) as TextView).text = found.runLabel
            tools.removeAllViews()
            val dir = found.dir
            if (dir == null || found.tasks.isEmpty()) {
                tools.addView(noteView("No tools found for this file's project."))
                return@runTools
            }
            for (task in found.tasks) {
                tools.addView(rowView(task.label, task.command, mono = true) { host.runTask(dir, task) })
            }
        }
    }

    /** The commands saved with the project, and what the last runs left. */
    private fun renderTasks(tasks: TaskController) {
        if (tasks.root() == null) return
        section("TASKS")
        val parsed = tasks.load()
        parsed?.error?.let { note("${TasksFile.NAME}: $it") }
        for (task in parsed?.tasks.orEmpty()) {
            val title = when {
                tasks.isRunning(task) -> running(task.name)
                task.background -> "${task.name}  ·  background"
                else -> task.name
            }
            row(title, task.command, mono = true) { tasks.run(task) }
            if (task.background && !tasks.isRunning(task) && tasks.hasOutput(task)) {
                row("Output of ${task.name}", null) { tasks.showOutput(task) }
            }
        }
        for (entry in tasks.pluginTasks()) {
            val task = entry.task
            val title = if (tasks.isRunning(task)) running(task.name) else task.name
            row(title, task.command, mono = true) { tasks.run(entry) }
            if (task.background && !tasks.isRunning(task) && tasks.hasOutput(task)) row("Output of ${task.name}", null) { tasks.showOutput(task) }
        }
        val problems = tasks.problemCount()
        if (problems > 0) row("Problems from tasks ($problems)", null) { tasks.showProblems() }
        row(if (parsed == null) "Create a tasks file" else "Edit tasks", TasksFile.NAME) { tasks.edit() }
    }

    /** A task's name with a "running" pill; the row itself opens what it prints. */
    private fun running(name: String): CharSequence =
        Badges.pill(name, "running", palette.accent, palette.onAccent, activity.resources.displayMetrics.density)

    private fun section(title: String) {
        content.addView(TextView(activity).apply {
            text = title
            setTextColor(palette.accent)
            textSize = 11f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
            setPadding(dp(14), dp(16), dp(14), dp(6))
        })
    }

    private fun noteView(text: String) = TextView(activity).apply {
        this.text = text
        setTextColor(palette.muted)
        textSize = 12f
        setPadding(dp(14), dp(6), dp(14), dp(6))
    }

    private fun note(text: String) {
        content.addView(noteView(text))
    }

    private fun row(title: CharSequence, subtitle: String?, mono: Boolean = false, tap: () -> Unit): LinearLayout =
        rowView(title, subtitle, mono, tap).also { content.addView(it) }

    private fun rowView(title: CharSequence, subtitle: String?, mono: Boolean = false, tap: () -> Unit): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = AppTheme.pressable(activity, palette.background, palette.ripple, 0f)
            addView(TextView(activity).apply {
                text = title
                setTextColor(palette.text)
                textSize = 15f
            })
            addView(TextView(activity).apply {
                text = subtitle.orEmpty()
                setTextColor(palette.muted)
                textSize = 12f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                if (mono) typeface = Typeface.MONOSPACE
                visibility = if (subtitle == null) View.GONE else View.VISIBLE
            })
            setOnClickListener {
                close()
                tap()
            }
        }
}
