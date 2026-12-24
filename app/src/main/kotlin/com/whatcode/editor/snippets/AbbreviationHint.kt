package com.whatcode.editor.snippets

import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import android.widget.TextView
import com.whatcode.R
import com.whatcode.editor.CodeEditText
import com.whatcode.editor.EditorTuning
import com.whatcode.ui.AppTheme

/**
 * The small hint above the cursor that shows what Tab would put in for the abbreviation before it (see
 * [Abbreviations.preview]). It follows the Tab-expands-abbreviations setting, never takes the focus or a touch, and
 * waits a moment after the cursor moves so it does not flicker while typing. Android glue only.
 */
internal class AbbreviationHint(private val editor: CodeEditText) {

    private val context = editor.context
    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private val handler = Handler(Looper.getMainLooper())
    private val look = Runnable { show() }

    private val label = TextView(context).apply {
        setPadding(dp(10), dp(6), dp(10), dp(6))
        textSize = 12f
    }

    private val window = PopupWindow(label, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false).apply {
        isTouchable = false
        isOutsideTouchable = false
        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        animationStyle = R.style.WhatCodePopupAnimation
        elevation = dp(4).toFloat()
    }

    /** The cursor or the text changed: the hint is looked for again in a moment. */
    fun changed() {
        handler.removeCallbacks(look)
        handler.postDelayed(look, EditorTuning.current.hintDelayMs.toLong())
    }

    /** The text scrolled, so the hint would be in the wrong place: it goes, and comes back in a moment. */
    fun scrolled() {
        dismiss()
        changed()
    }

    /** Drops what is waiting and hides the hint. */
    fun cancel() {
        handler.removeCallbacks(look)
        dismiss()
    }

    private fun dismiss() {
        if (window.isShowing) window.dismiss()
    }

    private fun show() {
        if (!editor.abbreviationsOn || editor.readOnly || !editor.hasFocus() || !editor.isShown) return dismiss()
        val text = Abbreviations.preview(editor.text, editor.selectionStart, editor.selectionEnd, editor.lang.name, editor.jsxFile, editor.abbreviationCursor)
            ?: return dismiss()
        val p = AppTheme.palette(context)
        label.text = text
        label.typeface = editor.typeface
        label.setTextColor(p.text)
        label.background = GradientDrawable().apply {
            setColor(p.raised)
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), p.outline)
        }
        place(editor.selectionStart)
    }

    /** Puts the hint above the line of [cursor], or under it when there is no room above. */
    private fun place(cursor: Int) {
        val layout = editor.layout ?: return dismiss()
        val at = cursor.coerceIn(0, editor.text.length)
        val line = layout.getLineForOffset(at)
        val x = (layout.getPrimaryHorizontal(at) + editor.totalPaddingLeft - editor.scrollX).toInt()
        val above = layout.getLineTop(line) + editor.totalPaddingTop - editor.scrollY
        val below = layout.getLineBottom(line) + editor.totalPaddingTop - editor.scrollY
        label.measure(
            View.MeasureSpec.makeMeasureSpec(editor.width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val w = label.measuredWidth
        val h = label.measuredHeight
        val loc = IntArray(2)
        editor.getLocationInWindow(loc)
        val left = loc[0] + x.coerceIn(0, maxOf(0, editor.width - w))
        val visible = Rect()
        editor.getWindowVisibleDisplayFrame(visible)
        var top = loc[1] + above - h
        if (top < visible.top) top = loc[1] + below
        if (window.isShowing) window.update(left, top, w, h) else {
            window.width = w
            window.height = h
            window.showAtLocation(editor, Gravity.NO_GRAVITY, left, top)
        }
    }
}
