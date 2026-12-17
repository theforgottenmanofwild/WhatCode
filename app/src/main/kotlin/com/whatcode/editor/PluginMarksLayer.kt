package com.whatcode.editor

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.text.Layout
import android.text.TextPaint
import android.text.TextUtils
import com.whatcode.plugins.api.DecorationLayer
import com.whatcode.plugins.api.GutterMark
import com.whatcode.plugins.api.Highlight
import com.whatcode.plugins.api.LineNote
import com.whatcode.ui.AppTheme

/**
 * What plugins draw on the file on screen: colour behind text, a mark at the left edge of a line and a note after it,
 * which starts with the name of the plugin. See [com.whatcode.plugins.api.PluginDecorations].
 */
class PluginMarksLayer(private val editor: CodeEditText) {

    private var highlights: List<Highlight> = emptyList()
    private var gutter: List<GutterMark> = emptyList()
    private var notes: List<Pair<String, LineNote>> = emptyList()

    private val fill = Paint()
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val clip = Rect()

    fun set(layers: List<DecorationLayer>) {
        if (layers.isEmpty() && highlights.isEmpty() && gutter.isEmpty() && notes.isEmpty()) return
        highlights = layers.flatMap { it.set.highlights }.sortedBy { it.start }
        gutter = layers.flatMap { it.set.gutter }.sortedBy { it.offset }
        notes = layers.flatMap { layer -> layer.set.notes.map { layer.pluginName to it } }.sortedBy { it.second.offset }
        editor.invalidate()
    }

    private fun color(kind: String): Int = when (kind) {
        "success" -> 0xFF3DA35D.toInt()
        "warning" -> 0xFFD99A1C.toInt()
        "error" -> 0xFFD9534F.toInt()
        "accent" -> AppTheme.palette(editor.context).accent
        else -> 0xFF3B8EEA.toInt()
    }

    /** The rows on the screen, or null when nothing can be drawn. */
    private fun rows(canvas: Canvas, l: Layout): IntRange? {
        if (editor.longLines || editor.text.isEmpty() || !canvas.getClipBounds(clip)) return null
        val top = editor.totalPaddingTop
        return l.getLineForVertical((clip.top - top).coerceAtLeast(0))..l.getLineForVertical((clip.bottom - top).coerceAtLeast(0))
    }

    /** The colour behind the text; drawn before the text is. */
    fun drawBehind(canvas: Canvas, l: Layout) {
        if (highlights.isEmpty()) return
        val rows = rows(canvas, l) ?: return
        val length = editor.text.length
        val from = l.getLineStart(rows.first)
        val to = l.getLineEnd(rows.last)
        val left = editor.totalPaddingLeft
        val top = editor.totalPaddingTop
        for (h in highlights) {
            if (h.start >= to) break
            if (h.end <= from || h.start >= length) continue
            val start = maxOf(h.start, from)
            val end = minOf(h.end, to, length)
            fill.color = (color(h.kind) and 0x00FFFFFF) or 0x45000000
            for (row in l.getLineForOffset(start)..l.getLineForOffset(end)) {
                val a = if (row == l.getLineForOffset(start)) l.getPrimaryHorizontal(start) else l.getLineLeft(row)
                val b = if (row == l.getLineForOffset(end)) l.getPrimaryHorizontal(end) else l.getLineRight(row)
                if (a == b) continue
                canvas.drawRect(
                    minOf(a, b) + left, (l.getLineTop(row) + top).toFloat(), maxOf(a, b) + left, (l.getLineBottom(row) + top).toFloat(), fill,
                )
            }
        }
    }

    /**
     * The marks and the notes, drawn over the text. [takenTo] says how far a row is already filled after its text (by
     * hints, lenses or the words of a problem), or -1.
     */
    fun drawOver(canvas: Canvas, l: Layout, takenTo: (row: Int) -> Float) {
        if (gutter.isEmpty() && notes.isEmpty()) return
        val rows = rows(canvas, l) ?: return
        val density = editor.resources.displayMetrics.density
        val top = editor.totalPaddingTop
        val length = editor.text.length
        for (m in gutter) {
            val row = l.getLineForOffset(m.offset.coerceIn(0, length))
            if (row !in rows) continue
            // A small diamond just inside the bar of a bookmark, held at the left edge as the line numbers are.
            val r = 3.5f * density
            val x = editor.scrollX + 4f * density + r
            val y = (l.getLineTop(row) + l.getLineBottom(row)) / 2f + top
            path.rewind()
            path.moveTo(x - r, y)
            path.lineTo(x, y - r)
            path.lineTo(x + r, y)
            path.lineTo(x, y + r)
            path.close()
            mark.color = color(m.kind)
            canvas.drawPath(path, mark)
        }
        if (notes.isEmpty()) return
        words.typeface = editor.typeface
        words.textSize = editor.textSize * 0.85f
        val gap = 12f * density
        val pad = 4f * density
        val right = (editor.scrollX + editor.width - editor.compoundPaddingRight).toFloat()
        val used = HashMap<Int, Float>()
        for ((name, note) in notes) {
            var end = note.offset.coerceIn(0, length)
            while (end < length && editor.text[end] != '\n') end++
            val row = l.getLineForOffset(end)
            if (row !in rows) continue
            val taken = used[row] ?: takenTo(row)
            val x = maxOf(
                l.getLineRight(row) + editor.totalPaddingLeft + gap, editor.scrollX + editor.compoundPaddingLeft + gap,
                if (taken >= 0f) taken + gap else 0f,
            )
            val room = right - x - 2 * pad
            if (room < 56f * density) continue
            val shown = TextUtils.ellipsize("$name: ${note.text}", words, room, TextUtils.TruncateAt.END).toString()
            val width = words.measureText(shown)
            val rowTop = (l.getLineTop(row) + top).toFloat()
            val rowBottom = (l.getLineBottom(row) + top).toFloat()
            fill.color = (color(note.kind) and 0x00FFFFFF) or 0x26000000
            canvas.drawRoundRect(x - pad, rowTop + density, x + width + pad, rowBottom - density, 4f * density, 4f * density, fill)
            words.color = color(note.kind)
            val base = rowTop + (rowBottom - rowTop - (words.descent() - words.ascent())) / 2f - words.ascent()
            canvas.drawText(shown, x, base, words)
            used[row] = x + width + pad
        }
    }
}
