package com.whatcode.search

import android.app.Activity
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.whatcode.ui.AppTheme
import com.whatcode.ui.BusyDialog
import java.io.File
import java.util.regex.Pattern

/** A finished search, as a replace needs it: what was looked for and what was listed. */
class SearchRun(val query: String, val pattern: Pattern, val regex: Boolean, val hits: List<FileHits>, val partial: Boolean)

/**
 * Takes a replace from the finished search through the preview to the files, and undoes the last one. [unsaved] says
 * whether a file has changes in the editor that are not saved; [written] is told which files were written, so their
 * tabs can be read again. [changed] is called when what can be undone may have changed.
 */
internal class ReplaceFlow(
    private val activity: Activity,
    private val uriFor: (String) -> Uri?,
    private val unsaved: (Uri) -> Boolean,
    private val written: (List<Uri>) -> Unit,
    private val changed: () -> Unit,
) {
    // Outside the folders Android backs up: the copies hold the text of the person's files.
    private val store = ReplaceUndoStore(File(activity.noBackupFilesDir, "replace-undo"))
    private val handler = Handler(Looper.getMainLooper())

    /** True while files are being written; a second replace or undo waits for it. */
    private var writing = false

    fun canUndo(): Boolean = !store.session()?.entries.isNullOrEmpty()

    fun preview(run: SearchRun, replacement: String) {
        if (writing) return
        val template = ReplaceLogic.template(replacement, run.regex)
        val ids = run.hits.filter { hit -> uriFor(hit.id)?.let(unsaved) == true }.map { it.id }.toSet()
        val planner = ReplaceRunner(activity, store)
        lateinit var dialog: ReplacePreviewDialog
        dialog = ReplacePreviewDialog(
            activity,
            "Replace “${short(run.query)}” with “${short(replacement)}”",
            run.partial,
            onReplace = { apply(it, run, template) },
            onCancel = { planner.cancel() },
        )
        dialog.show()
        planner.plan(
            run.hits, uriFor, ids, run.pattern, template,
            object : ReplaceRunner.PlanListener {
                override fun onFile(plan: FilePlan) {
                    if (alive()) dialog.add(plan)
                }

                override fun onDone() {
                    if (alive()) dialog.ready()
                }

                override fun onError(message: String) {
                    if (!alive()) return
                    dialog.dismiss()
                    say("Could not replace", message)
                }
            },
        )
    }

    private fun apply(items: List<ReplaceRunner.Item>, run: SearchRun, template: String) {
        if (writing) return
        writing = true
        val runner = ReplaceRunner(activity, store)
        val box = BusyDialog(activity, handler, "Replacing") { runner.cancel() }
        box.start()
        val unsavedIds = items.filter { unsaved(it.plan.uri) }.map { it.plan.id }.toSet()
        fun finish() {
            writing = false
            box.end()
            written(items.map { it.plan.uri })
            changed()
        }
        runner.apply(
            items, run.query, unsavedIds, run.pattern, template,
            object : ReplaceRunner.ApplyListener {
                override fun onProgress(done: Int, total: Int) = box.update(done.toLong(), total.toLong())

                override fun onDone(result: ApplyResult) {
                    finish()
                    if (alive()) say("Replace in files", ReplaceMessages.replaced(result))
                }

                override fun onError(message: String) {
                    finish()
                    if (alive()) say("Could not replace", message)
                }
            },
        )
    }

    /** Asks, then puts back the files of the last replace. */
    fun undo() {
        if (writing) return
        val session = store.session()
        if (session == null || session.entries.isEmpty()) {
            say("Replace in files", "There is nothing to undo.")
            return
        }
        AppTheme.dialogBuilder(activity)
            .setTitle("Undo the last replace?")
            .setMessage("Puts back ${ReplaceMessages.files(session.entries.size)} changed by replacing “${short(session.label)}”.")
            .setPositiveButton("Undo") { _, _ -> restore(session.entries.map { Uri.parse(it.uri) }) }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun restore(files: List<Uri>) {
        if (writing) return
        writing = true
        val runner = ReplaceRunner(activity, store)
        val box = BusyDialog(activity, handler, "Putting files back") { runner.cancel() }
        box.start()
        fun finish() {
            writing = false
            box.end()
            written(files)
            changed()
        }
        runner.undo(
            { unsaved(Uri.parse(it)) },
            object : ReplaceRunner.UndoListener {
                override fun onProgress(done: Int, total: Int) = box.update(done.toLong(), total.toLong())

                override fun onDone(result: UndoResult) {
                    finish()
                    if (alive()) say("Undo replace", ReplaceMessages.undone(result))
                }

                override fun onError(message: String) {
                    finish()
                    if (alive()) say("Undo replace", message)
                }
            },
        )
    }

    private fun say(title: String, message: String) {
        AppTheme.dialogBuilder(activity).setTitle(title).setMessage(message).setPositiveButton("OK", null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun alive(): Boolean = !activity.isFinishing && !activity.isDestroyed

    private fun short(s: String): String = if (s.length > 40) s.take(39) + "…" else s
}
