package com.whatcode.editor

import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import com.whatcode.lsp.SemanticRuns
import com.whatcode.lsp.SemanticTokens

/** A colour a language server chose for a name, put on top of the colour the built-in highlighter gave it. [role] null is the ordinary text colour. */
class SemanticSpan(val role: SyntaxRole?, color: Int) : ForegroundColorSpan(color)

/** A line through a name the server says is deprecated. */
class SemanticStrike : StrikethroughSpan()

/**
 * The colours a language server gives to names, drawn over the editor's own highlighting (see [SemanticTokens]).
 *
 * They are spans of the text itself, so while a person types they move with the text and do not jump, until the server
 * has read the change and sends new ones. The text is never changed. Android decides which of two colour spans on the
 * same letters wins by the order they were put on, and [Highlighter] puts its own on again after every pause in
 * typing, so [restyle] puts these on again after it, on the stretch that was just coloured. The colours come from the
 * current [SyntaxScheme], so a change of theme or of the colours chosen takes effect there too.
 *
 * Use it from the main thread only.
 */
class SemanticLayer(private val editor: CodeEditText) {

    /**
     * The colours of the syntax roles now; set by [EditorColouring] when it colours the text, and null while syntax
     * highlighting is off, when the text keeps one colour and a server's colours are left off too.
     */
    var scheme: SyntaxScheme? = null
        set(v) {
            val was = field
            field = v
            if (v == null && was != null) clear()
            if (was == null && v != null) onReady?.invoke()
        }

    /** Called when the colours come back (syntax highlighting was switched on), so the server can be asked again. */
    var onReady: (() -> Unit)? = null

    /** Draw a line through deprecated names. */
    var strike = true

    private fun colorOf(role: SyntaxRole?, s: SyntaxScheme): Int = if (role == null) editor.currentTextColor else s.color(role)

    /** Takes every semantic colour off the text. */
    fun clear() {
        val e = editor.text
        for (sp in e.getSpans(0, e.length, SemanticSpan::class.java)) e.removeSpan(sp)
        for (sp in e.getSpans(0, e.length, SemanticStrike::class.java)) e.removeSpan(sp)
    }

    /** Puts [runs] on the text in place of the ones there. Does nothing, and leaves what is there, before the editor has its colours. */
    fun replace(runs: SemanticRuns) {
        val s = scheme ?: return
        clear()
        val e = editor.text
        val length = e.length
        for (i in 0 until runs.size) {
            val from = runs.from[i]
            val to = minOf(runs.to[i], length)
            if (from < 0 || to <= from) continue
            val code = runs.code[i]
            e.setSpan(SemanticSpan(SemanticTokens.roleOf(code), colorOf(SemanticTokens.roleOf(code), s)), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (strike && code and SemanticTokens.DEPRECATED_BIT != 0) e.setSpan(SemanticStrike(), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /**
     * Puts the semantic colours of the stretch [from] to [to] on again, after the syntax colours of it were. Each keeps
     * the place it has now, which is where the typing moved it.
     */
    fun restyle(from: Int, to: Int) {
        val s = scheme ?: return
        val e = editor.text
        val a = from.coerceIn(0, e.length)
        val b = to.coerceIn(a, e.length)
        for (sp in e.getSpans(a, b, SemanticSpan::class.java)) {
            val start = e.getSpanStart(sp)
            val end = e.getSpanEnd(sp)
            e.removeSpan(sp)
            if (end > start) e.setSpan(SemanticSpan(sp.role, colorOf(sp.role, s)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** True while some semantic colour is on the text. */
    val active: Boolean get() = editor.text.let { it.getSpans(0, it.length, SemanticSpan::class.java).isNotEmpty() }
}
