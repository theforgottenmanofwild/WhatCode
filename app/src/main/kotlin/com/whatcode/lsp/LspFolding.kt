package com.whatcode.lsp

import android.os.Handler
import com.whatcode.editor.CodeEditText

/**
 * Asks the file's language server which blocks of lines can be folded and gives the answer to the editor, which puts
 * them beside the blocks it finds itself (see [FoldingRanges]). A request is made a moment after the typing stops, after
 * the server was told the text, and again when a server has just become ready or has finished reading the project.
 *
 * The blocks the editor has keep moving with the typing while the answer is awaited, so the fold markers do not jump. An
 * answer that was asked for before the text changed is thrown away. An error, a timeout, a server that has nothing, one
 * that cannot do it and a file that is too long for the editor to fold (see [CodeEditText.canFold]) change nothing on
 * screen and are never shown as a failure: the editor folds as it always did.
 */
internal class LspFolding(
    private val editor: CodeEditText,
    private val handler: Handler,
    private val ui: LspUiSettings,
    private val link: LspLink,
) {
    private var token = 0
    private var task: Runnable? = null
    private var readyBefore = false
    private var busyBefore = false

    /** Asks again after [delay] milliseconds; asks made before that are dropped. */
    fun schedule(delay: Long = FoldingRanges.AFTER_TYPING_MS) {
        task?.let { handler.removeCallbacks(it) }
        val mine = ++token
        val t = Runnable { run(mine) }
        task = t
        handler.postDelayed(t, delay)
    }

    /** The text was typed in: the blocks move along, and new ones are asked for when the typing stops. */
    fun textChanged() {
        if (ui.foldingRanges) schedule()
    }

    /** A different file, or a file read again: the blocks of the one before are of no use. */
    fun fileChanged() {
        token++
        editor.serverFolds = emptyList()
        if (ui.foldingRanges) schedule(FoldingRanges.FIRST_MS)
    }

    /** The choices were read again. */
    fun settingsChanged() {
        if (!ui.foldingRanges) {
            token++
            editor.serverFolds = emptyList()
        } else {
            schedule(FoldingRanges.FIRST_MS)
        }
    }

    /** The server says what it answered is out of date. */
    fun serverRefresh() {
        if (ui.foldingRanges) schedule(FoldingRanges.FIRST_MS)
    }

    /** A server that has just become ready, or has finished a long job such as reading the project, knows more than it did. */
    fun serverState(ready: Boolean, busy: Boolean) {
        val again = (ready && !readyBefore) || (ready && busyBefore && !busy)
        readyBefore = ready
        busyBefore = busy
        if (again && ui.foldingRanges) schedule(FoldingRanges.FIRST_MS)
    }

    /** Stops asking and takes the blocks away, for when the screen is left. */
    fun stop() {
        token++
        task?.let { handler.removeCallbacks(it) }
        editor.serverFolds = emptyList()
    }

    private fun run(mine: Int) {
        if (mine != token) return
        val file = link.file()
        val caps = link.ready()
        if (file == null || caps == null || !ui.foldingRanges || !caps.foldingRange || !editor.canFold) {
            editor.serverFolds = emptyList()
            return
        }
        link.flush()
        val version = link.version()
        link.ask(LspServerSettings.Feature.FOLDING, { it.foldingRange }, { c -> c.foldingRanges(file.uri) }) { spans, why ->
            if (mine != token || version != link.version() || link.file()?.uri != file.uri) return@ask
            // A server that failed leaves the blocks as they are; one that has none for the file takes them away.
            if (spans == null && why != null) return@ask
            editor.serverFolds = FoldingRanges.regions(spans.orEmpty(), editor.text, editor.foldMinLines)
        }
    }
}
