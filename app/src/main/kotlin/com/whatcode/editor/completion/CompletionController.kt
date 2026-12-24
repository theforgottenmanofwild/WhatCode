package com.whatcode.editor.completion

import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.widget.Toast
import com.whatcode.editor.CodeEditText
import com.whatcode.editor.EditorTuning
import com.whatcode.editor.TextEdit
import com.whatcode.lsp.CompletionEdits
import com.whatcode.lsp.CompletionEntry
import com.whatcode.lsp.CompletionRank
import com.whatcode.lsp.RangeEdit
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

    /** What the person chose about the list; read each time a list is made. */
    class Options(
        val fuzzy: Boolean = true,
        val max: Int = 40,
        val details: Boolean = true,
        val kinds: Boolean = true,
        val rows: Int = 6,
        val imports: Boolean = true,
    )

    val options: Options get() = Options()

    /** The changes elsewhere that choosing [entry] asks for (an import line); [done] is called on the main thread. */
    fun extras(entry: CompletionEntry, done: (List<RangeEdit>) -> Unit) = done(entry.additional)
}

/** What plugins add to the list (see [com.whatcode.plugins.PluginWordsUi]). */
internal interface PluginWords {
    /** True while some plugin makes suggestions for the file on screen. */
    val available: Boolean

    /** Asks for suggestions at [cursor]; [done] is called once on the main thread. */
    fun suggest(cursor: Int, trigger: Char?, done: (List<Suggestion>) -> Unit)
}

