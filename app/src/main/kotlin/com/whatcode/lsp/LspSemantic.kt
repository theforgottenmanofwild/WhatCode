package com.whatcode.lsp

import android.os.Handler
import com.whatcode.editor.CodeEditText

/**
 * Asks the file's language server what each name is and puts the answer on the text as colours (see [SemanticTokens]
 * and [com.whatcode.editor.SemanticLayer]). A request is made a moment after the typing stops, after the server was
 * told the text, and again when the server says its answers are out of date or has finished reading the project; a
 * file longer than the limit in [LspUiSettings.semanticMax] gets none, and a long one gets only the lines on and around
 * the screen when the server can answer for a range.
 *
 * An answer that was asked for before the text changed is thrown away: the colours already on the text have moved
 * with the typing and are better than a position that is no longer right. An error, a timeout or a server with nothing
 * to say changes nothing on screen.
 */
internal class LspSemantic(
    private val editor: CodeEditText,
    private val handler: Handler,
    private val ui: LspUiSettings,
    private val link: LspLink,
) {
    private var token = 0
    private var task: Runnable? = null

    init {
        // Syntax highlighting switched on again: the colours that went with it are asked for again.
        editor.semantic.onReady = { schedule(FIRST_MS) }
    }
    private var readyBefore = false
    private var busyBefore = false

    /** Asks again after [delay] milliseconds; asks made before that are dropped. */
    fun schedule(delay: Long = AFTER_TYPING_MS) {
        task?.let { handler.removeCallbacks(it) }
        val mine = ++token
        val t = Runnable { run(mine) }
        task = t
        handler.postDelayed(t, delay)
    }

    /** The text was typed in: the colours on it move along, and new ones are asked for when the typing stops. */
    fun textChanged() = schedule()

    /** A different file, or a file read again: the colours of the one before are of no use. */
    fun fileChanged() {
        token++
        editor.semantic.clear()
        schedule(FIRST_MS)
    }

    /** The choices were read again. */
    fun settingsChanged() {
        editor.semantic.strike = ui.strikeDeprecated
        if (!ui.semanticColors) {
            token++
            editor.semantic.clear()
        } else {
            schedule(FIRST_MS)
        }
    }

    /** The server says its colours are out of date. */
    fun serverRefresh() = schedule(FIRST_MS)

    /**
     * The state of the servers changed. A server that has just become ready, or has just finished a long job such as
     * reading the project, knows more than it did, so it is asked again.
     */
    fun serverState(ready: Boolean, busy: Boolean) {
        val again = (ready && !readyBefore) || (ready && busyBefore && !busy)
        readyBefore = ready
        busyBefore = busy
        if (again) schedule(FIRST_MS)
    }

    /** The text scrolled: when only a part of the file is coloured, the part on the screen is asked for. */
    fun scrolled() {
        if (partial) schedule(SCROLL_MS)
    }

    /** True while the colours are those of a part of the file. */
    private var partial = false

    /** Stops asking and takes the colours off, for when the screen is left. */
    fun stop() {
        token++
        task?.let { handler.removeCallbacks(it) }
        editor.semantic.onReady = null
        editor.semantic.clear()
    }

    private fun run(mine: Int) {
        if (mine != token) return
        val file = link.file()
        val caps = link.ready()
        if (file == null || caps == null || !ui.semanticColors || !caps.semanticTokens) {
            partial = false
            editor.semantic.clear()
            return
        }
        val length = editor.text.length
        val plan = SemanticTokens.plan(length, ui.semanticMax, caps.semanticFull, caps.semanticRange)
        if (plan == SemanticTokens.Plan.NONE) {
            partial = false
            editor.semantic.clear()
            return
        }
        link.flush()
        val version = link.version()
        // The numbers are turned into places in this copy, which is the text the server was sent.
        val text = editor.text.toString()
        fun landed(runs: SemanticRuns?, why: String?) {
            if (mine != token || version != link.version() || link.file()?.uri != file.uri) return
            // A server that failed leaves the colours as they are; one that has none for the file takes them away.
            if (runs == null && why != null) return
            editor.semantic.strike = ui.strikeDeprecated
            editor.semantic.replace(runs ?: SemanticRuns.NONE)
        }
        if (plan == SemanticTokens.Plan.FULL) {
            partial = false
            link.ask(
                LspServerSettings.Feature.SEMANTIC_TOKENS, { it.semanticFull },
                { c -> c.semanticTokens(file.uri)?.let { SemanticTokens.runs(it.data, it.legend, text) } ?: SemanticRuns.NONE },
                ::landed,
            )
            return
        }
        val layout = editor.layout
        if (layout == null || editor.height <= 0) {
            schedule(SCROLL_MS)
            return
        }
        partial = true
        val first = (layout.getLineForVertical(editor.scrollY) - MARGIN_LINES).coerceAtLeast(0)
        val last = (layout.getLineForVertical(editor.scrollY + editor.height) + MARGIN_LINES).coerceAtMost(layout.lineCount - 1)
        val a = Lsp.position(text, layout.getLineStart(first).coerceIn(0, text.length))
        val b = Lsp.position(text, layout.getLineEnd(last).coerceIn(0, text.length))
        link.ask(
            LspServerSettings.Feature.SEMANTIC_TOKENS, { it.semanticRange },
            { c -> c.semanticTokensRange(file.uri, a.first, a.second, b.first, b.second)?.let { SemanticTokens.runs(it.data, it.legend, text) } ?: SemanticRuns.NONE },
            ::landed,
        )
    }

    private companion object {
        /** After the typing stops; the server is sent the text a little before (see [LspEditor]). */
        const val AFTER_TYPING_MS = 700L
        const val FIRST_MS = 250L
        const val SCROLL_MS = 300L

        /** Screen rows above and below the screen that are asked for, when only a part is. */
        const val MARGIN_LINES = 80
    }
}
