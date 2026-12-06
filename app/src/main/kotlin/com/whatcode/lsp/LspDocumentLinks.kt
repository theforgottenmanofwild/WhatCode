package com.whatcode.lsp

import android.os.Handler
import com.whatcode.editor.CodeEditText

/**
 * Asks the language servers of the file on screen which links they find in it and gives the answer to the editor, which
 * underlines them faintly (see [DocumentLinks]). A request is made a moment after the typing stops, after the servers
 * were told the text, and again when a server has just become ready or has finished reading the project. Every server of
 * the file is asked, and what they find is put together (a page server and a style server each know their own links).
 *
 * The links move with the typing while the answer is awaited, so the lines do not jump. An answer that was asked for
 * before the text changed is thrown away. An error, a timeout, a server that has nothing, one that cannot do it and a
 * file that is too long (see [DocumentLinks.MAX_CHARS]) change nothing on screen and are never shown as a failure.
 */
internal class LspDocumentLinks(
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
    fun schedule(delay: Long = DocumentLinks.AFTER_TYPING_MS) {
        task?.let { handler.removeCallbacks(it) }
        val mine = ++token
        val t = Runnable { run(mine) }
        task = t
        handler.postDelayed(t, delay)
    }

    /** The text was typed in: the links move along, and new ones are asked for when the typing stops. */
    fun textChanged() {
        if (ui.documentLinks) schedule()
    }

    /** A different file, or a file read again: the links of the one before are of no use. */
    fun fileChanged() {
        token++
        editor.docLinks = emptyList()
        if (ui.documentLinks) schedule(DocumentLinks.FIRST_MS)
    }

    /** The choices were read again. */
    fun settingsChanged() {
        editor.linksMarked = ui.linksMarked
        if (!ui.documentLinks) {
            token++
            editor.docLinks = emptyList()
        } else {
            schedule(DocumentLinks.FIRST_MS)
        }
    }

    /** A server that has just become ready, or has finished a long job such as reading the project, knows more than it did. */
    fun serverState(ready: Boolean, busy: Boolean) {
        val again = (ready && !readyBefore) || (ready && busyBefore && !busy)
        readyBefore = ready
        busyBefore = busy
        if (again && ui.documentLinks) schedule(DocumentLinks.FIRST_MS)
    }

    /** Stops asking and takes the links away, for when the screen is left. */
    fun stop() {
        token++
        task?.let { handler.removeCallbacks(it) }
        editor.docLinks = emptyList()
    }

    private fun run(mine: Int) {
        if (mine != token) return
        val file = link.file()
        val caps = link.ready()
        if (file == null || caps == null || !ui.documentLinks || !caps.documentLink || editor.text.length > DocumentLinks.MAX_CHARS) {
            editor.docLinks = emptyList()
            return
        }
        link.flush()
        val version = link.version()
        link.askAll(LspServerSettings.Feature.LINKS, { it.documentLink }, { c -> c.documentLinks(file.uri) }) { found, why ->
            if (mine != token || version != link.version() || link.file()?.uri != file.uri) return@askAll
            // A server that failed leaves the links as they are; one that has none for the file takes them away.
            if (found == null && why != null) return@askAll
            editor.docLinks = DocumentLinks.place(found.orEmpty(), editor.text)
        }
    }
}
