package com.whatcode.editor

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import android.text.TextPaint
import android.text.TextUtils
import com.whatcode.lsp.CodeLens
import com.whatcode.lsp.CodeLenses
import com.whatcode.lsp.LensChip
import com.whatcode.lsp.LspCommand
import com.whatcode.lsp.PlacedLens

/**
 * The code lens of a language server (see [CodeLenses]): small underlined words such as `3 references` or `Run test`,
 * drawn after the end of the line each belongs to, and after the inlay hints of that line ([InlayLayer]).
 *
 * Like the hints they are drawn, not put in the text, so the text, the cursor, the selection, folds, find and undo are
 * never touched. Each lens is kept as a place in the text that moves with the typing ([edited]) until the server has read
 * the change and sends new ones, and the lenses on the line being typed on are left off while the cursor stays there. A
 * lens that the server has not filled in yet is not drawn, and one that shows the words of an earlier answer is drawn
 * fainter and cannot be tapped until the new words arrive. A line with more lenses than fit gets one `+2` chip that a tap
 * turns into a list. Where the words were drawn is remembered for taps ([hits]), each with a target of at least 44dp, and
 * the end of each row's lenses ([endOfRow]) is told to the code that draws a problem's words after the line.
 *
 * Use it from the main thread only.
 */
class LensLayer(private val editor: CodeEditText) {

    /** Leave off the lenses of the line being typed on (see [edited]). */
    var hideTyping = true
        set(v) {
            if (field != v) {
                field = v
                editor.invalidate()
            }
        }

    /** Says whether a lens with this command is shown (the choice of which kinds of lens), asked each time they are drawn. */
    var allow: (LspCommand?) -> Boolean = { true }

    private var lenses: List<PlacedLens> = emptyList()

    /** Where the text was last typed in, or -1: the line it is on shows no lenses while the cursor is on that line. */
    private var typingAt = -1

    private val clip = Rect()
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val ends = HashMap<Int, Float>()

    /** Where the words were drawn last (in the text's own coordinates), each with the room a finger needs, so a tap can be told. */
    val hits = ArrayList<Pair<RectF, LensChip>>()

    /** The lenses now, in text order. */
    fun items(): List<PlacedLens> = lenses

    /** True while some lens is waiting to be drawn. */
    val active: Boolean get() = lenses.isNotEmpty()

    /**
     * Puts [list], which is in text order, in place of the lenses there. A lens the server has not filled in yet keeps
     * the words of the one that was at its place (see [CodeLenses.carryOver]), so they do not blink at every answer.
     */
    fun replace(list: List<PlacedLens>) {
        if (lenses.isEmpty() && list.isEmpty()) return
        lenses = CodeLenses.carryOver(lenses, list)
        editor.invalidate()
    }

    /** [placed] was filled in by the server: [lens] takes its place. */
    fun resolved(placed: PlacedLens, lens: CodeLens) {
        placed.lens = lens
        editor.invalidate()
    }

    /** Takes every lens away, and forgets where the typing was. */
    fun clear() {
        typingAt = -1
        hits.clear()
        ends.clear()
        if (lenses.isEmpty()) return
        lenses = emptyList()
        editor.invalidate()
    }

    /**
     * The text changed: [removed] characters at [at] are replaced by [added]. The lenses after it move along, the ones it
     * touched go, and a small change like typing marks its line, so that line shows no lenses while the cursor is on it.
     * A change of a whole file or a big paste is not typing.
     */
    fun edited(at: Int, removed: Int, added: Int) {
        if (removed <= SMALL_CHANGE && added <= SMALL_CHANGE) typingAt = at
        if (lenses.isEmpty()) return
        lenses = CodeLenses.shift(lenses, at, removed, added)
    }

    /** The x (in the text's coordinates) where the lenses of visual row [row] end in the last [draw], or -1 when it has none. */
    fun endOfRow(row: Int): Float = ends[row] ?: -1f

