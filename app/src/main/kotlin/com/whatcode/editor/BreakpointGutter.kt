package com.whatcode.editor

import android.graphics.Canvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.whatcode.debug.Breakpoints

/**
 * What debugging shows in [CodeEditText]: a dot behind the number of each line with a breakpoint, the line the program
 * is stopped on, and the tap on a line number that sets or removes a breakpoint.
 */
internal class BreakpointGutter(private val view: CodeEditText) {

    /** The lines with a breakpoint, counting from 1. */
    var lines: List<Int> = emptyList()
        set(v) {
            field = v
            view.invalidate()
            onChanged?.invoke()
        }

    var onChanged: (() -> Unit)? = null

    /** The line the program is stopped on, or 0. */
    var stopped = 0
        set(v) {
            field = v
            view.invalidate()
        }

    /** A line number was tapped; null when the file on screen cannot be debugged. */
    var onTap: ((Int) -> Unit)? = null

    /** The breakpoints moved because the text did. */
    var onMoved: ((List<Int>) -> Unit)? = null

    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88E5484D.toInt() }
    private val band = Paint().apply { color = 0x40E2B203 }
    private var pending = 0
    private var downX = 0f
    private var downY = 0f
    private var editLine = 0
    private var editRemoved = 0
    private var editAtStart = false

    /** The text is about to be replaced by another file's, so what is shown here is no longer about it. */
    fun clear() {
        lines = emptyList()
        stopped = 0
    }

    fun beforeChange(s: CharSequence, start: Int, count: Int) {
        if (lines.isEmpty()) return
        editLine = lineAt(s, start)
        editRemoved = breaks(s, start, start + count)
        editAtStart = start == 0 || s[start - 1] == '\n'
    }

    fun afterChange(s: CharSequence, start: Int, count: Int) {
        if (lines.isEmpty() || editLine == 0) return
        val moved = Breakpoints.shift(lines, editLine, editRemoved, breaks(s, start, start + count), editAtStart)
        editLine = 0
        if (moved != lines) {
            lines = moved
            onMoved?.invoke(moved)
        }
    }

    fun drawStopped(canvas: Canvas) {
        val l = view.layout ?: return
        if (stopped <= 0) return
        val start = offsetOfLine(view.text, stopped) ?: return
        val row = l.getLineForOffset(start)
        val top = (l.getLineTop(row) + view.totalPaddingTop).toFloat()
        val bottom = (l.getLineBottom(row) + view.totalPaddingTop).toFloat()
        canvas.drawRect(view.scrollX.toFloat(), top, (view.scrollX + view.width).toFloat(), bottom, band)
    }

    /** Draws the dot of [line], whose row is from [top] to [bottom] and whose number ends at [right]. */
    fun drawDot(canvas: Canvas, line: Int, top: Float, bottom: Float, right: Float) {
        if (line !in lines) return
        val radius = minOf((bottom - top) * 0.34f, view.textSize * 0.5f)
        canvas.drawCircle(right - radius * 0.6f, (top + bottom) / 2f, radius, dot)
    }

    /** True when this touch was a tap on a line number, which is then dealt with. [numbersRight] is where they end. */
    fun touch(event: MotionEvent, numbersRight: Float, cancel: (MotionEvent) -> Unit): Boolean {
        val tap = onTap ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pending = 0
                val l = view.layout
                if (l != null && event.x < numbersRight) {
                    val row = l.getLineForVertical((event.y + view.scrollY - view.totalPaddingTop).toInt())
                    pending = lineAt(view.text, l.getLineStart(row))
                    downX = event.x
                    downY = event.y
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val slop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
                if (Math.abs(event.x - downX) > slop || Math.abs(event.y - downY) > slop) pending = 0
            }
            MotionEvent.ACTION_UP -> {
                val line = pending
                pending = 0
                if (line == 0 || event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()) return false
                cancel(event)
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                tap(line)
                return true
            }
            MotionEvent.ACTION_CANCEL -> pending = 0
        }
        return false
    }

    companion object {
        private fun breaks(s: CharSequence, from: Int, to: Int): Int {
            var n = 0
            for (i in from until to) if (s[i] == '\n') n++
            return n
        }

        /** The line, from 1, that holds [offset]. */
        fun lineAt(s: CharSequence, offset: Int): Int = breaks(s, 0, offset.coerceIn(0, s.length)) + 1

        /** Where [line] begins, or null when the text is shorter. */
        fun offsetOfLine(s: CharSequence, line: Int): Int? {
            var at = 1
            if (line == 1) return 0
            for (i in 0 until s.length) if (s[i] == '\n' && ++at == line) return i + 1
            return null
        }
    }
}
