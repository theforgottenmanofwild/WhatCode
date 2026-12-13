package com.whatcode.run

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.editor.PreviewActivity
import com.whatcode.settings.ValueStore
import com.whatcode.terminal.TerminalSession
import com.whatcode.ui.AppTheme
import java.io.File

/** The commands Run remembers, kept in the app's preferences. */
fun runStore(context: Context): RunStore {
    val prefs = context.applicationContext.getSharedPreferences("run", Context.MODE_PRIVATE)
    return RunStore(object : ValueStore {
        override fun get(key: String): Any? = prefs.all[key]
        override fun put(key: String, value: Any?) {
            prefs.edit().apply { if (value == null) remove(key) else putString(key, value.toString()) }.apply()
        }
    })
}

/** The files of the phone, as the planner sees them. Only the start of a file is read. */
object DiskFiles : ProjectFiles {
    override fun names(dir: String): Set<String>? = File(dir).list()?.toSet()

    override fun read(path: String): String? = try {
        File(path).takeIf { it.isFile }?.inputStream()?.use { input ->
            val buffer = ByteArray(256 * 1024)
            val n = input.read(buffer)
            if (n <= 0) "" else String(buffer, 0, n, Charsets.UTF_8)
        }
    } catch (_: Exception) {
        null
    }
}

/**
 * The Run button: works out what to do for the open file with [RunPlanner], then shows it in the preview or the web
 * view, or runs a command in the terminal. A command is shown to the person once per project (or per file, for a
 * single file) and the answer is remembered; long-pressing Run asks again.
 */
class RunController(private val activity: Activity, private val host: Host) {

    interface Host {
        /** The name of the open tab. */
        fun fileName(): String

        /** True when the open tab has a file (it may still not be on the phone's storage). */
        fun hasFile(): Boolean

        /** The open file's path on the phone's storage, when it has one the terminal can reach. */
        fun filePath(): String?

        /** The path of the folder opened in the sidebar, if any. */
        fun workspacePath(): String?

        /** The text of the open tab. */
        fun text(): String

        /** Whether JavaScript runs in the Markdown and HTML preview (Settings). */
        fun previewJavascript(): Boolean

        /** Saves the open tab's changes, then does [then]. Nothing is done if saving fails or needs an answer. */
        fun saveThen(then: () -> Unit)

        /** Whether the terminal is on in Settings. */
        fun terminalOn(): Boolean

        /** Runs [command] in [dir] in the terminal, opening it under the editor, then [after], and hands its tab to [started]. */
        fun runInTerminal(dir: String, command: String, after: String, started: (TerminalSession) -> Unit)

        /** Opens Settings > Tools > Terminal. */
        fun openTerminalSettings()
    }

    /** What the sidebar shows: what Run does now, and the project's other tools. */
    class Tools(val runLabel: String, val dir: String?, val tasks: List<Task>)

    val store = runStore(activity)
    private val ui = Handler(Looper.getMainLooper())

    private fun alive() = !activity.isFinishing && !activity.isDestroyed

    private fun plan(done: (RunPlan) -> Unit) {
        val name = host.fileName()
        val path = host.filePath()
        val workspace = host.workspacePath()
        Thread {
            val plan = try {
                RunPlanner.plan(name, path, if (path != null) DiskFiles else null, workspace)
            } catch (_: Exception) {
                val dir = path?.substringBeforeLast('/', "")?.ifEmpty { "/" }
                if (dir != null) RunPlan.Ask(dir, "I cannot tell how to run this file.", dir, emptyList()) else RunPlan.NeedsSave
            }
            ui.post { if (alive()) done(plan) }
        }.start()
    }

    /** Runs the open file. With [change], the command is asked for again even when one is remembered. */
    fun run(change: Boolean = false) {
        plan { p ->
            when (p) {
                is RunPlan.Preview -> PreviewActivity.launch(
                    activity, host.fileName(), host.text(), p.kind != RunPlan.Kind.MARKDOWN && host.previewJavascript(),
                )
                is RunPlan.Site -> host.saveThen { WebViewActivity.openSite(activity, p.root, p.relative, host.fileName()) }
                is RunPlan.Command -> {
                    val saved = store.get(p.key)
                    if (saved != null && !change) start(p.dir, saved)
                    else ask(p.dir, saved ?: p.command, p.why, p.key, p.tasks, single = p.key != p.dir)
                }
                is RunPlan.Ask -> {
                    val saved = store.get(p.key)
                    if (saved != null && !change) start(p.dir, saved)
                    else ask(p.dir, saved.orEmpty(), p.why + " Type the command that runs it.", p.key, p.tasks, single = false)
                }
                RunPlan.NeedsSave -> toast(
                    if (host.hasFile()) "This file is not in a folder on the phone's storage, so it cannot be run. " +
                        "Open it from the file explorer or an opened folder."
                    else "Save the file first, so it can be run.",
                )
            }
        }
    }

