package com.whatcode.editor.completion

import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.widget.Toast
import com.whatcode.editor.CodeEditText
import com.whatcode.editor.TextEdit
import com.whatcode.lsp.CompletionEntry
import com.whatcode.settings.EditorSettings
import java.util.concurrent.Executors

/** A second place the suggestions can come from: a language server (see [com.whatcode.lsp.LspEditor]). */
internal interface RemoteWords {
    /** True while the file on screen has a connected server that makes suggestions. */
    val available: Boolean

    /** The characters that bring the suggestions up as soon as they are typed (such as `.`). */
    val triggers: Set<Char>

    /** Asks for the suggestions at [cursor]; [done] is called on the main thread, with null when there is no answer. */
    fun suggest(cursor: Int, trigger: Char?, done: (List<CompletionEntry>?) -> Unit)
}

/**
 * Word completion for one editor: waits a moment after a letter is typed, looks for words on another thread (see
 * [WordCompletion.suggest]), shows them in a [CompletionPopup] and puts the chosen one in as one undo step. Only a
 * stretch of the text around the cursor is copied, so it takes the same time in a small file and in a huge one.
 *
 * When [remote] is there, its suggestions come first and the words fill what is left, and a trigger character such
 * as `.` brings the list up before any letter is typed.
 */
internal class CompletionController(private val editor: CodeEditText) {

    var enabled = EditorSettings.DEFAULT_COMPLETION
    var minLetters = EditorSettings.DEFAULT_COMPLETION_MIN
    var delayMs = EditorSettings.DEFAULT_COMPLETION_DELAY
    var otherFiles = EditorSettings.DEFAULT_COMPLETION_OTHER
    var acceptWithEnter = EditorSettings.DEFAULT_COMPLETION_ENTER

    /** The texts of the other open tabs, asked for when suggestions are looked for. */
    var others: () -> List<String> = { emptyList() }

    /** Suggestions from a language server, or null for words only. */
    var remote: RemoteWords? = null

    private val handler = Handler(Looper.getMainLooper())
    private val popup = CompletionPopup(editor) { accept(it) }

    // Changes whenever the text changes or the work is dropped, so a result that comes back late can be told from a fresh one.
    @Volatile private var generation = 0
    private var shownStart = -1
    private var shownLength = 0
    private var manual = false
    private var triggerChar: Char? = null

    // What a suggestion of the server puts in, when that is not the words that are shown.
    private val insertFor = HashMap<String, String>()

    private val look = Runnable { start() }

    val showing: Boolean get() = popup.showing

    private fun server(): RemoteWords? = remote?.takeIf { it.available }

    /**
     * An edit was made. [typedLetter] is true for one letter, digit or underscore typed (or deleted next to a word).
     * [typed] is the one character that was typed, if one was.
     */
    fun changed(typedLetter: Boolean, typed: Char? = null) {
        generation++
        handler.removeCallbacks(look)
        val remote = server()
        val trigger = typed?.takeIf { remote != null && it in remote.triggers }
        if ((!enabled && remote == null) || (!typedLetter && trigger == null)) {
            popup.dismiss()
            return
        }
        manual = false
        triggerChar = trigger
        handler.postDelayed(look, delayMs.toLong())
    }

    /** Drops what is waiting and hides the list. */
    fun cancel() {
        generation++
        handler.removeCallbacks(look)
        popup.dismiss()
    }

    /** The cursor moved: the list goes unless the cursor is still in the word it was made for. */
    fun cursorMoved() {
        if (!popup.showing) return
        val a = editor.selectionStart
        val b = editor.selectionEnd
        if (a != b) return cancel()
        val start = WordCompletion.prefixStart(editor.text, a)
        // A list that a trigger character brought up has no letters yet: it stays while the cursor stays.
        val same = if (start >= 0) start == shownStart else shownLength == 0 && a == shownStart
        if (!same) cancel()
    }

    /** Asks for suggestions now, whatever [minLetters] says (the Complete key and Ctrl+Space). */
    fun trigger() {
        if (!enabled && server() == null) {
            Toast.makeText(editor.context, "Word completion is turned off in Settings > Tools > Code editor > Completion", Toast.LENGTH_SHORT).show()
            return
        }
        generation++
        handler.removeCallbacks(look)
        manual = true
        triggerChar = null
        start()
    }

