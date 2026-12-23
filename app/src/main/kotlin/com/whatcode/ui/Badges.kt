package com.whatcode.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ReplacementSpan

/**
 * Small accent marks drawn after a label. The words under a mark stay in the text, so a screen reader says them.
 */
object Badges {

    /** [label] followed by a dot, read out as [meaning]. */
    fun dot(label: String, color: Int, density: Float, meaning: String = "needs attention"): CharSequence =
        marked(label, meaning, DotSpan(color, density))

    /** [label] followed by [word] in a filled pill. */
    fun pill(label: String, word: String, fill: Int, ink: Int, density: Float): CharSequence =
        marked(label, word, PillSpan(word, fill, ink, density))

    private fun marked(label: String, covered: String, span: ReplacementSpan): CharSequence =
        SpannableString("$label $covered").apply {
            setSpan(span, label.length + 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

    private class DotSpan(private val color: Int, private val density: Float) : ReplacementSpan() {
        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int =
            (14 * density).toInt()

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = color }
            canvas.drawCircle(x + 7 * density, y + (paint.ascent() + paint.descent()) / 2, 4 * density, dot)
        }
    }

    private class PillSpan(private val word: String, private val fill: Int, private val ink: Int, private val density: Float) : ReplacementSpan() {
        private fun inkPaint(base: Paint) = Paint(base).apply {
            isAntiAlias = true
            color = ink
            textSize = base.textSize * 0.75f
        }

        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int =
            (inkPaint(paint).measureText(word) + 16 * density).toInt()

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val words = inkPaint(paint)
            val middle = y + (paint.ascent() + paint.descent()) / 2
            val half = (words.descent() - words.ascent()) / 2 + density
            val box = RectF(x + 2 * density, middle - half, x + words.measureText(word) + 14 * density, middle + half)
            canvas.drawRoundRect(box, half, half, Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = fill })
            canvas.drawText(word, x + 8 * density, middle - (words.ascent() + words.descent()) / 2, words)
        }
    }
}
