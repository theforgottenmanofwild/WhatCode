package com.whatcode.search

import android.app.Activity
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.whatcode.ErrorLog
import com.whatcode.files.DocumentIo
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.CancellationException
import java.util.regex.Pattern

/** One file of a replace as the preview shows it: [problem] says why it cannot be replaced (then [changes] is empty). */
class FilePlan(
    val id: String,
    val path: String,
    val uri: Uri,
    val stamp: Stamp,
    val changes: List<LineChange>,
    val problem: String?,
)

/** A file that a replace or an undo left alone, and why. [retryable] says that doing it again later can work. */
class Skip(val path: String, val reason: String, val retryable: Boolean = false)

class ApplyResult(val files: Int, val matches: Int, val skipped: List<Skip>, val stopped: Boolean)

class UndoResult(val restored: Int, val skipped: List<Skip>)

/**
 * Reads, replaces and puts back the files of a replace, on its own thread, and reports on the main thread. A replace
 * has three steps: [plan] (what would change, written to nothing), [apply] (change the files, after copying each
 * one to the [ReplaceUndoStore]) and [undo]. A file is only ever written when it still has the bytes it had when it
 * was searched, and the bytes are read again after the write to check them. Make a new one for each step.
 */
class ReplaceRunner(private val activity: Activity, private val store: ReplaceUndoStore) {

    interface PlanListener {
        fun onFile(plan: FilePlan)
        fun onDone()
        fun onError(message: String)
    }

    interface ApplyListener {
        fun onProgress(done: Int, total: Int)
        fun onDone(result: ApplyResult)
        fun onError(message: String)
    }

    interface UndoListener {
        fun onProgress(done: Int, total: Int)
        fun onDone(result: UndoResult)
        fun onError(message: String)
    }

    /** A file to replace in, and the lines of it that were chosen. */
    class Item(val plan: FilePlan, val lines: Set<Int>)

    private val ui = Handler(Looper.getMainLooper())
    private val io = DocumentIo(activity)

    @Volatile
    private var cancelled = false

    /** Whether the running replace has started its copy in the [ReplaceUndoStore]; only its thread uses this. */
    private var begun = false

    fun cancel() {
        cancelled = true
    }

    /**
     * Works out what would change in [hits] (the files of the search that was made with these arguments). A file in
     * [unsaved] is shown with a reason and left out: its tab has changes that a replace would not see.
     */
    fun plan(
        hits: List<FileHits>,
        uriFor: (String) -> Uri?,
        unsaved: Set<String>,
        pattern: Pattern,
        template: String,
        listener: PlanListener,
    ) {
        Thread {
            try {
                for (hit in hits) {
                    if (cancelled) return@Thread
                    val stamp = hit.stamp ?: continue
                    if (hit.matches.isEmpty()) continue
                    val uri = uriFor(hit.id) ?: continue
                    val plan = if (hit.id in unsaved) {
                        FilePlan(hit.id, hit.path, uri, stamp, emptyList(), "It has changes in the editor that are not saved.")
                    } else {
                        previewOf(hit, uri, stamp, pattern, template)
                    }
                    ui.post { if (!cancelled) listener.onFile(plan) }
                }
                ui.post { if (!cancelled) listener.onDone() }
            } catch (_: CancellationException) {
                // stopped by the person
            } catch (e: ReplacementException) {
                ui.post { if (!cancelled) listener.onError(e.message ?: "The replacement is not valid.") }
            } catch (e: Exception) {
                ErrorLog.log(activity, "Previewing a replace", e)
                ui.post { if (!cancelled) listener.onError("The files could not be read: ${e.message ?: e.javaClass.simpleName}") }
            }
        }.start()
    }

    private fun previewOf(hit: FileHits, uri: Uri, stamp: Stamp, pattern: Pattern, template: String): FilePlan {
        val bytes = read(uri) ?: return FilePlan(hit.id, hit.path, uri, stamp, emptyList(), "It could not be read.")
        return when (val p = ReplaceFile.preview(bytes, stamp, pattern, template, hit.matches.map { it.line }.toSet()) { cancelled }) {
            is ReplaceFile.Preview.Lines -> FilePlan(hit.id, hit.path, uri, stamp, p.changes, null)
            is ReplaceFile.Preview.Problem -> FilePlan(hit.id, hit.path, uri, stamp, emptyList(), p.reason)
        }
    }

