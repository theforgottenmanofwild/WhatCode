package com.whatcode.lsp

import android.os.Handler
import com.whatcode.editor.CodeEditText
import com.whatcode.editor.SelectionExpander

/**
 * Keeps the steps that the file's language server knows for the "expand selection" key (see [SelectionRanges]) ready
 * before the key is pressed. A moment after the cursor comes to rest, with nothing selected, the first server of the file
 * that can give them is asked for the stretches around the cursor, and the answer is kept for the text as it is. The key
 * (see [com.whatcode.editor.EditorHooks.selectionRanges]) is answered from what is kept, at once, and never waits for a
 * server: when nothing is kept yet, or the text has changed since, it takes its own steps as it always did.
 *
 * The stretches are of the text as it was when they were asked for, so every one that still encloses the selection stays
 * right while the key is pressed again and again, and the answer is thrown away as soon as the text changes. An error, a
 * timeout, a server that has nothing, one that cannot do it and a file longer than [SelectionRanges.MAX_CHARS] change
 * nothing for the key and are never shown as a failure.
 */
internal class LspSelection(
    private val editor: CodeEditText,
    private val handler: Handler,
    private val ui: LspUiSettings,
    private val link: LspLink,
) {
    /** What the server said, for the file [uri] and the text at [version]; the ranges are offsets in that text. */
    private class Kept(val uri: String, val version: Int, val caret: Int, val ranges: List<SelectionExpander.Range>)

    private var kept: Kept? = null
    private var token = 0
    private var task: Runnable? = null

    /** The cursor or the selection moved: a cursor that stays still is asked about, a selection being grown is not. */
    fun cursorMoved() {
        if (!ui.selectionRanges) return
        val at = editor.selectionStart
        if (at < 0 || at != editor.selectionEnd) return
        val have = kept
        if (have != null && have.version == link.version() && have.caret == at && have.uri == link.file()?.uri) return
        task?.let { handler.removeCallbacks(it) }
        val mine = ++token
        val t = Runnable { run(mine, at) }
        task = t
        handler.postDelayed(t, SelectionRanges.REST_MS)
    }

    /** The text was typed in: what was kept is about other text. */
    fun textChanged() {
        kept = null
    }

    /** A different file, or a file read again. */
    fun fileChanged() {
        token++
        kept = null
    }

    /** The choices were read again. */
    fun settingsChanged() {
        if (!ui.selectionRanges) {
            token++
            kept = null
        }
    }

    /** Stops asking, for when the screen is left. */
    fun stop() {
        token++
        task?.let { handler.removeCallbacks(it) }
        kept = null
    }

    /** What the key may add to its own steps: the kept stretches while they are about the text on screen, otherwise none. */
    fun ranges(): List<SelectionExpander.Range> {
        val have = kept ?: return emptyList()
        return if (ui.selectionRanges && have.version == link.version() && have.uri == link.file()?.uri) have.ranges else emptyList()
    }

    private fun run(mine: Int, at: Int) {
        if (mine != token) return
        val file = link.file() ?: return
        val caps = link.ready() ?: return
        if (!ui.selectionRanges || !caps.selectionRange || editor.text.length > SelectionRanges.MAX_CHARS) return
        // The cursor may have moved or started a selection while this waited.
        if (editor.selectionStart != at || editor.selectionEnd != at) return
        link.flush()
        val version = link.version()
        val (line, character) = Lsp.position(editor.text, at)
        link.ask(LspServerSettings.Feature.SELECTION_RANGES, { it.selectionRange }, { c -> c.selectionRanges(file.uri, line, character) }) { chain, _ ->
            if (mine != token || version != link.version() || link.file()?.uri != file.uri) return@ask
            // Nothing from the server is no reason to forget what an earlier answer for the same text gave.
            if (chain.isNullOrEmpty()) return@ask
            kept = Kept(file.uri, version, at, SelectionRanges.ranges(chain, editor.text))
        }
    }
}
