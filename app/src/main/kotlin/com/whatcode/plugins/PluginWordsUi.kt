package com.whatcode.plugins

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import com.whatcode.editor.CodeEditText
import com.whatcode.editor.EditorHooks
import com.whatcode.editor.completion.PluginWords
import com.whatcode.editor.completion.Suggestion
import com.whatcode.lsp.LspPopup
import com.whatcode.lsp.LspUiSettings
import com.whatcode.lsp.lspStore
import com.whatcode.plugins.api.PluginFile
import com.whatcode.plugins.runtime.Hook
import com.whatcode.plugins.runtime.PluginRunner
import com.whatcode.plugins.runtime.Providers
import com.whatcode.ui.AppTheme

/**
 * What plugins with `editor.complete` add to the editor: their suggestions in the completion list, and what they say
 * about a word, in a card over it, when it is tapped twice or a mouse rests on it. [file] is the file on screen, or
 * null while plugins are not up, and [version] its version. Used on the screen's thread only.
 */
internal class PluginWordsUi(
    private val runner: () -> PluginRunner,
    private val editor: CodeEditText,
    private val handler: Handler,
    private val file: () -> PluginFile?,
    private val version: () -> Long,
) : PluginWords, EditorHooks {

    private val settings = LspUiSettings(lspStore(editor.context))

    /** Over the line, so that the card of a language server, under it, stays in sight. */
    private val popup = LspPopup(editor, handler, { settings }, above = true)

    private var resting: Runnable? = null
    private var token = 0

    override val available: Boolean
        get() {
            val now = file() ?: return false
            return runner().provides(Hook.COMPLETE, now.language)
        }

    override fun suggest(cursor: Int, trigger: Char?, done: (List<Suggestion>) -> Unit) {
        val now = file() ?: return done(emptyList())
        val at = version()
        val text = editor.text
        val prefix = Providers.wordBefore(text, cursor)
        runner().provide(
            Hook.COMPLETE, now.language,
            { reads -> Providers.completionEvent(now, text, cursor, at, trigger, reads) },
        ) { answers ->
            done(
                Providers.matching(answers, prefix).map { (name, c) ->
                    Suggestion(
                        c.label, c.insert, listOfNotNull(c.detail, name).joinToString(" \u00B7 "),
                        Providers.kindNumber(c.kind), prefixMatch = c.label.startsWith(prefix, ignoreCase = true),
                    )
                },
            )
        }
    }

    private fun explain(offset: Int) {
        val now = file() ?: return
        if (offset < 0 || !runner().provides(Hook.HOVER, now.language)) return
        val text = editor.text
        val word = Providers.wordAt(text, offset)
        if (word.isEmpty()) return
        val at = version()
        val mine = ++token
        runner().provide(Hook.HOVER, now.language, { reads -> Providers.hoverEvent(now, text, offset, at, reads) }) { answers ->
            if (mine != token || version() != at || file()?.id != now.id) return@provide
            val accent = AppTheme.palette(editor.context).accent
            val cards = answers.mapNotNull { a ->
                Providers.hover(a.answer)?.let { h ->
                    LspPopup.Card(accent, listOfNotNull(a.pluginName, h.title).joinToString(" \u00B7 "), h.text)
                }
            }
            if (cards.isEmpty()) return@provide
            var start = offset.coerceIn(0, editor.text.length)
            while (start > 0 && Providers.isWordChar(editor.text[start - 1])) start--
            val copy = LspPopup.Action("Copy") {
                val clip = editor.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clip.setPrimaryClip(ClipData.newPlainText("From a plugin", cards.joinToString("\n\n") { it.body.toString() }))
            }
            popup.show(offset, start, start + word.length, cards, listOf(copy))
        }
    }

    private fun stopResting() {
        resting?.let { handler.removeCallbacks(it) }
        resting = null
    }

    override fun tapped(offset: Int, again: Boolean) {
        if (again) explain(offset) else if (!popup.covers(offset)) dismiss()
    }

    override fun hovered(offset: Int) {
        stopResting()
        if (offset < 0 || popup.covers(offset)) return
        val task = Runnable { explain(offset) }
        resting = task
        handler.postDelayed(task, REST_MS)
    }

    override fun scrolled() = dismiss()

    override fun cursorMoved() {
        if (popup.showing && popup.age() > 250 && !popup.covers(editor.selectionStart)) dismiss()
    }

    override fun typed(typed: Char) = dismiss()

    fun dismiss() {
        stopResting()
        token++
        popup.dismiss()
    }

    private companion object {
        const val REST_MS = 600L
    }
}
