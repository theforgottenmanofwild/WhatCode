package com.whatcode.editor

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import android.text.TextPaint
import android.text.TextUtils
import com.whatcode.lsp.InlayChip
import com.whatcode.lsp.InlayHints
import com.whatcode.lsp.PlacedHint

/**
 * The inlay hints of a language server (see [InlayHints]), drawn faintly after the end of the line each belongs to.
 *
 * They are drawn, not put in the text, so the text, the cursor, the selection, folds, find and undo are never touched.
 * Each hint is kept as a place in the text that moves with the typing ([edited]) until the server has read the change
 * and sends new ones, and the hints on the line being typed on are left off while the cursor stays there. A line with
 * more hints than fit gets one `+3` chip that a tap turns into a list. Where the chips were drawn is remembered for
 * taps ([hits]), each with a target of at least 44dp, and the end of each row's chips ([endOfRow]) is told to the code
 * that draws a problem's words after the line, so the two do not overlap.
 *
 * Use it from the main thread only.
 */
class InlayLayer(private val editor: CodeEditText) {

    /** Leave off the hints of the line being typed on (see [edited]). */
    var hideTyping = true
        set(v) {
            if (field != v) {
                field = v
                editor.invalidate()
            }
        }

    private var hints: List<PlacedHint> = emptyList()

    /** Where the text was last typed in, or -1: the line it is on shows no hints while the cursor is on that line. */
    private var typingAt = -1

    private val clip = Rect()
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val back = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val ends = HashMap<Int, Float>()

    /** Where the chips were drawn last (in the text's own coordinates), each with the room a finger needs, so a tap can be told. */
    val hits = ArrayList<Pair<RectF, InlayChip>>()

    /** True while some hint is waiting to be drawn. */
    val active: Boolean get() = hints.isNotEmpty()

    /** Puts [list], which is in text order, in place of the hints there. */
    fun replace(list: List<PlacedHint>) {
        if (hints.isEmpty() && list.isEmpty()) return
        hints = list
        editor.invalidate()
    }

    /** Takes every hint away, and forgets where the typing was. */
    fun clear() {
        typingAt = -1
        hits.clear()
        ends.clear()
        if (hints.isEmpty()) return
        hints = emptyList()
        editor.invalidate()
    }

    /**
     * The text changed: [removed] characters at [at] are replaced by [added]. The hints after it move along, the ones it
     * touched go, and a small change like typing marks its line, so that line shows no hints while the cursor is on it.
     * A change of a whole file or a big paste is not typing.
     */
    fun edited(at: Int, removed: Int, added: Int) {
        if (removed <= SMALL_CHANGE && added <= SMALL_CHANGE) typingAt = at
        if (hints.isEmpty()) return
        hints = InlayHints.shift(hints, at, removed, added)
    }

    /** The x (in the text's coordinates) where the chips of visual row [row] end in the last [draw], or -1 when it has none. */
    fun endOfRow(row: Int): Float = ends[row] ?: -1f

