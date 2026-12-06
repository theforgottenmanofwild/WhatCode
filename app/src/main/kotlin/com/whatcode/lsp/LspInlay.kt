package com.whatcode.lsp

import android.os.Handler
import com.whatcode.editor.CodeEditText

/**
 * Asks the file's language server for the types and parameter names to write beside the code and puts the answer in
 * the editor's [com.whatcode.editor.InlayLayer] (see [InlayHints]). A request is made a moment after the typing stops,
 * after the server was told the text, and again when the server says its hints are out of date or has finished
 * reading the project. A file longer than [LspUiSettings.inlayMax] gets none, and a long one gets only the lines on and
 * around the screen.
 *
 * An answer that was asked for before the text changed is thrown away: the hints already drawn have moved with the
 * typing and are better than positions that are no longer right. An error, a timeout, a server with nothing to say
 * and a server that cannot give hints all change nothing on screen, and none of them is shown as a failure.
 */
internal class LspInlay(
    private val editor: CodeEditText,
    private val handler: Handler,
    private val ui: LspUiSettings,
    private val link: LspLink,
) {
    private var token = 0
    private var task: Runnable? = null
    private var readyBefore = false
    private var busyBefore = false

    /** True while the hints are those of a part of the file. */
    private var partial = false

    /** The value of [LspLink.version] when the hints on screen were asked for: a tap that writes one in has to find the text unchanged. */
    private var answeredAt = -1

    /** Asks again after [delay] milliseconds; asks made before that are dropped. */
    fun schedule(delay: Long = AFTER_TYPING_MS) {
        task?.let { handler.removeCallbacks(it) }
        val mine = ++token
        val t = Runnable { run(mine) }
        task = t
        handler.postDelayed(t, delay)
    }

    /** The text was typed in: the hints on it move along, and new ones are asked for when the typing stops. */
    fun textChanged() = schedule()

    /** A different file, or a file read again: the hints of the one before are of no use. */
    fun fileChanged() {
        token++
        answeredAt = -1
        editor.inlay.clear()
        schedule(FIRST_MS)
    }

    /** The choices were read again. */
    fun settingsChanged() {
        editor.inlay.hideTyping = ui.inlayHideTyping
        if (!ui.inlayHints) {
            token++
            answeredAt = -1
            editor.inlay.clear()
        } else {
            schedule(FIRST_MS)
        }
    }

    /** The server says its hints are out of date. */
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

    /** The text scrolled: when only a part of the file has hints, the part on the screen is asked for. */
    fun scrolled() {
        if (partial) schedule(SCROLL_MS)
    }

    /** True when the hints on screen were asked for about the text as it is now, so a change a hint carries still fits it. */
    fun current(): Boolean = answeredAt == link.version()

    /** Stops asking and takes the hints off, for when the screen is left. */
    fun stop() {
        token++
        task?.let { handler.removeCallbacks(it) }
        editor.inlay.clear()
    }

    private fun run(mine: Int) {
        if (mine != token) return
        val file = link.file()
        val caps = link.ready()
        if (file == null || caps == null || !ui.inlayHints || !caps.inlayHint) {
            partial = false
            editor.inlay.clear()
            return
        }
        val length = editor.text.length
        val plan = InlayHints.plan(length, ui.inlayMax)
        if (plan == InlayHints.Plan.NONE) {
            partial = false
            editor.inlay.clear()
            return
        }
        link.flush()
        val version = link.version()
        // The places are worked out in this copy, which is the text the server was sent.
        val text = editor.text.toString()
        val first: Pair<Int, Int>
        val last: Pair<Int, Int>
        if (plan == InlayHints.Plan.FULL) {
            partial = false
            first = 0 to 0
            last = Lsp.position(text, text.length)
        } else {
            val layout = editor.layout
            if (layout == null || editor.height <= 0) {
                schedule(SCROLL_MS)
                return
            }
            partial = true
            val top = (layout.getLineForVertical(editor.scrollY) - MARGIN_LINES).coerceAtLeast(0)
            val bottom = (layout.getLineForVertical(editor.scrollY + editor.height) + MARGIN_LINES).coerceAtMost(layout.lineCount - 1)
            first = Lsp.position(text, layout.getLineStart(top).coerceIn(0, text.length))
            last = Lsp.position(text, layout.getLineEnd(bottom).coerceIn(0, text.length))
        }
        link.ask(
            LspServerSettings.Feature.INLAY_HINTS, { it.inlayHint },
            { c -> c.inlayHints(file.uri, first.first, first.second, last.first, last.second) },
        ) { hints, why ->
            if (mine != token || version != link.version() || link.file()?.uri != file.uri) return@ask
            // A server that failed leaves the hints as they are; one that has none for the file takes them away.
            if (hints == null && why != null) return@ask
            val wanted = hints.orEmpty().filter { ui.inlayKinds.allows(it.kind) }
            editor.inlay.hideTyping = ui.inlayHideTyping
            editor.inlay.replace(InlayHints.place(text, wanted))
            answeredAt = version
        }
    }

    private companion object {
        /** After the typing stops; the server is sent the text a little before (see [LspEditor]). */
        const val AFTER_TYPING_MS = 900L
        const val FIRST_MS = 300L
        const val SCROLL_MS = 350L

        /** Screen rows above and below the screen that are asked for, when only a part is. */
        const val MARGIN_LINES = 60
    }
}