    /** What Run would do and the project's tools, for the sidebar. */
    fun tools(done: (Tools) -> Unit) {
        plan { p ->
            done(
                when (p) {
                    is RunPlan.Preview -> Tools("Show the preview", null, emptyList())
                    is RunPlan.Site -> Tools("Open in the web view", null, emptyList())
                    is RunPlan.Command -> Tools(store.get(p.key) ?: p.command, p.dir, p.tasks)
                    is RunPlan.Ask -> Tools(store.get(p.key) ?: "Choose a command", p.dir, p.tasks)
                    RunPlan.NeedsSave -> Tools("Save the file first", null, emptyList())
                },
            )
        }
    }

    /** Runs one of the project's tools once; it is not remembered. */
    fun runTask(dir: String, task: Task) = start(dir, task.command)

    /** Like [runTask], for a saved task of the project: [after] is typed behind the command. */
    fun runTerminal(dir: String, command: String, after: String, started: (TerminalSession) -> Unit) =
        whenReady { host.runInTerminal(dir, command, after, started) }

    private fun start(dir: String, command: String) = whenReady { host.runInTerminal(dir, command, "") {} }

    /** Does [then] once the terminal is known to be on and the open file is saved. */
    fun whenReady(then: () -> Unit) {
        if (!host.terminalOn()) {
            AppTheme.dialogBuilder(activity)
                .setTitle("The terminal is off")
                .setMessage("Run starts programs in the terminal, which is turned off in Settings > Tools > Terminal.")
                .setPositiveButton("Open settings") { _, _ -> host.openTerminalSettings() }
                .setNegativeButton("Cancel", null)
                .show().also { AppTheme.styleDialog(it, activity) }
            return
        }
        host.saveThen(then)
    }

    // ------------------------------------------------------------------ the question

    private fun ask(dir: String, command: String, why: String, key: String, tasks: List<Task>, single: Boolean) {
        val palette = AppTheme.palette(activity)
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(6), dp(22), 0)
        }
        column.addView(TextView(activity).apply {
            text = why
            setTextColor(palette.text)
            textSize = 14f
        })
        column.addView(TextView(activity).apply {
            text = "In ${shortPath(dir)}"
            setTextColor(palette.muted)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(8), 0, dp(4))
        })
        val input = EditText(activity).apply {
            setText(command)
            hint = "A command, e.g. npm run dev"
            typeface = Typeface.MONOSPACE
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 4
            setSelection(text.length)
        }
        column.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val remember = CheckBox(activity).apply {
            text = if (single) "Don't ask again for this file" else "Don't ask again for this project"
            setTextColor(palette.text)
            isChecked = true
            buttonTintList = AppTheme.switchTint(palette)
        }
        column.addView(remember)
        column.addView(TextView(activity).apply {
            text = "Long-press Run to change it later."
            setTextColor(palette.muted)
            textSize = 12f
        })

        var dialog: AlertDialog? = null
        if (tasks.isNotEmpty()) {
            column.addView(TextView(activity).apply {
                text = "Or run a tool once"
                setTextColor(palette.muted)
                textSize = 12f
                setPadding(0, dp(14), 0, dp(6))
            })
            val chips = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            for (task in tasks) {
                chips.addView(
                    TextView(activity).apply {
                        text = task.label
                        setTextColor(palette.text)
                        textSize = 13f
                        gravity = Gravity.CENTER
                        setPadding(dp(14), 0, dp(14), 0)
                        background = AppTheme.rounded(activity, palette.accentSoft, 16f)
                        contentDescription = "${task.label}: ${task.command}"
                        setOnClickListener {
                            dialog?.dismiss()
                            start(dir, task.command)
                        }
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)).apply { marginEnd = dp(8) },
                )
            }
            column.addView(HorizontalScrollView(activity).apply {
                isHorizontalScrollBarEnabled = false
                addView(chips)
            })
        }

        val scroll = ScrollView(activity).apply { addView(column) }
        val d = AppTheme.dialogBuilder(activity)
            .setTitle("Run ${host.fileName()}")
            .setView(scroll)
            .setPositiveButton("Run", null)
            .setNegativeButton("Cancel", null)
            .apply { if (store.get(key) != null) setNeutralButton("Forget", null) }
            .create()
        dialog = d
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.show()
        AppTheme.styleDialog(d, activity)
        // The buttons must not close the dialog when there is no command, so their clicks are set after show().
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val line = ShellQuote.oneLine(input.text.toString())
            if (line.isEmpty()) {
                input.error = "Type a command"
                return@setOnClickListener
            }
            d.dismiss()
            if (remember.isChecked) store.set(key, line) else store.forget(key)
            start(dir, line)
        }
        d.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            store.forget(key)
            d.dismiss()
            toast("Run will ask again next time")
        }
    }

    private fun shortPath(path: String): String = path.removePrefix("/storage/emulated/0").ifEmpty { "/" }.let {
        if (path.startsWith("/storage/emulated/0")) "Internal storage$it" else it
    }

    private fun toast(msg: String) = Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()
}
