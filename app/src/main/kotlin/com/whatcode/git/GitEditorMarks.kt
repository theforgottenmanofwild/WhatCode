package com.whatcode.git

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.editor.LineDiff
import com.whatcode.editor.TextEdit
import com.whatcode.terminal.TerminalHub
import com.whatcode.ui.AppTheme
import java.util.concurrent.Executors

/**
 * Keeps the editor's change bars: reads the open file as the last commit has it, compares it with the text in the
 * editor as it is typed, and shows what a bar stands for, with a way to put the committed lines back. Nothing happens
 * until the connection to Termux is there, and nothing is said when a file is not in a repository.
 */
class GitEditorMarks(private val activity: Activity, private val host: Host) {

    interface Host {
        /** The open file as Termux sees it, or null for a file git cannot reach. */
        fun path(): String?

        fun text(): CharSequence

        /** False when the file is read in an encoding git's text would not match, or can't be changed. */
        fun comparable(): Boolean

        fun editable(): Boolean

        fun show(marks: List<GitMark>)

        fun apply(edit: TextEdit)

        /** Opens [content] as a read-only file in the editor. */
        fun openText(name: String, content: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor { Thread(it, "git-marks").apply { isDaemon = true } }

    /** The file [base] belongs to, and its committed text, or null when there is none to compare with. */
    private var basePath: String? = null
    private var base: String? = null
    private var marks: List<GitMark> = emptyList()
    private var serial = 0
    private val later = Runnable { compare() }

    private fun alive() = !activity.isFinishing && !activity.isDestroyed

    private fun connected() = TerminalHub.settings.enabled && TerminalHub.currentEndpoint() != null

    /** Reads the committed text again: another file shows, or a commit, a pull or the like may have happened. */
    fun refresh() {
        val path = host.path()
        val mine = ++serial
        if (path != basePath) {
            base = null
            basePath = path
            publish(emptyList())
        }
        if (path == null || !enabled(activity) || !connected() || !host.comparable() || host.text().length > MAX_CHARS) {
            base = null
            publish(emptyList())
            return
        }
        read(path) { text, _ ->
            if (mine != serial) return@read
            base = text
            compare()
        }
    }

    /** The text of the editor changed. */
    fun textChanged() {
        if (base == null) return
        main.removeCallbacks(later)
        main.postDelayed(later, DELAY_MS)
    }

    fun stop() {
        serial++
        main.removeCallbacks(later)
        work.shutdown()
    }

    private fun read(path: String, done: (String?, String) -> Unit) {
        val folder = path.substringBeforeLast('/').ifEmpty { "/" }
        val name = path.substringAfterLast('/')
        GitRepo(folder).exec(GitCommands.showAtHead(name), GitRunOptions(maxBytes = MAX_BYTES)) { r ->
            if (!alive()) return@exec
            when (r) {
                is GitResult.Failed -> done(null, r.failure.words())
                is GitResult.Ok -> {
                    val o = r.value
                    when {
                        !o.ok -> done(null, o.message())
                        o.truncated -> done(null, "The file is too large to compare.")
                        else -> done(o.out.removePrefix("\uFEFF"), "")
                    }
                }
            }
        }
    }

    private fun compare() {
        val committed = base ?: return publish(emptyList())
        if (work.isShutdown) return
        val now = host.text()
        if (now.length > MAX_CHARS) return publish(emptyList())
        val text = now.toString()
        val mine = serial
        work.execute {
            val found = GitMarkers.compute(committed, text)
            main.post { if (mine == serial && alive()) publish(found) }
        }
    }

    private fun publish(found: List<GitMark>) {
        marks = found
        host.show(found)
    }

    /** Shows what changed at line [line] (from 0). False when nothing did. */
    fun peek(line: Int): Boolean {
        val committed = base ?: return false
        val text = host.text().toString()
        // The marks on screen can be a moment behind the typing, so they are worked out for the text as it is now.
        val now = GitMarkers.compute(committed, text)
        publish(now)
        val lines = text.split('\n')
        val mark = GitMarkers.at(now, line, lines.size) ?: return false
        val p = AppTheme.palette(activity)
        val shown = SpannableStringBuilder()
        fun add(sign: String, body: List<String>, color: Int) {
            for (l in body.take(PEEK_LINES)) {
                val start = shown.length
                shown.append(sign).append(l.removeSuffix("\r")).append('\n')
                shown.setSpan(BackgroundColorSpan(color), start, shown.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (body.size > PEEK_LINES) shown.append("\u2026 ${body.size - PEEK_LINES} more lines\n")
        }
        add("- ", GitMarkers.baseLines(committed, mark), 0x55F85149)
        add("+ ", lines.subList(mark.start.coerceAtMost(lines.size), (mark.start + mark.count).coerceAtMost(lines.size)), 0x553FB950)
        val view = TextView(activity).apply {
            this.text = shown
            setTextColor(p.text)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            val pad = GitUi.dp(activity, 20)
            setPadding(pad, GitUi.dp(activity, 8), pad, 0)
        }
        val title = when (mark.kind) {
            MarkKind.ADDED -> "Added since the last commit"
            MarkKind.MODIFIED -> "Changed since the last commit"
            MarkKind.DELETED -> "Removed since the last commit"
        }
        val builder = AppTheme.dialogBuilder(activity)
            .setTitle(title)
            .setView(ScrollView(activity).apply { addView(view) })
            .setPositiveButton("Close", null)
            .setNeutralButton("Whole file") { _, _ -> compareWithHead() }
        if (host.editable()) {
            builder.setNegativeButton("Revert") { _, _ ->
                if (host.text().toString() != text) {
                    GitUi.toast(activity, "The text changed. Open the change again.")
                } else {
                    host.apply(GitMarkers.revert(committed, text, mark))
                    compare()
                }
            }
        }
        builder.show().also { AppTheme.styleDialog(it, activity) }
        return true
    }

    /** Opens the differences between the last commit and the editor's text, saved or not, as a read-only file. */
    fun compareWithHead() {
        val path = host.path() ?: return GitUi.toast(activity, "Git cannot reach this file")
        if (!connected()) return GitUi.toast(activity, "Connect to Termux in the Git panel first")
        val name = path.substringAfterLast('/')
        read(path) { committed, problem ->
            if (committed == null) {
                GitUi.showMessage(activity, "Nothing to compare with", problem)
                return@read
            }
            if (path != host.path()) return@read
            val now = host.text().toString()
            val result = LineDiff.diff(committed, now)
            if (result.identical) {
                GitUi.toast(activity, "No differences from the last commit")
            } else {
                host.openText("$name.diff", LineDiff.formatUnified(result, "$name (HEAD)", "$name (editor)"))
            }
        }
    }

    companion object {
        private const val MAX_CHARS = 1_000_000
        private const val MAX_BYTES = 2_000_000
        private const val PEEK_LINES = 200
        private const val DELAY_MS = 500L

        private fun prefs(context: Context) = context.getSharedPreferences(GitPrefs.FILE, Context.MODE_PRIVATE)

        fun enabled(context: Context): Boolean = prefs(context).getBoolean(GitPrefs.CHANGE_BARS, GitPrefs.DEFAULT_CHANGE_BARS)

        fun setEnabled(context: Context, on: Boolean) {
            prefs(context).edit().putBoolean(GitPrefs.CHANGE_BARS, on).apply()
        }
    }
}
