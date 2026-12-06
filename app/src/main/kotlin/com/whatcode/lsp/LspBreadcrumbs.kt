package com.whatcode.lsp

import android.os.Handler
import com.whatcode.editor.CodeEditText

/**
 * Asks the file's language server for its outline and keeps it in the editor as a [ScopeTree], so the status bar can say
 * what holds the cursor (`Foo › run`) and a tap on it can list the path (see [Breadcrumbs]). A request is made a moment
 * after the typing stops, after the server was told the text, and again when a server has just become ready or has
 * finished reading the project. The first server of the file that has an outline is asked.
 *
 * The tree moves with the typing while the answer is awaited (see [CodeEditText.scopeTree]), so the path does not
 * jump; an answer that was asked for before the text changed is thrown away. An error, a timeout, a server that has no
 * outline, one that cannot do it and a file longer than [Breadcrumbs.MAX_CHARS] change nothing on screen and are never
 * shown as a failure: the status bar then finds the scope by the indentation of the lines, as it always did.
 */
internal class LspBreadcrumbs(
    private val editor: CodeEditText,
    private val handler: Handler,
    private val ui: LspUiSettings,
    private val link: LspLink,
    /** Called when the path may be different, so the status bar is drawn again. */
    private val changed: () -> Unit,
) {
    private var token = 0
    private var task: Runnable? = null
    private var readyBefore = false
    private var busyBefore = false

    /** Asks again after [delay] milliseconds; asks made before that are dropped. */
    fun schedule(delay: Long = Breadcrumbs.AFTER_TYPING_MS) {
        task?.let { handler.removeCallbacks(it) }
        val mine = ++token
        val t = Runnable { run(mine) }
        task = t
        handler.postDelayed(t, delay)
    }

    /** The text was typed in: the tree moves along, and a new one is asked for when the typing stops. */
    fun textChanged() {
        if (ui.breadcrumbs) schedule()
    }

    /** A different file, or a file read again: the tree of the one before is of no use. */
    fun fileChanged() {
        token++
        clear()
        if (ui.breadcrumbs) schedule(Breadcrumbs.FIRST_MS)
    }

    /** The choices were read again. */
    fun settingsChanged() {
        if (!ui.breadcrumbs) {
            token++
            clear()
        } else {
            schedule(Breadcrumbs.FIRST_MS)
        }
    }

    /** A server that has just become ready, or has finished a long job such as reading the project, knows more than it did. */
    fun serverState(ready: Boolean, busy: Boolean) {
        val again = (ready && !readyBefore) || (ready && busyBefore && !busy)
        readyBefore = ready
        busyBefore = busy
        if (again && ui.breadcrumbs) schedule(Breadcrumbs.FIRST_MS)
    }

    /** Stops asking and takes the tree away, for when the screen is left. */
    fun stop() {
        token++
        task?.let { handler.removeCallbacks(it) }
        editor.scopeTree = null
    }

    /**
     * The names of what holds [offset], the outermost first, when a server has given an outline for the text on screen;
     * null when it has not (the status bar then uses its own), and empty when the offset is outside everything.
     */
    fun names(offset: Int): List<String>? {
        if (!ui.breadcrumbs) return null
        val tree = editor.scopeTree?.takeIf { !it.isEmpty } ?: return null
        return Breadcrumbs.names(tree, tree.chain(offset))
    }

    private fun clear() {
        if (editor.scopeTree != null) {
            editor.scopeTree = null
            changed()
        }
    }

    private fun run(mine: Int) {
        if (mine != token) return
        val file = link.file()
        val caps = link.ready()
        if (file == null || caps == null || !ui.breadcrumbs || !caps.documentSymbol || editor.text.length > Breadcrumbs.MAX_CHARS) {
            clear()
            return
        }
        link.flush()
        val version = link.version()
        link.ask(LspServerSettings.Feature.NAVIGATION, { it.documentSymbol }, { c -> c.scopeSymbols(file.uri) }) { symbols, why ->
            if (mine != token || version != link.version() || link.file()?.uri != file.uri) return@ask
            // A server that failed leaves the tree as it is; one that has no outline for the file takes it away.
            if (symbols == null && why != null) return@ask
            editor.scopeTree = Breadcrumbs.tree(symbols.orEmpty(), editor.text)
            changed()
        }
    }
}