    /**
     * Replaces in the chosen lines of [items]. Every file's old text is kept first so that [undo] can put it back; this
     * is refused when the copies would take more than [ReplaceUndoStore.MAX_BYTES]. [unsaved] are the files with
     * changes in the editor, which are left alone.
     */
    fun apply(
        items: List<Item>,
        label: String,
        unsaved: Set<String>,
        pattern: Pattern,
        template: String,
        listener: ApplyListener,
    ) {
        val room = items.sumOf { it.plan.stamp.size.toLong() }
        if (!ReplaceUndoStore.fits(room)) {
            listener.onError("That is too much to keep for an undo. Search for something more specific, or leave some files out.")
            return
        }
        Thread {
            val skipped = ArrayList<Skip>()
            var files = 0
            var matches = 0
            var stopped = false
            begun = false
            try {
                for ((i, item) in items.withIndex()) {
                    if (cancelled) {
                        stopped = true
                        break
                    }
                    ui.post { listener.onProgress(i, items.size) }
                    val plan = item.plan
                    if (plan.id in unsaved) {
                        skipped.add(Skip(plan.path, "It has changes in the editor that are not saved.", retryable = true))
                        continue
                    }
                    val done = replaceOne(item, label, pattern, template, skipped)
                    if (done > 0) {
                        files++
                        matches += done
                    }
                }
                val result = ApplyResult(files, matches, skipped, stopped)
                ui.post { listener.onDone(result) }
            } catch (_: CancellationException) {
                val result = ApplyResult(files, matches, skipped, stopped = true)
                ui.post { listener.onDone(result) }
            } catch (e: Exception) {
                ErrorLog.log(activity, "Replacing in files", e)
                val result = ApplyResult(files, matches, skipped, stopped = true)
                ui.post { listener.onDone(result) }
            }
        }.start()
    }

    /** Replaces in one file; the number of matches replaced, or 0 with the reason added to [skipped]. */
    private fun replaceOne(item: Item, label: String, pattern: Pattern, template: String, skipped: MutableList<Skip>): Int {
        val plan = item.plan
        val bytes = read(plan.uri)
        if (bytes == null) {
            skipped.add(Skip(plan.path, "It could not be read.", retryable = true))
            return 0
        }
        val outcome = try {
            ReplaceFile.replace(bytes, plan.stamp, pattern, template, item.lines) { cancelled }
        } catch (e: ReplacementException) {
            ReplaceFile.Outcome.Skipped(e.message ?: "The replacement is not valid.")
        }
        if (outcome is ReplaceFile.Outcome.Skipped) {
            skipped.add(Skip(plan.path, outcome.reason))
            return 0
        }
        outcome as ReplaceFile.Outcome.Ready
        // The old text is on the disk, and the file is on the list, before the file is touched.
        // The copy of the replace before this one is only thrown away once there is a file to change.
        if (!begun) {
            store.begin(label, System.currentTimeMillis())
            begun = true
        }
        val backup = store.backup(bytes)
        store.add(UndoEntry(plan.uri.toString(), plan.path, backup, plan.stamp, outcome.after))
        if (!write(plan.uri, outcome.bytes, outcome.after)) {
            // A write that failed or does not read back as written: put the old text back at once.
            val back = write(plan.uri, bytes, plan.stamp)
            skipped.add(Skip(plan.path, if (back) "It could not be written, so it was left as it was." else "It could not be written and may be damaged. Undo puts it back.", retryable = true))
            return 0
        }
        store.finished(backup)
        return outcome.matches
    }

    /** Puts the files of the last replace back as they were. Files that were edited since are left alone. */
    fun undo(unsaved: (String) -> Boolean, listener: UndoListener) {
        val session = store.session()
        if (session == null) {
            listener.onError("There is nothing to undo.")
            return
        }
        Thread {
            val skipped = ArrayList<Skip>()
            var restored = 0
            try {
                for ((i, entry) in session.entries.withIndex()) {
                    if (cancelled) break
                    ui.post { listener.onProgress(i, session.entries.size) }
                    val uri = Uri.parse(entry.uri)
                    val current = read(uri)?.let { Stamp.of(it) }
                    when (UndoRules.action(entry, current)) {
                        UndoAction.UNCHANGED -> Unit
                        UndoAction.CHANGED -> skipped.add(Skip(entry.path, "It was edited after the replace, so it is left as it is."))
                        UndoAction.RESTORE -> {
                            val old = store.bytes(entry)
                            when {
                                unsaved(entry.uri) -> skipped.add(Skip(entry.path, "It has changes in the editor that are not saved.", retryable = true))
                                old == null -> skipped.add(Skip(entry.path, "Its old text is no longer kept."))
                                write(uri, old, entry.before) -> restored++
                                else -> skipped.add(Skip(entry.path, "It could not be written.", retryable = true))
                            }
                        }
                    }
                }
                // Nothing left to try again: the copies are not needed any more.
                if (!cancelled && skipped.none { it.retryable }) store.clear()
                val result = UndoResult(restored, skipped)
                ui.post { listener.onDone(result) }
            } catch (e: Exception) {
                ErrorLog.log(activity, "Undoing a replace", e)
                ui.post { listener.onError("The undo stopped: ${e.message ?: e.javaClass.simpleName}") }
            }
        }.start()
    }

    /** The bytes of the file, or null if it cannot be read or is bigger than a replace may make it. */
    private fun read(uri: Uri): ByteArray? = try {
        activity.contentResolver.openInputStream(uri)?.use { readCapped(it) }
    } catch (_: Exception) {
        null
    }

    private fun readCapped(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > ReplaceFile.MAX_AFTER) return null
        }
        return out.toByteArray()
    }

    /** Writes [bytes] over the file and reads them back; true when the file now has the bytes of [expected]. */
    private fun write(uri: Uri, bytes: ByteArray, expected: Stamp): Boolean = try {
        io.openForWrite(uri).use { it.write(bytes) }
        read(uri)?.let { Stamp.of(it) } == expected
    } catch (e: Exception) {
        ErrorLog.log(activity, "Writing a replaced file", e)
        false
    }
}