    /** Draws the chips of the rows on the screen. Call it after the text, before the words of problems. */
    fun draw(canvas: Canvas, l: Layout) {
        hits.clear()
        ends.clear()
        if (hints.isEmpty() || editor.longLines || !canvas.getClipBounds(clip)) return
        val t = editor.text
        if (t.isEmpty()) return
        val top = editor.totalPaddingTop
        val firstRow = l.getLineForVertical((clip.top - top).coerceAtLeast(0))
        val lastRow = l.getLineForVertical((clip.bottom - top).coerceAtLeast(0))
        // A line that wraps shows its hints after its last row, so the search starts at the beginning of the line.
        val from = InlayHints.lineStart(t, l.getLineStart(firstRow).coerceIn(0, t.length))
        val to = l.getLineEnd(lastRow).coerceIn(from, t.length)
        var typingStart = -1
        var typingEnd = -1
        if (typingAt >= 0) {
            val a = InlayHints.lineStart(t, typingAt)
            val b = InlayHints.lineEnd(t, typingAt)
            // The cursor has gone to another line: the typing is over there.
            if (editor.selectionStart in a..b) {
                typingStart = a
                typingEnd = b
            } else {
                typingAt = -1
            }
        }
        val density = editor.resources.displayMetrics.density
        paint.typeface = editor.typeface
        paint.textSize = editor.paint.textSize * TEXT_SCALE
        val color = editor.currentTextColor
        val gap = 12f * density
        val between = 4f * density
        val pad = 5f * density
        val moreWidth = paint.measureText("+99") + 2 * pad
        val right = (editor.scrollX + editor.width - editor.compoundPaddingRight).toFloat()
        var i = InlayHints.firstAtOrAfter(hints, from)
        while (i < hints.size && hints[i].offset <= to) {
            val end = InlayHints.lineEnd(t, hints[i].offset)
            val group = ArrayList<PlacedHint>()
            while (i < hints.size && hints[i].offset <= end) group.add(hints[i++])
            if (hideTyping && typingStart >= 0 && end == typingEnd && end >= typingStart) continue
            val row = l.getLineForOffset(end.coerceIn(0, t.length))
            if (row < firstRow || row > lastRow) continue
            val chips = InlayHints.chips(t, group)
            if (chips.isEmpty()) continue
            val rowTop = l.getLineTop(row) + top.toFloat()
            val rowBottom = l.getLineBottom(row) + top.toFloat()
            var x = maxOf(l.getLineRight(row) + editor.totalPaddingLeft + gap, editor.scrollX + editor.compoundPaddingLeft + gap)
            var k = 0
            while (k < chips.size) {
                val chip = chips[k]
                val reserve = if (k < chips.size - 1) moreWidth + between else 0f
                val need = paint.measureText(chip.text) + 2 * pad
                if (x + need + reserve <= right) {
                    x = drawChip(canvas, chip.text, chip, x, need, pad, rowTop, rowBottom, color, density) + between
                    k++
                    continue
                }
                if (k == 0) {
                    // The first one is cut to the room there is rather than left out.
                    val room = right - x - reserve - 2 * pad
                    if (room >= MIN_ROOM_DP * density) {
                        val cut = TextUtils.ellipsize(chip.text, paint, room, TextUtils.TruncateAt.END).toString()
                        x = drawChip(canvas, cut, chip, x, paint.measureText(cut) + 2 * pad, pad, rowTop, rowBottom, color, density) + between
                        k++
                    }
                }
                break
            }
            if (k < chips.size) {
                val rest = chips.subList(k, chips.size)
                val label = "+${rest.size}"
                val w = paint.measureText(label) + 2 * pad
                if (x + w <= right) {
                    val more = InlayChip(label, rest[0].placed, rest.map { it.placed })
                    x = drawChip(canvas, label, more, x, w, pad, rowTop, rowBottom, color, density) + between
                }
            }
            ends[row] = x - between
        }
    }

    /** Draws one chip at [x] and remembers its tap target; returns where it ends. */
    private fun drawChip(
        canvas: Canvas, words: String, chip: InlayChip, x: Float, width: Float, pad: Float,
        rowTop: Float, rowBottom: Float, color: Int, density: Float,
    ): Float {
        val inset = 1f * density
        box.set(x, rowTop + inset, x + width, rowBottom - inset)
        back.color = (color and 0x00FFFFFF) or BACK_ALPHA
        canvas.drawRoundRect(box, 4f * density, 4f * density, back)
        paint.color = (color and 0x00FFFFFF) or TEXT_ALPHA
        val base = rowTop + (rowBottom - rowTop - (paint.descent() - paint.ascent())) / 2f - paint.ascent()
        canvas.drawText(words, x + pad, base, paint)
        // A finger is wider and taller than a chip: the target is at least 44dp each way, around the chip.
        val target = RectF(x, (rowTop + rowBottom) / 2f - 22f * density, x + width, (rowTop + rowBottom) / 2f + 22f * density)
        val missing = 44f * density - width
        if (missing > 0) {
            target.left -= missing / 2f
            target.right += missing / 2f
        }
        hits.add(target to chip)
        return x + width
    }

    private companion object {
        /** A change of up to this many characters at once is typing. */
        const val SMALL_CHANGE = 64
        const val TEXT_SCALE = 0.8f
        const val MIN_ROOM_DP = 40f
        const val TEXT_ALPHA = 0x99000000.toInt()
        const val BACK_ALPHA = 0x1A000000
    }
}
