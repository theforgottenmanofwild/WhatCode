package com.whatcode.lsp

import android.content.Context
import android.os.Handler
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import com.whatcode.editor.CodeEditText
import com.whatcode.editor.TextEdit
import com.whatcode.editor.completion.RemoteWords
import com.whatcode.ui.AppTheme

/**
 * Joins the editor to the language servers (see [LspManager]): the file on screen is told to its server, what the server
 * finds wrong is drawn as wavy lines, its suggestions go into the completion list, and the ⋮ menu gets go to definition,
 * information, format, rename and the list of problems. One of these lives as long as the editor screen.
 */
internal class LspEditor(
    private val context: Context,
    private val editor: CodeEditText,
    private val handler: Handler,
    private val host: Host,
) : LspManager.Listener, RemoteWords {

    /** A file as the servers know it: the address that names it and the language of the editor it is in. */
    class Ident(val uri: String, val language: String)

    /** What the editor screen does for this class. */
    interface Host {
        /** The file on screen, or null when it has no name or place yet. */
        fun showing(): Ident?

        /** The addresses of every open file, the one on screen too. */
        fun openFiles(): Set<String>

        /** Brings the file [uri] to the screen with the cursor at [line] and [character] (both from 0); false when it cannot be opened. */
        fun open(uri: String, line: Int, character: Int): Boolean

        /** Makes [edits] in the open file [uri] that is not on screen; false when no open file has that address. */
        fun editTab(uri: String, edits: List<RangeEdit>): Boolean

        fun readOnly(): Boolean

        /** The path of the folder open in the editor, or null when there is none. */
        fun workspacePath(): String?

        /** The size of one indent and whether it is made of spaces, for formatting. */
        fun indent(): Pair<Int, Boolean>
    }

    /** One line of the ⋮ menu. */
    class Entry(val title: String, val run: () -> Unit)

    private val manager = LspManager({ lspSettings(context) }, { r -> handler.post(r) })
    private val managed = managedServers(context, { host.workspacePath() }, { r -> handler.post(r) })
    private val tickTask = object : Runnable {
        override fun run() {
            managed.tick()
            handler.postDelayed(this, TICK_MS)
        }
    }

    /** A language with a server at an address uses that one; every other language uses the servers the app starts. */
    private fun remote(language: String) = lspSettings(context).server(language) != null

    private fun stateOf(file: Ident): LspManager.State =
        if (remote(file.language)) manager.state(file.language) else managed.state(file.uri)

    private fun <T> ask(
        file: Ident,
        feature: LspServerSettings.Feature?,
        supports: (LspClient.Capabilities) -> Boolean,
        work: (LspClient) -> T,
        done: (T?, String?) -> Unit,
        firstOnly: Boolean = false,
        combine: (List<T>) -> T? = { LspMerge.firstNonEmpty(it) ?: it.firstOrNull() },
    ) {
        if (remote(file.language)) manager.ask(file.language, work, done)
        else managed.ask(file.uri, feature, supports, firstOnly, work, combine, done)
    }

    private var current: Ident? = null

    // Whether the language of the file on screen has a server switched on, so a keystroke in a file without one costs nothing.
    private var watching = false
    private var pending = false
    private var reloaded = false
    private var open: Set<String> = emptySet()
    private var lastFailure: String? = null
    private val problems = HashMap<String, List<Diagnostic>>()
    private val sendTask = Runnable { flush() }

    init {
        manager.listener = this
        managed.listener = this
        handler.postDelayed(tickTask, TICK_MS)
    }

    private fun usable(): Boolean = editor.text.length <= MAX_CHARS

    // ------------------------------------------------------------------ keeping the server told

    /**
     * The file on screen, or the open files, may be different: tells the servers. Cheap when nothing changed. [force]
     * looks again even then (the settings may have been changed).
     */
    fun refresh(force: Boolean = false) {
        val redo = force || reloaded
        reloaded = false
        val now = host.showing()?.takeIf { usable() }
        val before = current
        open = host.openFiles()
        if (before != null && now != null && before.uri == now.uri && before.language == now.language && !redo) {
            manager.retain(open)
            managed.retain(open)
            return
        }
        handler.removeCallbacks(sendTask)
        pending = false
        current = now
        if (redo) managed.settingsChanged()
        watching = now != null && (remote(now.language) || managed.handles(now.language))
        problems.keys.retainAll(open)
        if (now == null || !watching) {
            editor.problemMarks = emptyList()
        } else {
            val known = problems[now.uri]
            editor.problemMarks = if (known != null) Problems.marks(editor.text, known) else emptyList()
        }
        if (now != null) {
            val text = editor.text.toString()
            manager.fileShown(now.uri, now.language, text)
            if (remote(now.language)) managed.fileClosed(now.uri) else managed.fileShown(now.uri, now.language, text)
        }
        val keep = open + listOfNotNull(now?.uri)
        manager.retain(keep)
        managed.retain(keep)
    }

    /** The text was changed by the person typing: the server is told after a short pause. */
    fun textChanged() {
        if (current == null) {
            if (usable() && host.showing() != null) refresh(force = true)
            return
        }
        if (!usable()) {
            refresh(force = true)
            return
        }
        if (!watching) return
        pending = true
        handler.removeCallbacks(sendTask)
        handler.postDelayed(sendTask, SEND_DELAY_MS)
    }

    /** The whole text was put in again (a file was opened or read again): the next [refresh] sends it. */
    fun textReplaced() {
        reloaded = true
    }

    /** Sends what was typed to the server now. */
    private fun flush() {
        handler.removeCallbacks(sendTask)
        if (!pending) return
        pending = false
        val cur = current ?: return
        val text = editor.text.toString()
        manager.changed(cur.uri, text)
        managed.changed(cur.uri, text)
    }

    /** The file on screen was saved. */
    fun saved() {
        val cur = current ?: return
        if (!watching) return
        flush()
        val text = editor.text.toString()
        manager.saved(cur.uri, text)
        managed.saved(cur.uri, text)
    }

    /** A file that is not on screen was saved with [text] (changed by the save when [trimmed]). */
    fun savedOther(uri: String, text: String, trimmed: Boolean) {
        if (trimmed) {
            manager.changed(uri, text)
            managed.changed(uri, text)
        }
        manager.saved(uri, text)
        managed.saved(uri, text)
    }

    fun shutdown() {
        handler.removeCallbacks(sendTask)
        handler.removeCallbacks(tickTask)
        manager.shutdown()
        managed.shutdown()
    }

    // ------------------------------------------------------------------ what the servers say

    override fun diagnostics(uri: String, list: List<Diagnostic>) {
        val cur = current
        if (uri != cur?.uri && uri !in open) return
        if (list.isEmpty()) problems.remove(uri) else problems[uri] = list
        if (cur != null && uri == cur.uri && watching) editor.problemMarks = Problems.marks(editor.text, list)
    }

    override fun stateChanged() {
        val cur = current ?: return
        if (!watching) return
        val s = stateOf(cur)
        when (s.phase) {
            LspManager.Phase.FAILED -> {
                val key = "${s.address}|${s.message}"
                if (key != lastFailure) {
                    lastFailure = key
                    toast("Language server ${s.address ?: ""}: ${s.message ?: "could not connect"}")
                }
            }
            LspManager.Phase.READY -> lastFailure = null
            else -> {}
        }
    }

    // ------------------------------------------------------------------ suggestions

    override val available: Boolean
        get() {
            val cur = current ?: return false
            if (!watching) return false
            val s = stateOf(cur)
            return s.phase == LspManager.Phase.READY && s.capabilities?.completion == true
        }

    override val triggers: Set<Char>
        get() {
            val cur = current ?: return emptySet()
            return stateOf(cur).capabilities?.triggers ?: emptySet()
        }

    override fun suggest(cursor: Int, trigger: Char?, done: (List<CompletionEntry>?) -> Unit) {
        val cur = current
        if (cur == null) {
            done(null)
            return
        }
        flush()
        val (line, character) = Lsp.position(editor.text, cursor)
        ask(
            cur, LspServerSettings.Feature.COMPLETION, { it.completion }, { c -> c.completion(cur.uri, line, character, trigger) },
            { found, _ -> done(found) }, combine = { lists -> LspMerge.union(lists) { it.label to it.insert } },
        )
    }

    // ------------------------------------------------------------------ the menu

    /** What the ⋮ menu offers for the file on screen: nothing when its language has no server switched on. */
    fun menuEntries(): List<Entry> {
        val cur = current ?: return emptyList()
        if (!watching) return emptyList()
        val state = stateOf(cur)
        val out = ArrayList<Entry>()
        when (state.phase) {
            LspManager.Phase.FAILED -> out.add(Entry("Reconnect language server") {
                lastFailure = null
                if (remote(cur.language)) manager.retry(cur.language) else managed.retry(cur.uri)
                toast("Connecting to ${state.address ?: "the language server"}")
            })
            LspManager.Phase.READY -> {
                val caps = state.capabilities
                if (caps?.definition == true) out.add(Entry("Go to definition") { goToDefinition() })
                if (caps?.hover == true || Problems.at(editor.problemMarks, editor.selectionStart).isNotEmpty()) {
                    out.add(Entry("Show information") { showInformation(caps?.hover == true) })
                }
                if (caps?.formatting == true && !host.readOnly()) out.add(Entry("Format document") { format() })
                if (caps?.rename == true && !host.readOnly()) out.add(Entry("Rename symbol") { rename() })
            }
            else -> {}
        }
        val marks = editor.problemMarks
        if (marks.isNotEmpty()) {
            val (errors, warnings) = Problems.counts(marks)
            out.add(Entry("Problems ($errors errors, $warnings warnings)") { showProblems() })
        }
        return out
    }

    // ------------------------------------------------------------------ go to definition

    private fun goToDefinition() {
        val cur = current ?: return
        flush()
        val (line, character) = Lsp.position(editor.text, editor.selectionStart)
        ask(
            cur, null, { it.definition }, { c -> c.definition(cur.uri, line, character) },
            combine = { lists -> LspMerge.union(lists) { Triple(it.uri, it.line, it.character) } }, done = { places, why ->
            when {
                places == null -> toast(why ?: "The server did not answer")
                places.isEmpty() -> toast("No definition found")
                places.size == 1 -> openPlace(places[0])
                else -> choosePlace(places)
            }
        })
    }

    private fun openPlace(p: Location) {
        if (!host.open(p.uri, p.line, p.character)) toast("Cannot open ${label(p.uri)}")
    }

    private fun choosePlace(places: List<Location>) {
        val shown = places.take(50)
        val labels = shown.map { "${label(it.uri)}:${it.line + 1}\n${folder(it.uri)}" }.toTypedArray()
        AppTheme.dialogBuilder(context)
            .setTitle("Definitions")
            .setItems(labels) { _, which -> openPlace(shown[which]) }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, context) }
    }

    private fun label(uri: String): String = (Lsp.pathOf(uri) ?: uri).substringAfterLast('/').ifEmpty { uri }

    private fun folder(uri: String): String = Lsp.pathOf(uri)?.substringBeforeLast('/', "") ?: uri

    // ------------------------------------------------------------------ information

    private fun showInformation(askServer: Boolean) {
        val cur = current ?: return
        val here = Problems.at(editor.problemMarks, editor.selectionStart).joinToString("\n") { it.title }
        if (!askServer) {
            showText("Information", here)
            return
        }
        flush()
        val (line, character) = Lsp.position(editor.text, editor.selectionStart)
        ask(cur, LspServerSettings.Feature.HOVER, { it.hover }, { c -> c.hover(cur.uri, line, character) }, { text, why ->
            if (text == null && why != null && here.isEmpty()) {
                toast(why)
            } else {
                showText("Information", listOf(here, text.orEmpty()).filter { it.isNotBlank() }.joinToString("\n\n"))
            }
        })
    }

    private fun showText(title: String, body: String) {
        if (body.isBlank()) {
            toast("No information here")
            return
        }
        AppTheme.dialogBuilder(context)
            .setTitle(title)
            .setMessage(if (body.length > MAX_SHOWN) body.substring(0, MAX_SHOWN) + "\u2026" else body)
            .setPositiveButton("Close", null)
            .show().also { AppTheme.styleDialog(it, context) }
    }

    // ------------------------------------------------------------------ format and rename

    /** Replaces the text with [newText] as one undo step, changing only the stretch that differs, so folds and bookmarks stay. */
    private fun replaceText(newText: String): Boolean {
        val old = editor.text.toString()
        val splice = Lsp.splice(old, newText) ?: return false
        val cursor = splice.map(editor.selectionStart.coerceIn(0, old.length))
        editor.applyStep(TextEdit(splice.start, splice.end, splice.insert, cursor))
        return true
    }

    private fun format() {
        val cur = current ?: return
        flush()
        val before = editor.text.toString()
        val (size, spaces) = host.indent()
        ask(cur, LspServerSettings.Feature.FORMATTING, { it.formatting }, { c -> c.formatting(cur.uri, size, spaces) }, firstOnly = true, done = { edits, why ->
            when {
                edits == null -> toast(why ?: "The server did not answer")
                current?.uri != cur.uri || editor.text.toString() != before ->
                    toast("The text changed while the server worked. Try again.")
                edits.isEmpty() -> toast("Nothing to format")
                else -> toast(if (replaceText(Lsp.applyEdits(before, edits))) "Formatted" else "Already formatted")
            }
        })
    }

    private fun rename() {
        val cur = current ?: return
        val word = wordAt(editor.text, editor.selectionStart)
        if (word.isEmpty()) {
            toast("Put the cursor on a name first")
            return
        }
        val input = EditText(context).apply {
            setText(word)
            setSelection(0, word.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
        }
        AppTheme.dialogBuilder(context)
            .setTitle("Rename $word")
            .setView(input)
            .setPositiveButton("Rename") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty() && name != word && name.none { it.isWhitespace() }) renameTo(cur, name)
            }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, context) }
    }

    private fun renameTo(cur: Ident, name: String) {
        flush()
        val before = editor.text.toString()
        val (line, character) = Lsp.position(before, editor.selectionStart)
        ask(cur, null, { it.rename }, { c -> c.rename(cur.uri, line, character, name) }, firstOnly = true, done = ask@{ changes, why ->
            if (changes == null) {
                toast(why ?: "The server did not answer")
                return@ask
            }
            if (changes.isEmpty()) {
                toast("The server renamed nothing here")
                return@ask
            }
            if (current?.uri != cur.uri || editor.text.toString() != before) {
                toast("The text changed while the server worked, so nothing was renamed. Try again.")
                return@ask
            }
            var places = 0
            var otherPlaces = 0
            var otherFiles = 0
            var skipped = 0
            for ((uri, edits) in changes) {
                if (uri == cur.uri) {
                    replaceText(Lsp.applyEdits(before, edits))
                    places += edits.size
                } else if (host.editTab(uri, edits)) {
                    otherPlaces += edits.size
                    otherFiles++
                } else {
                    skipped++
                }
            }
            val said = StringBuilder("Renamed $places place${if (places == 1) "" else "s"} here")
            if (otherFiles > 0) said.append(" and $otherPlaces in $otherFiles other open file${if (otherFiles == 1) "" else "s"}")
            if (skipped > 0) said.append(". $skipped file${if (skipped == 1) " that is" else "s that are"} not open ${if (skipped == 1) "was" else "were"} not changed")
            toast(said.toString())
        })
    }

    /** The name the cursor is in or right after, or "". */
    private fun wordAt(text: CharSequence, at: Int): String {
        val i = at.coerceIn(0, text.length)
        var a = i
        var b = i
        while (a > 0 && isName(text[a - 1])) a--
        while (b < text.length && isName(text[b])) b++
        return text.subSequence(a, b).toString()
    }

    private fun isName(c: Char) = c == '_' || c == '$' || c.isLetterOrDigit()

    // ------------------------------------------------------------------ the list of problems

    private fun showProblems() {
        val marks = editor.problemMarks
        if (marks.isEmpty()) {
            toast("No problems")
            return
        }
        val places = Problems.positions(editor.text, marks)
        val count = minOf(marks.size, MAX_LISTED)
        val labels = Array(count) { i -> "${places[i].first + 1}:${places[i].second + 1}  ${marks[i].title}" }
        val title = if (marks.size > count) "Problems (first $count of ${marks.size})" else "Problems"
        AppTheme.dialogBuilder(context)
            .setTitle(title)
            .setItems(labels) { _, which ->
                val m = editor.problemMarks.getOrNull(which) ?: marks[which]
                editor.requestFocus()
                editor.jumpTo(m.start)
            }
            .setNegativeButton("Close", null)
            .show().also { AppTheme.styleDialog(it, context) }
    }

    private fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    private companion object {
        /** A text longer than this is not sent to a server. */
        const val MAX_CHARS = 3_000_000
        const val SEND_DELAY_MS = 400L
        const val TICK_MS = 5_000L
        const val MAX_LISTED = 300
        const val MAX_SHOWN = 6000
    }
}