    fun move(by: Int) = popup.move(by)

    /** The text scrolled, so the list would be in the wrong place: it goes, and the next letter brings it back. */
    fun scrolled() = popup.dismiss()

    /** Puts [word], or the chosen one, in place of the letters typed so far. Returns false when there is nothing to put in. */
    fun accept(word: String? = null): Boolean {
        val chosen = word ?: popup.selectedWord ?: return false
        val insert = insertFor[chosen] ?: chosen
        val cursor = editor.selectionStart
        val from = if (cursor == editor.selectionEnd) {
            WordCompletion.prefixStart(editor.text, cursor).takeIf { it >= 0 } ?: if (shownStart == cursor) cursor else -1
        } else {
            -1
        }
        cancel()
        if (from < 0) return false
        editor.applyStep(TextEdit(from, cursor, insert, from + insert.length))
        return true
    }

    private fun start() {
        val text = editor.text
        val cursor = editor.selectionStart
        if (cursor != editor.selectionEnd || cursor < 0) return popup.dismiss()
        val trigger = triggerChar
        val from = WordCompletion.prefixStart(text, cursor)
        // A trigger character brings the list up with no letters typed yet; the list then starts at the cursor.
        if (from < 0 && (trigger == null || server() == null)) return popup.dismiss()
        val begin = if (from >= 0) from else cursor
        val length = cursor - begin
        if (!manual && trigger == null && length < minLetters) return popup.dismiss()

        val mine = ++generation
        val wasManual = manual
        if (from < 0 || !enabled) {
            present(mine, cursor, begin, length, wasManual, emptyList(), trigger)
            return
        }
        val a = maxOf(0, cursor - WordCompletion.AROUND)
        val b = minOf(text.length, cursor + WordCompletion.AROUND)
        val window = TextUtils.substring(text, a, b)
        val prefix = window.substring(from - a, cursor - a)
        val rest = if (otherFiles) others() else emptyList()
        pool.execute {
            val found = try {
                WordCompletion.suggest(window, cursor - a, prefix, rest, stop = { mine != generation })
            } catch (_: WordCompletion.Stopped) {
                return@execute
            }
            handler.post { present(mine, cursor, begin, length, wasManual, found, trigger) }
        }
    }

    /** Shows [words], after the server's suggestions when there is a server. Drops everything if the text moved on meanwhile. */
    private fun present(mine: Int, cursor: Int, begin: Int, length: Int, wasManual: Boolean, words: List<String>, trigger: Char?) {
        if (stale(mine, cursor)) return
        val remote = server()
        if (remote == null) {
            insertFor.clear()
            show(words, cursor, begin, length, wasManual)
            return
        }
        val prefix = editor.text.subSequence(begin, cursor).toString()
        remote.suggest(cursor, trigger) { entries ->
            if (stale(mine, cursor)) return@suggest
            insertFor.clear()
            val labels = ArrayList<String>()
            val wanted = (entries ?: emptyList()).filter { it.label.startsWith(prefix, ignoreCase = true) && it.insert != prefix }
            // The ones with the capitals as typed come first; the server's own order is kept within each group.
            for (e in wanted.sortedBy { !it.label.startsWith(prefix) }) {
                if (labels.size >= WordCompletion.DEFAULT_LIMIT) break
                if (insertFor.containsKey(e.label)) continue
                insertFor[e.label] = e.insert
                labels.add(e.label)
            }
            for (w in words) {
                if (labels.size >= WordCompletion.DEFAULT_LIMIT) break
                if (w !in insertFor) labels.add(w)
            }
            show(labels, cursor, begin, length, wasManual)
        }
    }

    private fun stale(mine: Int, cursor: Int): Boolean =
        mine != generation || editor.selectionStart != cursor || editor.selectionEnd != cursor

    private fun show(list: List<String>, cursor: Int, begin: Int, length: Int, wasManual: Boolean) {
        shownStart = begin
        shownLength = length
        if (list.isEmpty() && wasManual) {
            Toast.makeText(editor.context, "No words to suggest", Toast.LENGTH_SHORT).show()
        }
        popup.show(list, length, cursor)
    }

    private companion object {
        val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "word-completion").apply { isDaemon = true } }
    }
}