/**
 * Word completion for one editor: waits a moment after a letter is typed, looks for words on another thread (see
 * [WordCompletion.suggest]), shows them in a [CompletionPopup] and puts the chosen one in as one undo step. Only a
 * stretch of the text around the cursor is copied, so it takes the same time in a small file and in a huge one.
 *
 * When [remote] is there, its suggestions come first (those that fit the typed letters best at the top, see
 * [CompletionRank]) and the words fill what is left, and a trigger character such as `.` brings the list up before any
 * letter is typed. A suggestion that asks for an import line makes it in the same undo step.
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

    /** Suggestions of plugins, listed after the server's, or null. */
    var plugins: PluginWords? = null

    private val handler = Handler(Looper.getMainLooper())
    private val popup = CompletionPopup(editor) { accept(it) }

    // Changes whenever the text changes or the work is dropped, so a result that comes back late can be told from a fresh one.
    @Volatile private var generation = 0
    private var shownStart = -1
    private var shownLength = 0
    private var manual = false
    private var triggerChar: Char? = null

    // The lines of the list on screen, in the order shown.
    private var shown: List<Suggestion> = emptyList()

    private val look = Runnable { start() }

    val showing: Boolean get() = popup.showing

    private fun server(): RemoteWords? = remote?.takeIf { it.available }

    private fun plugged(): PluginWords? = plugins?.takeIf { it.available }

    /**
     * An edit was made. [typedLetter] is true for one letter, digit or underscore typed (or deleted next to a word).
     * [typed] is the one character that was typed, if one was.
     */
    fun changed(typedLetter: Boolean, typed: Char? = null) {
        generation++
        handler.removeCallbacks(look)
        val remote = server()
        val plugged = plugged()
        val trigger = typed?.takeIf { (remote != null && it in remote.triggers) || (plugged != null && it in EditorTuning.current.pluginTriggers) }
        if ((!enabled && remote == null && plugged == null) || (!typedLetter && trigger == null)) {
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
        if (!enabled && server() == null && plugged() == null) {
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

    /**
     * Puts the line at [index] of the list, or the chosen one, in place of the letters typed so far. Returns false when
     * there is nothing to put in.
     */
    fun accept(index: Int? = null): Boolean {
        val chosen = (if (index != null) shown.getOrNull(index) else popup.selectedItem) ?: return false
        val insert = chosen.insert
        val cursor = editor.selectionStart
        val entry = chosen.entry
        val from = if (cursor == editor.selectionEnd) {
            val word = WordCompletion.prefixStart(editor.text, cursor).takeIf { it >= 0 } ?: if (shownStart == cursor) cursor else -1
            // A server may replace more than the word, such as `back-` of a CSS property or the `<` of a tag.
            if (entry == null) word else CompletionEdits.start(editor.text, cursor, word, entry.replaceLine, entry.replaceChar)
        } else {
            -1
        }
        val remote = server()
        val inner = entry?.insertCursor
        val end = from + (inner?.coerceIn(0, insert.length) ?: insert.length)
        cancel()
        if (from < 0) return false
        if (entry == null || remote == null || !remote.options.imports) {
            editor.applyStep(TextEdit(from, cursor, insert, end))
            return true
        }
        val before = editor.text.toString()
        if (entry.additional.isNotEmpty()) {
            // The server sent the other changes with the suggestion: all of them are one undo step.
            val plan = CompletionEdits.plan(before, from, cursor, insert, entry.additional, inner)
            editor.applyJoined(plan.spans, plan.cursor)
            return true
        }
        editor.applyStep(TextEdit(from, cursor, insert, end))
        val after = editor.text.toString()
        remote.extras(entry) { extras ->
            if (extras.isEmpty() || editor.text.toString() != after) return@extras
            val spans = CompletionEdits.afterwards(before, from, cursor, insert, extras)
            if (spans.isEmpty()) return@extras
            val at = editor.selectionStart
            var moved = at
            for ((a, b, with) in spans) if (b <= at) moved += with.length - (b - a)
            editor.applyJoined(spans, moved)
        }
        return true
    }

    private fun start() {
        val text = editor.text
        val cursor = editor.selectionStart
        if (cursor != editor.selectionEnd || cursor < 0) return popup.dismiss()
        val trigger = triggerChar
        val from = WordCompletion.prefixStart(text, cursor)
        // A trigger character brings the list up with no letters typed yet; the list then starts at the cursor.
        if (from < 0 && (trigger == null || (server() == null && plugged() == null))) return popup.dismiss()
        val begin = if (from >= 0) from else cursor
        val length = cursor - begin
        if (!manual && trigger == null && length < minLetters) return popup.dismiss()

        val mine = ++generation
        val wasManual = manual
        if (from < 0 || !enabled) {
            present(mine, cursor, begin, length, wasManual, emptyList(), trigger)
            return
        }
        val a = maxOf(0, cursor - EditorTuning.current.wordsAround)
        val b = minOf(text.length, cursor + EditorTuning.current.wordsAround)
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

    /** Shows [words], after the server's and the plugins' suggestions. Drops everything if the text moved on meanwhile. */
    private fun present(mine: Int, cursor: Int, begin: Int, length: Int, wasManual: Boolean, words: List<String>, trigger: Char?) {
        if (stale(mine, cursor)) return
        val remote = server()
        val plugged = plugged()
        if (remote == null && plugged == null) {
            show(words.map { Suggestion(it, it) }, cursor, begin, length, wasManual, Look(details = false, kinds = false, rows = EditorTuning.current.popupRows))
            return
        }
        var entries: List<CompletionEntry> = emptyList()
        var added: List<Suggestion> = emptyList()
        // Both are asked at once, and the list is made when both have answered.
        var waiting = listOfNotNull(remote, plugged).size
        fun answered() {
            if (--waiting > 0 || stale(mine, cursor)) return
            val prefix = editor.text.subSequence(begin, cursor).toString()
            val o = remote?.options ?: RemoteWords.Options()
            val list = ArrayList<Suggestion>()
            val seen = HashSet<String>()
            // Some lines are kept for the plugins, so that a long list of the server's does not leave them none.
            val room = o.max - minOf(added.size, o.max * EditorTuning.current.pluginShare / 100)
            for (e in CompletionRank.order(entries, prefix, o.fuzzy)) {
                if (list.size >= room) break
                // The same name from two places (two packages) is two lines, told apart by their notes.
                if (!seen.add(e.label + "\u0000" + e.detail.orEmpty())) continue
                list.add(Suggestion(e.label, e.insert, e.detail, e.kind, e.deprecated, e, e.label.startsWith(prefix, ignoreCase = true)))
            }
            list.addAll(added.take(o.max - list.size))
            val labels = list.map { it.label }.toHashSet()
            var more = EditorTuning.current.wordCount
            for (w in words) {
                if (list.size >= o.max || more <= 0) break
                if (w !in labels) {
                    list.add(Suggestion(w, w))
                    more--
                }
            }
            show(list, cursor, begin, length, wasManual, Look(o.details, o.kinds, o.rows))
        }
        remote?.suggest(cursor, trigger) {
            entries = it ?: emptyList()
            answered()
        }
        plugged?.suggest(cursor, trigger) {
            added = it
            answered()
        }
    }

    private fun stale(mine: Int, cursor: Int): Boolean =
        mine != generation || editor.selectionStart != cursor || editor.selectionEnd != cursor

    private fun show(list: List<Suggestion>, cursor: Int, begin: Int, length: Int, wasManual: Boolean, look: Look) {
        shownStart = begin
        shownLength = length
        shown = list
        if (list.isEmpty() && wasManual) {
            Toast.makeText(editor.context, "No words to suggest", Toast.LENGTH_SHORT).show()
        }
        popup.show(list, length, cursor, look)
    }

    private companion object {
        val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "word-completion").apply { isDaemon = true } }
    }
}
