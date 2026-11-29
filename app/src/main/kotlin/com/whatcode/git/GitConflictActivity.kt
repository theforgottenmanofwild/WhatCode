package com.whatcode.git

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons

/**
 * Settles the conflicts of one file, block by block: ours, theirs, both, or the common ancestor. Each choice is written
 * to the file at once, with a patch that git refuses if the file changed meanwhile. When no block is left the file can
 * be marked as resolved (staged). A conflict with no blocks (one side deleted the file, or it is not text) is settled
 * by keeping one side.
 */
class GitConflictActivity : Activity() {

    private lateinit var palette: AppTheme.Palette
    private lateinit var repo: GitRepo
    private lateinit var actions: GitActions
    private lateinit var path: String
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var bottom: LinearLayout

    /** The file as it was read last, which the next patch starts from. */
    private var text: String? = null
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)
        val cwd = intent.getStringExtra(EXTRA_CWD)
        val file = intent.getStringExtra(EXTRA_PATH)
        if (cwd == null || file == null) {
            finish()
            return
        }
        path = file
        repo = GitRepo(cwd)
        actions = GitActions(this, repo) { load() }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        bar.addView(Icons.button(this, Icon.CLOSE, "Close", palette.text) { finish() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(this).apply {
            text = "Resolve conflicts"
            setTextColor(palette.text)
            textSize = 15f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        })
        titles.addView(TextView(this).apply {
            text = path
            setTextColor(palette.muted)
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
        })
        bar.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        bar.addView(
            TextView(this).apply {
                text = "\u22EE"
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(palette.text)
                contentDescription = "Menu"
                background = AppTheme.pressable(this@GitConflictActivity, palette.surface, palette.ripple, 12f)
                setOnClickListener { menu() }
            },
            LinearLayout.LayoutParams(dp(42), dp(42)),
        )
        root.addView(bar)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(24))
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(palette.surface)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        root.addView(bottom)
        AppTheme.fitSystemBars(root)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        // The file may have been edited in the editor in the meantime.
        if (::content.isInitialized) load()
    }

    private fun dp(v: Int) = GitUi.dp(this, v)

    private fun alive() = !isFinishing && !isDestroyed

    private fun load() {
        if (!alive()) return
        repo.exec(GitCommands.diffUntracked(path, 0), GitRunOptions(maxBytes = GitRepo.DIFF_BYTES)) { r ->
            busy = false
            if (!alive()) return@exec
            if (r is GitResult.Failed) return@exec show(null, r.failure.words())
            val out = (r as GitResult.Ok).value
            if (out.truncated) return@exec show(null, "This file is too large to settle here. Open it in the editor.")
            if (out.exit > 1) return@exec show(null, "The file is not in the working tree: one side deleted it.")
            val files = GitDiff.parse(out.out)
            val read = if (files.isEmpty()) "" else GitConflicts.textOf(files[0])
            show(read, if (read == null) "This is not a text file. Keep one side." else null)
        }
    }

    private fun note(words: String, color: Int = palette.muted) {
        content.addView(TextView(this).apply {
            text = words
            setTextColor(color)
            textSize = 13.5f
            setPadding(dp(14), dp(12), dp(14), dp(6))
        })
    }

    private fun bottomButton(label: String, primary: Boolean = false, tap: () -> Unit) {
        bottom.addView(
            GitUi.smallButton(this, palette, label, primary, tap),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (bottom.childCount > 0) marginStart = dp(6) },
        )
    }

    private fun show(read: String?, problem: String?) {
        text = read
        val keep = scroll.scrollY
        content.removeAllViews()
        bottom.removeAllViews()
        if (read == null) {
            note(problem.orEmpty())
            bottomButton("Keep ours") { side("ours") }
            bottomButton("Keep theirs") { side("theirs") }
            bottomButton("Delete it") {
                GitUi.confirm(this, "Delete the file?", "The conflict is settled by removing the file.", "Delete", danger = true) {
                    finishWith("Delete", listOf(GitCommands.removeFile(path)))
                }
            }
            return
        }
        val parts = GitConflicts.parse(read)
        val count = GitConflicts.conflictCount(parts)
        if (count == 0) {
            note("No conflict blocks are left in this file.", palette.text)
            note("Mark it as resolved to stage it, then continue the merge or rebase from the Git panel.")
            bottomButton("Mark as resolved", true) { finishWith("Stage", listOf(GitCommands.stage(listOf(path)))) }
            bottomButton("Delete it") {
                GitUi.confirm(this, "Delete the file?", "The conflict is settled by removing the file.", "Delete", danger = true) {
                    finishWith("Delete", listOf(GitCommands.removeFile(path)))
                }
            }
            return
        }
        note(if (count == 1) "1 conflict to settle." else "$count conflicts to settle.", palette.text)
        var index = 0
        for ((p, part) in parts.withIndex()) {
            if (part !is ConflictPart.Conflict) continue
            val before = (parts.getOrNull(p - 1) as? ConflictPart.Text)?.lines?.takeLast(CONTEXT).orEmpty()
            val after = (parts.getOrNull(p + 1) as? ConflictPart.Text)?.lines?.take(CONTEXT).orEmpty()
            block(index, part, before, after)
            index++
        }
        bottomButton("All ours") { all(ConflictChoice.OURS) }
        bottomButton("All theirs") { all(ConflictChoice.THEIRS) }
        scroll.post { scroll.scrollTo(0, keep) }
    }

    private fun code(lines: List<String>, background: Int, color: Int = palette.code): View = TextView(this).apply {
        val shown = lines.take(MAX_LINES).joinToString("\n") { it.removeSuffix("\r") }
        text = if (lines.size > MAX_LINES) "$shown\n\u2026 ${lines.size - MAX_LINES} more lines" else shown.ifEmpty { "(nothing)" }
        setTextColor(color)
        setBackgroundColor(background)
        textSize = 11.5f
        typeface = Typeface.MONOSPACE
        setTextIsSelectable(true)
        setPadding(dp(14), dp(4), dp(10), dp(4))
    }

    private fun label(words: String, color: Int) = TextView(this).apply {
        text = words
        setTextColor(color)
        textSize = 11f
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(14), dp(6), dp(14), dp(2))
    }

    private fun block(index: Int, c: ConflictPart.Conflict, before: List<String>, after: List<String>) {
        val ours = if (palette.isLight) 0xFFDFF5E1.toInt() else 0xFF123D22.toInt()
        val theirs = if (palette.isLight) 0xFFDCEBFB.toInt() else 0xFF14304D.toInt()
        content.addView(label("CONFLICT ${index + 1}", palette.accent))
        if (before.isNotEmpty()) content.addView(code(before, palette.editor, palette.muted))
        content.addView(label("OURS  ${c.oursLabel}", GitUi.ADDED))
        content.addView(code(c.ours, ours))
        content.addView(label("THEIRS  ${c.theirsLabel}", GitUi.RENAMED))
        content.addView(code(c.theirs, theirs))
        if (after.isNotEmpty()) content.addView(code(after, palette.editor, palette.muted))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(6), dp(8), dp(10))
        }
        fun add(label: String, tap: () -> Unit) {
            row.addView(
                GitUi.smallButton(this, palette, label, false, tap),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (row.childCount > 0) marginStart = dp(6) },
            )
        }
        add("Ours") { one(index, ConflictChoice.OURS) }
        add("Theirs") { one(index, ConflictChoice.THEIRS) }
        add("Both") { one(index, ConflictChoice.BOTH) }
        add("More") {
            val labels = arrayListOf("Both, theirs first")
            val choices = arrayListOf(ConflictChoice.BOTH_REVERSED)
            if (c.base != null) {
                labels.add("The common ancestor")
                choices.add(ConflictChoice.BASE)
            }
            GitUi.choose(this, "Conflict ${index + 1}", labels) { i -> one(index, choices[i]) }
        }
        content.addView(row)
    }

    private fun one(index: Int, choice: ConflictChoice) {
        val old = text ?: return
        write(old, GitConflicts.resolveOne(old, index, choice))
    }

    private fun all(choice: ConflictChoice) {
        val old = text ?: return
        write(old, GitConflicts.resolveAll(old, choice))
    }

    private fun write(old: String, new: String) {
        if (busy || old == new) return
        busy = true
        repo.change(GitCommands.applyToWorkTree(), GitRunOptions(stdin = GitConflicts.rewritePatch(path, old, new))) { err ->
            if (!alive()) return@change
            if (err != null) GitUi.showMessage(this, "Could not write the file", err)
            load()
        }
    }

    private fun side(name: String) =
        finishWith("Keep $name", listOf(GitCommands.takeSide(name, path), GitCommands.stage(listOf(path))))

    private fun finishWith(title: String, steps: List<List<String>>) {
        actions.runAll(title, steps) { finish() }
    }

    private fun menu() {
        GitUi.choose(this, null, listOf("Open the file in the editor", "Start over: bring the conflict blocks back")) { i ->
            if (i == 0) {
                GitUi.openInEditor(this, "${repo.cwd}/$path", 0)
            } else {
                GitUi.confirm(this, "Start over?", "Your choices and edits in this file are replaced by the conflict again.", "Start over", danger = true) {
                    actions.run("Start over", listOf("checkout", "--merge", "--", path))
                }
            }
        }
    }

    companion object {
        private const val EXTRA_CWD = "cwd"
        private const val EXTRA_PATH = "path"

        /** Unchanged lines shown above and below a block, and the most lines of one side that are shown. */
        private const val CONTEXT = 3
        private const val MAX_LINES = 400

        /** [cwd] is the top folder of the repository and [path] the file below it. */
        fun open(context: Context, cwd: String, path: String) {
            context.startActivity(Intent(context, GitConflictActivity::class.java).putExtra(EXTRA_CWD, cwd).putExtra(EXTRA_PATH, path))
        }
    }
}