    /** Draws the lenses of the rows on the screen. Call it after the hints, before the words of problems. */
    fun draw(canvas: Canvas, l: Layout) {
        hits.clear()
        ends.clear()
        if (lenses.isEmpty() || editor.longLines || !canvas.getClipBounds(clip)) return
        val t = editor.text
        if (t.isEmpty()) return
        val top = editor.totalPaddingTop
        val firstRow = l.getLineForVertical((clip.top - top).coerceAtLeast(0))
        val lastRow = l.getLineForVertical((clip.bottom - top).coerceAtLeast(0))
        // A line that wraps shows its lenses after its last row, so the search starts at the beginning of the line.
        val from = lineStart(t, l.getLineStart(firstRow).coerceIn(0, t.length))
        val to = l.getLineEnd(lastRow).coerceIn(from, t.length)
        var typingStart = -1
        var typingEnd = -1
        if (typingAt >= 0) {
            val a = lineStart(t, typingAt)
            val b = lineEnd(t, typingAt)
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
        paint.isUnderlineText = true
        val color = editor.currentTextColor
        val gap = 12f * density
        val between = 12f * density
        val pad = 3f * density
        val moreWidth = paint.measureText("+99") + 2 * pad
        val right = (editor.scrollX + editor.width - editor.compoundPaddingRight).toFloat()
        var i = CodeLenses.firstAtOrAfter(lenses, from)
        while (i < lenses.size && lenses[i].offset <= to) {
            val end = lineEnd(t, lenses[i].offset)
            val group = ArrayList<PlacedLens>()
            while (i < lenses.size && lenses[i].offset <= end) group.add(lenses[i++])
            if (hideTyping && typingStart >= 0 && end == typingEnd && end >= typingStart) continue
            val row = l.getLineForOffset(end.coerceIn(0, t.length))
            if (row < firstRow || row > lastRow) continue
            val chips = CodeLenses.chips(group, allow)
            if (chips.isEmpty()) continue
            val rowTop = l.getLineTop(row) + top.toFloat()
            val rowBottom = l.getLineBottom(row) + top.toFloat()
            // The lenses start after the code and after the hints of the line.
            val hintEnd = editor.inlay.endOfRow(row)
            var x = maxOf(
                l.getLineRight(row) + editor.totalPaddingLeft + gap, editor.scrollX + editor.compoundPaddingLeft + gap,
                if (hintEnd >= 0f) hintEnd + gap else 0f,
            )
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
                    val more = LensChip(label, rest[0].placed, rest.map { it.placed })
                    x = drawChip(canvas, label, more, x, w, pad, rowTop, rowBottom, color, density) + between
                }
            }
            if (x > 0f) ends[row] = x - between
        }
    }

    /** Draws one chip at [x] and remembers its tap target unless its words are those of an earlier answer; returns where it ends. */
    private fun drawChip(
        canvas: Canvas, words: String, chip: LensChip, x: Float, width: Float, pad: Float,
        rowTop: Float, rowBottom: Float, color: Int, density: Float,
    ): Float {
        val stale = chip.rest.isEmpty() && chip.placed.lens.stale
        paint.color = (color and 0x00FFFFFF) or (if (stale) STALE_ALPHA else TEXT_ALPHA)
        val base = rowTop + (rowBottom - rowTop - (paint.descent() - paint.ascent())) / 2f - paint.ascent()
        canvas.drawText(words, x + pad, base, paint)
        if (!stale) {
            // A finger is wider and taller than the words: the target is at least 44dp each way, around them.
            val target = RectF(x, (rowTop + rowBottom) / 2f - 22f * density, x + width, (rowTop + rowBottom) / 2f + 22f * density)
            val missing = 44f * density - width
            if (missing > 0) {
                target.left -= missing / 2f
                target.right += missing / 2f
            }
            hits.add(target to chip)
        }
        return x + width
    }

    /** The offset where the line holding [offset] begins. */
    private fun lineStart(text: CharSequence, offset: Int): Int {
        var i = offset.coerceIn(0, text.length)
        while (i > 0 && text[i - 1] != '\n' && text[i - 1] != '\r') i--
        return i
    }

    /** The offset where the line holding [offset] ends (before its line break). */
    private fun lineEnd(text: CharSequence, offset: Int): Int {
        var i = offset.coerceIn(0, text.length)
        while (i < text.length && text[i] != '\n' && text[i] != '\r') i++
        return i
    }

    private companion object {
        /** A change of up to this many characters at once is typing. */
        const val SMALL_CHANGE = 64
        const val TEXT_SCALE = 0.85f
        const val MIN_ROOM_DP = 40f
        const val TEXT_ALPHA = 0xB3000000.toInt()
        const val STALE_ALPHA = 0x55000000
    }
}
