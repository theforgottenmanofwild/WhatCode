package com.whatcode.lsp

import android.content.Intent
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.text.Layout
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextUtils
import android.text.method.LinkMovementMethod
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.editor.CodeEditText
import com.whatcode.ui.AppTheme

/**
 * The small card a language server's words come up in, next to the text they are about: what is wrong with a stretch
 * (the reason, how to fix it), or what a name is. It is made for a small screen: the words show [LspUiSettings.popupLines]
 * lines and "More" opens the rest, it never takes the focus (the keyboard stays up) and it goes away by itself, when the
 * text is touched elsewhere or scrolled away, or with its Close button. [above] puts it over the line instead of under it (signature help,
 * so the suggestions under the cursor stay in view).
 */
internal class LspPopup(
    private val editor: CodeEditText,
    private val handler: Handler,
    private val settings: () -> LspUiSettings,
    private val above: Boolean = false,
) {
    /** A button under the words; [primary] is filled with the accent colour. */
    class Action(val label: String, val primary: Boolean = false, val run: () -> Unit)

    /** One block of words with a coloured edge: a problem, or what the server says about a name. */
    class Card(val color: Int, val heading: CharSequence?, val body: CharSequence, val extra: CharSequence? = null)

    private val context = editor.context
    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(context).apply {
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = true
    }
    private val cardsColumn = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val toggle = TextView(context)
    private val actionsScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
    }
    private val actionsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

    private val window = PopupWindow(root, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false).apply {
        isTouchable = true
        isOutsideTouchable = false
        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        elevation = dp(8).toFloat()
    }

    private class Shown(val body: TextView, val extra: TextView?)

    private var cards: List<Card> = emptyList()
    private var actions: List<Action> = emptyList()
    private val shown = ArrayList<Shown>()
    private var expanded = false
    private var overflow = false
    private var rangeStart = 0
    private var rangeEnd = 0
    private var anchor = 0
    private var shownAt = 0L
    private val dismissTask = Runnable { dismiss() }
    private val replaceTask = Runnable { reposition() }
    // The keyboard coming up resizes the editor just after a tap, so the card moves with its line.
    private val layoutListener = View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
        if (top != oldTop || bottom != oldBottom) {
            handler.removeCallbacks(replaceTask)
            handler.post(replaceTask)
        }
    }

    val showing: Boolean get() = window.isShowing

    /** True when [offset] is in the stretch the popup is about. */
    fun covers(offset: Int): Boolean = showing && offset >= rangeStart && offset <= rangeEnd

    /** Milliseconds since the popup came up. */
    fun age(): Long = if (showing) android.os.SystemClock.uptimeMillis() - shownAt else Long.MAX_VALUE

    /** Shows [cards] and [actions] for the stretch [start] to [end] of the text, next to [at]. */
    fun show(at: Int, start: Int, end: Int, cards: List<Card>, actions: List<Action>) {
        if (cards.isEmpty()) {
            dismiss()
            return
        }
        this.cards = cards
        this.actions = actions
        anchor = at
        rangeStart = start
        rangeEnd = end
        expanded = !above && settings().popupExpanded
        shownAt = android.os.SystemClock.uptimeMillis()
        build()
        place()
        editor.removeOnLayoutChangeListener(layoutListener)
        editor.addOnLayoutChangeListener(layoutListener)
        scheduleDismiss()
    }

    /** Moves the popup along with its line, or closes it when the line is no longer in sight. */
    fun reposition() {
        if (!showing) return
        val layout = editor.layout ?: return dismiss()
        val line = layout.getLineForOffset(anchor.coerceIn(0, editor.text.length))
        val top = layout.getLineTop(line) + editor.totalPaddingTop - editor.scrollY
        val bottom = layout.getLineBottom(line) + editor.totalPaddingTop - editor.scrollY
        if (bottom < 0 || top > editor.height) dismiss() else place()
    }

    /** Replaces the buttons while the popup shows (the fixes of a problem arrive after it). */
    fun setActions(list: List<Action>) {
        actions = list
        if (!showing) return
        buildActions()
        place()
    }

    fun dismiss() {
        handler.removeCallbacks(dismissTask)
        handler.removeCallbacks(replaceTask)
        editor.removeOnLayoutChangeListener(layoutListener)
        if (window.isShowing) window.dismiss()
    }

    private fun scheduleDismiss() {
        handler.removeCallbacks(dismissTask)
        val seconds = settings().popupSeconds
        // Someone who opened the whole reason is reading it, so it does not time out.
        if (seconds > 0 && !expanded) handler.postDelayed(dismissTask, seconds * 1000L)
    }

    // ------------------------------------------------------------------ building

    private fun visibleFrame(): Rect {
        val r = Rect()
        editor.getWindowVisibleDisplayFrame(r)
        return r
    }

    private fun popupWidth(): Int = minOf(visibleFrame().width() - dp(12), dp(440))

    private fun build() {
        val p = AppTheme.palette(context)
        val lines = settings().popupLines
        root.background = AppTheme.rounded(context, p.raised, 12f, p.outline)
        root.setPadding(dp(12), dp(10), dp(12), dp(4))
        root.removeAllViews()
        scroll.removeAllViews()
        cardsColumn.removeAllViews()
        shown.clear()
        overflow = false
        val bodyWidth = popupWidth() - dp(24) - dp(13)
        for ((i, c) in cards.withIndex()) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(View(context).apply { setBackgroundColor(c.color) }, LinearLayout.LayoutParams(dp(3), ViewGroup.LayoutParams.MATCH_PARENT))
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            if (c.heading != null) {
                col.addView(TextView(context).apply {
                    text = c.heading
                    setTextColor(c.color)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    typeface = Typeface.DEFAULT_BOLD
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                })
            }
            val body = TextView(context).apply {
                text = c.body
                setTextColor(p.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setLineSpacing(0f, 1.08f)
                if (c.body is Spanned) movementMethod = LinkMovementMethod.getInstance()
                setLinkTextColor(p.accent)
            }
            col.addView(body)
            if (lineCount(body, bodyWidth) > lines) overflow = true
            var extraView: TextView? = null
            if (c.extra != null) {
                overflow = true
                extraView = TextView(context).apply {
                    text = c.extra
                    setTextColor(p.muted)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(0, dp(4), 0, 0)
                    visibility = View.GONE
                    if (c.extra is Spanned) movementMethod = LinkMovementMethod.getInstance()
                    setLinkTextColor(p.accent)
                }
                col.addView(extraView)
            }
            shown.add(Shown(body, extraView))
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(10) })
            cardsColumn.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (i > 0) topMargin = dp(10)
            })
        }
        scroll.addView(cardsColumn)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        toggle.apply {
            setTextColor(p.accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), dp(16), dp(2))
            minHeight = dp(40)
            setOnClickListener {
                expanded = !expanded
                applyExpanded()
                place()
                scheduleDismiss()
            }
        }
        (toggle.parent as? ViewGroup)?.removeView(toggle)
        // The signature of a call comes and goes by itself; every other card has More (when there is more) and Close.
        if (!above || overflow) {
            val footer = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            if (overflow) footer.addView(toggle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            footer.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            footer.addView(TextView(context).apply {
                text = "Close"
                contentDescription = "Close"
                setTextColor(p.muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.CENTER
                minHeight = dp(40)
                setPadding(dp(16), dp(2), dp(4), dp(2))
                setOnClickListener { dismiss() }
            })
            root.addView(footer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        (actionsScroll.parent as? ViewGroup)?.removeView(actionsScroll)
        actionsScroll.removeAllViews()
        actionsScroll.addView(actionsRow)
        root.addView(actionsScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        applyExpanded()
        buildActions()
    }

    private fun lineCount(view: TextView, width: Int): Int {
        if (width <= 0) return 1
        val layout = StaticLayout.Builder.obtain(view.text, 0, view.text.length, view.paint, width)
            .setLineSpacing(0f, 1.08f).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        return layout.lineCount
    }

    private fun applyExpanded() {
        val lines = settings().popupLines
        for (s in shown) {
            s.body.maxLines = if (expanded) Int.MAX_VALUE else lines
            s.body.ellipsize = if (expanded) null else TextUtils.TruncateAt.END
            s.extra?.visibility = if (expanded) View.VISIBLE else View.GONE
        }
        toggle.text = if (expanded) "Less \u25B4" else "More \u25BE"
    }

    private fun buildActions() {
        val p = AppTheme.palette(context)
        actionsRow.removeAllViews()
        actionsScroll.visibility = if (actions.isEmpty() || !settings().popupActions) View.GONE else View.VISIBLE
        for (a in actions) {
            val b = TextView(context).apply {
                text = a.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = dp(240)
                minHeight = dp(40)
                setPadding(dp(12), 0, dp(12), 0)
                if (a.primary) {
                    setTextColor(p.onAccent)
                    background = AppTheme.pressable(context, p.accent, p.ripple, 10f)
                } else {
                    setTextColor(p.accent)
                    background = AppTheme.pressable(context, p.accentSoft, p.ripple, 10f)
                }
                setOnClickListener {
                    scheduleDismiss()
                    a.run()
                }
            }
            actionsRow.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply {
                rightMargin = dp(8)
                topMargin = dp(2)
                bottomMargin = dp(4)
            })
        }
    }

    // ------------------------------------------------------------------ placing

    /** Puts the popup under the line of [anchor] (over it when [above], or when there is no room below). */
    private fun place() {
        val layout = editor.layout ?: return
        val at = anchor.coerceIn(0, editor.text.length)
        val line = layout.getLineForOffset(at)
        val loc = IntArray(2)
        editor.getLocationInWindow(loc)
        val visible = visibleFrame()
        val lineTop = loc[1] + layout.getLineTop(line) + editor.totalPaddingTop - editor.scrollY
        val lineBottom = loc[1] + layout.getLineBottom(line) + editor.totalPaddingTop - editor.scrollY
        val margin = dp(6)
        val roomBelow = visible.bottom - lineBottom - margin
        val roomAbove = lineTop - visible.top - margin
        val width = popupWidth()
        val cap = (visible.height() * settings().popupHeight / 100f).toInt()

        // The cards scroll inside the popup; their share of the height is what is left after the buttons.
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        scroll.layoutParams = (scroll.layoutParams as LinearLayout.LayoutParams).apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val natural = root.measuredHeight
        val cardsNatural = scroll.measuredHeight
        val fixed = natural - cardsNatural
        val useAbove = if (above) roomAbove >= minOf(natural, dp(90)) || roomAbove >= roomBelow else roomBelow < minOf(natural, dp(150)) && roomAbove > roomBelow
        val room = (if (useAbove) roomAbove else roomBelow).coerceAtLeast(dp(120))
        val available = minOf(room, if (expanded) cap else maxOf(cap, dp(160)))
        val cardsHeight = minOf(cardsNatural, (available - fixed).coerceAtLeast(dp(72)))
        scroll.layoutParams = (scroll.layoutParams as LinearLayout.LayoutParams).apply { height = cardsHeight }
        val height = fixed + cardsHeight
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        val x = (loc[0] + layout.getPrimaryHorizontal(at) + editor.totalPaddingLeft - editor.scrollX).toInt()
        val left = (x - dp(16)).coerceIn(visible.left + dp(6), maxOf(visible.left + dp(6), visible.right - width - dp(6)))
        val top = if (useAbove) lineTop - height - dp(4) else lineBottom + dp(4)
        if (window.isShowing) {
            window.update(left, top, width, height)
        } else {
            window.width = width
            window.height = height
            window.showAtLocation(editor, Gravity.NO_GRAVITY, left, top)
        }
    }

    companion object {
        /** The words of [doc] as styled text, in the colours of the theme; a link opens in the browser. */
        fun styled(doc: Markdown.Doc, editor: CodeEditText): CharSequence {
            val p = AppTheme.palette(editor.context)
            val out = SpannableStringBuilder(doc.text)
            val mono = Typeface.MONOSPACE
            for (s in doc.spans) {
                val flags = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                when (s.kind) {
                    Markdown.Kind.BOLD -> out.setSpan(StyleSpan(Typeface.BOLD), s.start, s.end, flags)
                    Markdown.Kind.ITALIC -> out.setSpan(StyleSpan(Typeface.ITALIC), s.start, s.end, flags)
                    Markdown.Kind.CODE -> {
                        out.setSpan(TypefaceSpan("monospace"), s.start, s.end, flags)
                        out.setSpan(BackgroundColorSpan(p.code), s.start, s.end, flags)
                    }
                    Markdown.Kind.BLOCK -> {
                        out.setSpan(TypefaceSpan("monospace"), s.start, s.end, flags)
                        out.setSpan(BackgroundColorSpan(p.code), s.start, s.end, flags)
                        out.setSpan(RelativeSizeSpan(0.92f), s.start, s.end, flags)
                    }
                    Markdown.Kind.HEADING -> {
                        out.setSpan(StyleSpan(Typeface.BOLD), s.start, s.end, flags)
                        out.setSpan(RelativeSizeSpan(1.08f), s.start, s.end, flags)
                    }
                    Markdown.Kind.QUOTE -> {
                        out.setSpan(StyleSpan(Typeface.ITALIC), s.start, s.end, flags)
                        out.setSpan(ForegroundColorSpan(p.muted), s.start, s.end, flags)
                    }
                    Markdown.Kind.LINK -> {
                        val url = s.arg.orEmpty()
                        out.setSpan(UnderlineSpan(), s.start, s.end, flags)
                        out.setSpan(ForegroundColorSpan(p.accent), s.start, s.end, flags)
                        if (url.startsWith("http://") || url.startsWith("https://")) {
                            out.setSpan(object : ClickableSpan() {
                                override fun onClick(widget: View) {
                                    try {
                                        widget.context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    } catch (_: Exception) {
                                    }
                                }
                            }, s.start, s.end, flags)
                        }
                    }
                }
            }
            return out
        }
    }
}
