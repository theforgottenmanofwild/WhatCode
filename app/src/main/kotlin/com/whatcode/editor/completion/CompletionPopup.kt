package com.whatcode.editor.completion

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.accessibility.AccessibilityText
import com.whatcode.editor.CodeEditText
import com.whatcode.editor.EditorTuning
import com.whatcode.lsp.CompletionEntry
import com.whatcode.ui.AppTheme

/** One line of the list: the words that go in, and what a language server adds about them. */
internal class Suggestion(
    val label: String,
    val insert: String,
    val detail: String? = null,
    val kind: Int = 0,
    val deprecated: Boolean = false,
    /** What the server sent, when this came from one: it may ask for more changes, such as an import line. */
    val entry: CompletionEntry? = null,
    /** False for a suggestion that holds the typed letters but does not begin with them, so no beginning is marked. */
    val prefixMatch: Boolean = true,
)

/** How the list looks: whether the notes and the kind marks show, and how many lines it shows before it scrolls. */
internal class Look(val details: Boolean = true, val kinds: Boolean = true, val rows: Int = 6)

/**
 * The small list of suggested words under the cursor. It never takes the focus, so the keyboard stays up and typing
 * goes on into the editor while it shows. Tapping a line calls [onPick] with its place in the list.
 */
internal class CompletionPopup(private val editor: CodeEditText, private val onPick: (Int) -> Unit) {

    private val context = editor.context
    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(context).apply {
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        addView(column)
        setPadding(0, dp(4), 0, dp(4))
        clipToPadding = false
    }

    private val window = PopupWindow(scroll, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false).apply {
        isTouchable = true
        isOutsideTouchable = false
        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        animationStyle = R.style.WhatCodePopupAnimation
        elevation = dp(6).toFloat()
    }

    private var items: List<Suggestion> = emptyList()
    private var prefixLength = 0
    private var look = Look()
    private val rowHeight get() = dp(AccessibilityText.MIN_TARGET_DP)

    /** The line that Tab or Enter would take. */
    var selected = 0
        private set

    val showing: Boolean get() = window.isShowing

    val selectedItem: Suggestion? get() = items.getOrNull(selected)

    fun dismiss() {
        if (window.isShowing) window.dismiss()
    }

    /** Moves the choice up or down the list. */
    fun move(by: Int) {
        if (items.isEmpty()) return
        selected = (selected + by).mod(items.size)
        paint()
        keepSelectedInView()
    }

    /** Shows [list] for a word of [prefixLength] letters that ends at [cursor]. */
    fun show(list: List<Suggestion>, prefixLength: Int, cursor: Int, look: Look = Look()) {
        if (list.isEmpty()) {
            dismiss()
            return
        }
        items = list
        this.prefixLength = prefixLength
        this.look = look
        selected = 0
        paint()
        place(cursor)
        scroll.scrollTo(0, 0)
    }

    private fun paint() {
        val p = AppTheme.palette(context)
        scroll.background = GradientDrawable().apply {
            setColor(p.raised)
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), p.outline)
        }
        column.removeAllViews()
        for ((i, s) in items.withIndex()) {
            val label = SpannableString(s.label)
            val n = if (s.prefixMatch) prefixLength.coerceAtMost(s.label.length) else 0
            label.setSpan(StyleSpan(Typeface.BOLD), 0, n, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            label.setSpan(ForegroundColorSpan(p.accent), 0, n, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (s.deprecated) label.setSpan(StrikethroughSpan(), 0, s.label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), 0, dp(14), 0)
                minimumWidth = dp(EditorTuning.current.popupWidth)
                if (i == selected) setBackgroundColor(p.accentSoft)
                setOnClickListener { onPick(i) }
            }
            val mark = if (look.kinds) kindMark(s.kind) else null
            if (mark != null) {
                row.addView(
                    TextView(context).apply {
                        text = mark
                        gravity = Gravity.CENTER
                        textSize = 11f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(p.accent)
                        background = AppTheme.rounded(context, p.accentSoft, 5f)
                    },
                    LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(8) },
                )
            }
            row.addView(TextView(context).apply {
                text = label
                typeface = editor.typeface
                textSize = EditorTuning.current.popupText.toFloat()
                setTextColor(p.text)
                setSingleLine()
            })
            val note = s.detail?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
            if (look.details && !note.isNullOrEmpty()) {
                row.addView(
                    TextView(context).apply {
                        text = note
                        textSize = 12f
                        setTextColor(p.muted)
                        setSingleLine()
                        ellipsize = TextUtils.TruncateAt.END
                        maxWidth = dp(190)
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(12) },
                )
            }
            column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeight))
        }
    }

    private fun keepSelectedInView() {
        val top = selected * rowHeight
        val bottom = top + rowHeight
        val viewport = scroll.height - scroll.paddingTop - scroll.paddingBottom
        if (viewport <= 0) return
        if (top < scroll.scrollY) scroll.scrollTo(0, top) else if (bottom > scroll.scrollY + viewport) scroll.scrollTo(0, bottom - viewport)
    }

    /** Puts the list under the line of [cursor], or above it when there is no room below. */
    private fun place(cursor: Int) {
        val layout = editor.layout ?: return
        val at = cursor.coerceIn(0, editor.text.length)
        val line = layout.getLineForOffset(at)
        val x = (layout.getPrimaryHorizontal(at) + editor.totalPaddingLeft - editor.scrollX).toInt()
        val below = layout.getLineBottom(line) + editor.totalPaddingTop - editor.scrollY
        val above = layout.getLineTop(line) + editor.totalPaddingTop - editor.scrollY
        column.measure(
            View.MeasureSpec.makeMeasureSpec(editor.width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val shownRows = minOf(items.size, look.rows.coerceAtLeast(1))
        val w = minOf(column.measuredWidth, editor.width - dp(12))
        val h = shownRows * rowHeight + scroll.paddingTop + scroll.paddingBottom
        val loc = IntArray(2)
        editor.getLocationInWindow(loc)
        val left = loc[0] + x.coerceIn(0, maxOf(0, editor.width - w))
        val visible = android.graphics.Rect()
        editor.getWindowVisibleDisplayFrame(visible)
        var top = loc[1] + below
        if (top + h > visible.bottom && loc[1] + above - h >= visible.top) top = loc[1] + above - h
        if (window.isShowing) window.update(left, top, w, h) else {
            window.width = w
            window.height = h
            window.showAtLocation(editor, Gravity.NO_GRAVITY, left, top)
        }
    }

    private companion object {
        /** A one-letter mark for the kind of suggestion, by the numbers of the protocol; null for a word or an unknown kind. */
        fun kindMark(kind: Int): String? = when (kind) {
            1 -> "T"
            2 -> "m"
            3 -> "\u0192"
            4 -> "+"
            5 -> "f"
            6 -> "v"
            7 -> "C"
            8 -> "I"
            9 -> "M"
            10 -> "p"
            11 -> "u"
            12 -> "="
            13 -> "E"
            14 -> "k"
            15 -> "s"
            16 -> "#"
            17 -> "\u2263"
            18 -> "r"
            19 -> "\u25B8"
            20 -> "e"
            21 -> "c"
            22 -> "S"
            23 -> "!"
            24 -> "\u00B1"
            25 -> "T"
            else -> null
        }
    }
}
