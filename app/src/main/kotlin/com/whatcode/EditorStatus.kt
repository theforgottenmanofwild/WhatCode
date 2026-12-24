package com.whatcode

import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.TextView
import com.whatcode.bigfile.LargeFileText
import com.whatcode.editor.CodeEditText
import com.whatcode.editor.Family
import com.whatcode.editor.Lang
import com.whatcode.editor.LineCounter
import com.whatcode.editor.LineEndings
import com.whatcode.editor.Outline
import com.whatcode.plugins.ui.PluginStatusItem
import com.whatcode.plugins.ui.StatusLine
import com.whatcode.plugins.ui.Surface
import com.whatcode.ui.AppTheme

/**
 * The status bar under the editor: line and column, the number of characters, the language and the line ending.
 * The editor's text watcher tells it about edits ([beforeEdit], [onEdit], [afterEdit]); [refresh] draws it again.
 */
internal class EditorStatus(
    context: Context,
    palette: AppTheme.Palette,
    private val handler: Handler,
    private val editor: () -> CodeEditText,
    private val lang: () -> Lang,
) {
    private val label = TextView(context).apply {
        val density = context.resources.displayMetrics.density
        setTextColor(palette.onStatus)
        textSize = 12f
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        maxLines = 1
        gravity = Gravity.CENTER_VERTICAL
        setPadding((14 * density).toInt(), (7 * density).toInt(), (14 * density).toInt(), (7 * density).toInt())
    }

    /** The bar: one line, which scrolls sideways when it does not fit. */
    val view = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength((24 * context.resources.displayMetrics.density).toInt())
        overScrollMode = View.OVER_SCROLL_NEVER
        isFillViewport = true
        setBackgroundColor(palette.status)
        addView(label)
    }

    /** Remembers where the line count reached, so the status bar does not count a big file from its start each time. */
    private val lineCounter = LineCounter()

    /** True while the text holds a line longer than the limit of Settings > Tools > Code editor > Large files; the bar says what that means. */
    var longLines = false

    /** True while the tab is read-only (e.g. an archive entry or locked tab). */
    var readOnly = false

    /** What the language server of the file says (see LspEditor.statusText); shown first, so a narrow screen has it. */
    var server = ""
        set(v) {
            if (field == v) return
            field = v
            refresh()
        }

    /** Called when [server] in the bar is tapped. */
    var onServerTap: (() -> Unit)? = null
    private var serverSpot = IntRange.EMPTY

    /** The status items of plugins, shown after the bar's own text. */
    var pluginItems: List<Surface<PluginStatusItem>> = emptyList()
        set(v) {
            field = v
            refresh()
        }

    var onPluginTap: ((StatusLine.Spot) -> Unit)? = null
    private var pluginSpots: List<StatusLine.Spot> = emptyList()

    /** Short name of the tab's active character encoding (tappable). */
    var encodingLabel = "UTF-8"

    /** True while the text is big enough for large file mode to have turned something off (see Settings > Tools > Code editor > Large files). */
    var largeMode = false

    /** True when Settings > Tools > Code editor > Bars and chrome asks for the current scope in the bar. */
    var showScope = true
        set(v) {
            if (field == v) return
            field = v
            symbols = null
            refresh()
        }

    /** The outline of the text as last read, and the language it was read for; null when there is none to use. */
    private var symbols: List<Outline.Symbol>? = null
    private var symbolsLang: String? = null
    private var scopePending = false
    private val scopeTask = Runnable { readSymbols() }

    private fun scopeWanted() = showScope && !largeMode && lang().family != Family.PLAIN && editor().text.length <= SCOPE_MAX_CHARS

    /** Reads the outline again after [delay] ms, so typing does not read it at every key. */
    private fun scheduleScope(delay: Long) {
        handler.removeCallbacks(scopeTask)
        scopePending = true
        handler.postDelayed(scopeTask, delay)
    }

    /** Reads the outline of a text that is not big, a moment after the last edit, and draws the bar again. */
    private fun readSymbols() {
        scopePending = false
        if (!scopeWanted()) {
            symbols = null
            return
        }
        symbols = Outline.find(editor().text, lang())
        symbolsLang = lang().name
        refresh()
    }

    /**
     * What holds the cursor according to a language server, outermost first, for the offset it is given; null when no
     * server has said, and then the scope is found by the indentation of the lines. See `LspEditor.scopeNames`.
     */
    var serverScope: ((Int) -> List<String>?)? = null

    /** Called when the scope in the bar is tapped and it came from a language server. Returns false if it does nothing, so [onTap] runs instead. */
    var onScopeTap: (() -> Boolean)? = null
    private var scopeSpot = IntRange.EMPTY
    private var scopeFromServer = false

    /** The scope of the cursor for the bar, with its leading separator; empty when there is none to show. */
    private fun scopeText(text: CharSequence, pos: Int): String {
        scopeFromServer = false
        if (!scopeWanted()) return ""
        val named = serverScope?.invoke(pos)
        if (named != null) {
            val path = Outline.labelOf(named)
            scopeFromServer = path.isNotEmpty()
            return if (path.isEmpty()) "" else "  \u00B7  $path"
        }
        val found = symbols
        if (found == null || symbolsLang != lang().name) {
            if (!scopePending) scheduleScope(0)
            return ""
        }
        val label = Outline.label(Outline.scopeAt(found, text, pos))
        return if (label.isEmpty()) "" else "  \u00B7  $label"
    }

    /** Called when the bar is tapped anywhere but on the line ending (or there too, if that is not taken). */
    var onTap: (() -> Unit)? = null

    /** Called when the line and column in the bar are tapped. */
    var onPositionTap: (() -> Unit)? = null
    private var positionSpot = IntRange.EMPTY

    /** Called when the line ending in the bar is tapped. Returns false if it does nothing, so [onTap] runs instead. */
    var onLineEndingTap: (() -> Boolean)? = null

    /** Called when the encoding label in the bar is tapped. */
    var onEncodingTap: (() -> Boolean)? = null

    /** Where in the bar's text the line ending is, with a little room on both sides for a finger. */
    private var endingSpot = IntRange.EMPTY
    private var encodingSpot = IntRange.EMPTY

    /** The place in the text the finger lifted from, or -1 for a click that was no touch. */
    private var tappedAt = -1

    init {
        label.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) tappedAt = label.getOffsetForPosition(event.x, event.y)
            false
        }
        label.setOnClickListener {
            val at = tappedAt
            tappedAt = -1
            val item = StatusLine.hit(pluginSpots, at)
            when {
                item != null -> onPluginTap?.invoke(item)
                at in serverSpot -> onServerTap?.invoke()
                at in positionSpot -> onPositionTap?.invoke()
                at in endingSpot && onLineEndingTap?.invoke() == true -> Unit
                at in encodingSpot && onEncodingTap?.invoke() == true -> Unit
                at in scopeSpot && onScopeTap?.invoke() == true -> Unit
                else -> onTap?.invoke()
            }
        }
    }

    /** The line and column of [pos] in the showing text, both from 1. */
    fun positionOf(pos: Int): Pair<Int, Int> {
        val at = lineCounter.locate(editor().text, pos.coerceIn(0, editor().text.length))
        return at.line to at.column
    }

    fun refresh() {
        val text = editor().text
        val pos = editor().selectionStart.coerceIn(0, text.length)
        val at = lineCounter.locate(text, pos)
        val ending = lineEnding?.let { "  \u00B7  ${it.label}" } ?: ""
        val enc = "  \u00B7  $encodingLabel"
        val ro = if (readOnly) "  \u00B7  Read-only" else ""
        val long = if (!longLines) "" else if (lang().family == Family.PLAIN) "  \u00B7  Long lines: not wrapped" else "  \u00B7  Long lines: not coloured or wrapped"
        val big = if (largeMode) "  \u00B7  ${LargeFileText.STATUS}" else ""
        val scope = scopeText(text, pos)
        val first = if (server.isEmpty()) "" else "$server  \u00B7  "
        serverSpot = if (server.isEmpty()) IntRange.EMPTY else 0..(server.length + 1)
        val position = "Ln ${at.line}, Col ${at.column}"
        // Starts just before the text, for a finger, but not inside the server's words.
        positionSpot = maxOf(0, first.length - 1)..(first.length + position.length)
        val head = "$first$position  \u00B7  ${text.length} chars  \u00B7  ${lang().name}"
        endingSpot = if (ending.isEmpty()) IntRange.EMPTY else (head.length + 2)..(head.length + ending.length + 1)
        val encStart = head.length + ending.length
        encodingSpot = (encStart + 2)..(encStart + enc.length + 1)
        // A little room on both sides, as for the line ending, for a finger.
        val scopeStart = head.length + ending.length + enc.length + ro.length
        scopeSpot = if (scopeFromServer && scope.isNotEmpty()) (scopeStart + 1)..(scopeStart + scope.length + 1) else IntRange.EMPTY
        val laid = StatusLine.lay("$head$ending$enc$ro$scope$long$big", pluginItems)
        pluginSpots = laid.spots
        label.text = laid.text
    }

    /** The line ending of the showing text; null while a big file is still being scanned. */
    private var lineEnding: LineEndings.Kind? = LineEndings.Kind.LF

    /** Counts the scans, so that the answer of an old one (a text since edited or replaced) is thrown away. */
    @Volatile
    private var lineEndingRun = 0
    private val lineEndingTask = Runnable {
        val before = lineEnding
        updateLineEnding(fresh = false)
        if (lineEnding != before) refresh()
    }

    /** Set by the text watcher when an edit added or removed a `\n` or `\r`. */
    private var lineBreakEdited = false

    /** True if the [len] characters of [s] from [start] hold a line break. Stops at the first one. */
    private fun hasLineBreak(s: CharSequence, start: Int, len: Int): Boolean {
        val end = (start + len).coerceAtMost(s.length)
        for (i in start.coerceAtLeast(0) until end) {
            val c = s[i]
            if (c == '\n' || c == '\r') return true
        }
        return false
    }

    /**
     * Works out the line ending of the showing text. A small text is scanned at once. A big one is scanned off the
     * main thread, so typing and opening stay quick; until it is done the status bar leaves the ending out when
     * [fresh] (a different text was just loaded), and keeps showing the last one otherwise.
     */
    private fun updateLineEnding(fresh: Boolean) {
        val run = ++lineEndingRun
        val snapshot = editor().text.toString()
        if (snapshot.length <= LineEndings.SYNC_LIMIT) {
            lineEnding = LineEndings.detect(snapshot)
            return
        }
        if (fresh) lineEnding = null
        Thread {
            val kind = LineEndings.detect(snapshot) { run != lineEndingRun }
            if (kind != null) handler.post {
                if (run == lineEndingRun && kind != lineEnding) {
                    lineEnding = kind
                    refresh()
                }
            }
        }.start()
    }

    /** [count] characters at [start] of [s] are about to be replaced. */
    fun beforeEdit(s: CharSequence?, start: Int, count: Int) {
        lineCounter.edited(start)
        if (s != null && hasLineBreak(s, start, count)) lineBreakEdited = true
    }

    /** [count] characters were put into [s] at [start]. */
    fun onEdit(s: CharSequence?, start: Int, count: Int) {
        lineCounter.edited(start)
        if (s != null && hasLineBreak(s, start, count)) lineBreakEdited = true
    }

    /**
     * The text changed. A different text was loaded when [loading]: its line ending is found now. Otherwise only an
     * edit that touched a line break can change it, so ordinary typing costs nothing here.
     */
    fun afterEdit(loading: Boolean) {
        handler.removeCallbacks(lineEndingTask)
        if (loading) {
            updateLineEnding(fresh = true)
        } else if (lineBreakEdited) {
            handler.postDelayed(lineEndingTask, 150)
        }
        lineBreakEdited = false
        if (scopeWanted()) scheduleScope(if (loading) 0 else SCOPE_DELAY_MS) else symbols = null
        refresh()
    }

    private companion object {
        /** A text with more characters than this shows no scope: reading its outline after each edit would cost too much. */
        const val SCOPE_MAX_CHARS = 200_000

        /** The wait after the last edit before the outline is read again. */
        const val SCOPE_DELAY_MS = 250L
    }
}
