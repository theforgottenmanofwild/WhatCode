package com.whatcode.lsp

import android.os.Handler
import com.whatcode.editor.CodeEditText

/**
 * Asks the file's language servers for their code lens and puts the answer in the editor's
 * [com.whatcode.editor.LensLayer] (see [CodeLenses]). A request is made a moment after the typing stops, after the
 * servers were told the text, and again when a server says its lenses are out of date or has finished reading the
 * project. Every server of the file is asked and what they list is joined. A file longer than [LspUiSettings.lensMax]
 * gets none.
 *
 * Many servers send a lens with no words and fill them in only when asked for that one (`3 references` costs a search
 * of the project), so after the list comes, the lenses on and around the screen are filled in a few at a time
 * ([CodeLenses.BATCH]), and the next ones when the text scrolls. A lens is asked for once for each answer.
 *
 * An answer that was asked for before the text changed is thrown away: the lenses already drawn have moved with the
 * typing and are better than positions that are no longer right. An error, a timeout, a server with nothing to say and a
 * server that cannot give lenses all change nothing on screen, and none of them is shown as a failure.
 */
internal class LspLens(
    private val editor: CodeEditText,
    private val handler: Handler,
    private val ui: LspUiSettings,
    private val link: LspLink,
) {
    private var token = 0
    private var task: Runnable? = null
    private var fillTask: Runnable? = null
    private var readyBefore = false
    private var busyBefore = false

    /** True while a request to fill in lenses is on its way, so the next waits for it. */
    private var filling = false

    /** Asks again after [delay] milliseconds; asks made before that are dropped. */
    fun schedule(delay: Long = AFTER_TYPING_MS) {
        task?.let { handler.removeCallbacks(it) }
        val mine = ++token
        val t = Runnable { run(mine) }
        task = t
        handler.postDelayed(t, delay)
    }

    /** The text was typed in: the lenses on it move along, and new ones are asked for when the typing stops. */
    fun textChanged() = schedule()

    /** A different file, or a file read again: the lenses of the one before are of no use. */
    fun fileChanged() {
        token++
        filling = false
        editor.lens.clear()
        schedule(FIRST_MS)
    }

    /** The choices were read again. */
    fun settingsChanged() {
        editor.lens.hideTyping = ui.inlayHideTyping
        editor.lens.allow = { ui.lensKinds.allows(it) }
        if (!ui.codeLens) {
            token++
            filling = false
            editor.lens.clear()
        } else {
            schedule(FIRST_MS)
        }
    }

    /** A server says its lenses are out of date. */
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

    /** The text scrolled: the lenses that have come into view and are not filled in are asked for. */
    fun scrolled() {
        if (editor.lens.active) scheduleFill(SCROLL_MS)
    }

    /** Stops asking and takes the lenses off, for when the screen is left. */
    fun stop() {
        token++
        task?.let { handler.removeCallbacks(it) }
        fillTask?.let { handler.removeCallbacks(it) }
        editor.lens.clear()
    }

    private fun run(mine: Int) {
        if (mine != token) return
        val file = link.file()
        val caps = link.ready()
        if (file == null || caps == null || !ui.codeLens || !caps.codeLens || !CodeLenses.allowed(editor.text.length, ui.lensMax)) {
            editor.lens.clear()
            return
        }
        link.flush()
        val version = link.version()
        // The places are worked out in this copy, which is the text the servers were sent.
        val text = editor.text.toString()
        link.askAll(LspServerSettings.Feature.CODE_LENS, { it.codeLens }, { c -> c.codeLenses(file.uri) }) { lenses, why ->
            if (mine != token || version != link.version() || link.file()?.uri != file.uri) return@askAll
            // A server that failed leaves the lenses as they are; one that has none for the file takes them away.
            if (lenses == null && why != null) return@askAll
            editor.lens.hideTyping = ui.inlayHideTyping
            editor.lens.allow = { ui.lensKinds.allows(it) }
            editor.lens.replace(CodeLenses.place(text, lenses.orEmpty()))
            filling = false
            scheduleFill(0L)
        }
    }

    private fun scheduleFill(delay: Long) {
        fillTask?.let { handler.removeCallbacks(it) }
        val mine = token
        val t = Runnable { fill(mine) }
        fillTask = t
        handler.postDelayed(t, delay)
    }

    /** Asks for the words of the next lenses on and around the screen that have none. */
    private fun fill(mine: Int) {
        if (mine != token) return
        if (filling) {
            scheduleFill(SCROLL_MS)
            return
        }
        val file = link.file() ?: return
        val caps = link.ready() ?: return
        if (!caps.codeLensResolve) return
        val items = editor.lens.items()
        if (items.isEmpty()) return
        val text = editor.text
        val layout = editor.layout
        if (layout == null || editor.height <= 0) {
            scheduleFill(SCROLL_MS)
            return
        }
        val top = (layout.getLineForVertical(editor.scrollY) - MARGIN_LINES).coerceAtLeast(0)
        val bottom = (layout.getLineForVertical(editor.scrollY + editor.height) + MARGIN_LINES).coerceAtMost(layout.lineCount - 1)
        val from = layout.getLineStart(top).coerceIn(0, text.length)
        val to = layout.getLineEnd(bottom).coerceIn(from, text.length)
        val batch = CodeLenses.toResolve(items, from, to, CodeLenses.BATCH)
        if (batch.isEmpty()) return
        // Each is asked once for this answer, whatever comes of it, so a server that cannot fill one in is not asked again and again.
        for (p in batch) p.tried = true
        filling = true
        link.ask(
            LspServerSettings.Feature.CODE_LENS, { it.codeLensResolve },
            { c -> fillIn(c, batch) },
        ) { done, _ ->
            filling = false
            if (mine != token || link.file()?.uri != file.uri) return@ask
            for ((placed, lens) in done.orEmpty()) editor.lens.resolved(placed, lens)
            // More may be waiting, and a lens that was filled in may have made room for another to be drawn.
            scheduleFill(NEXT_MS)
        }
    }

    /**
     * Asks, on the thread that talks to the servers, for the words of each of [batch], each from the server that sent it.
     * It gives up after [FILL_BUDGET_MS] so a slow server does not hold the others back; the ones left are not asked again
     * for this answer. What fails or comes back with no words is left out.
     */
    private fun fillIn(fallback: LspClient, batch: List<PlacedLens>): List<Pair<PlacedLens, CodeLens>> {
        val out = ArrayList<Pair<PlacedLens, CodeLens>>()
        val deadline = System.nanoTime() + FILL_BUDGET_MS * 1_000_000L
        for (p in batch) {
            if (System.nanoTime() > deadline) break
            val resolved = try {
                (p.lens.owner ?: fallback).resolveCodeLens(p.lens)
            } catch (e: Exception) {
                continue
            }
            if (resolved !== p.lens && resolved.command != null) out.add(p to resolved)
        }
        return out
    }

    private companion object {
        /** After the typing stops; the servers are sent the text a little before (see [LspEditor]). */
        const val AFTER_TYPING_MS = 1200L
        const val FIRST_MS = 400L
        const val SCROLL_MS = 350L
        const val NEXT_MS = 150L

        /** Screen rows above and below the screen whose lenses are filled in. */
        const val MARGIN_LINES = 30

        /** The longest one request to fill in lenses goes on asking for more. */
        const val FILL_BUDGET_MS = 8_000L
    }
}
