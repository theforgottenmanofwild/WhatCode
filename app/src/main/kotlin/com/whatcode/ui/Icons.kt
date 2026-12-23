package com.whatcode.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The icons the app draws itself (there are no image resources in the app). */
enum class Icon {
    // find bar
    PREVIOUS, NEXT, CLOSE, SETTINGS, REPLACE, REPLACE_ALL,

    // key rows (the left and right arrow keys use PREVIOUS and NEXT)
    UP, DOWN, TAB, FIND, UNDO, REDO, SAVE, MOVE_UP, MOVE_DOWN, COPY_DOWN, DELETE_LINE, MATCH, EXPAND, WRAP_TAG,

    // sidebar
    MENU, FILES, FOLDER, FILE, CODE, TERMINAL, RUN, GIT,

    // the command palette
    COMMANDS,

    // plugins
    PLUGINS,

    // file explorer: the add button, the layouts, hidden files and the orders
    PLUS, VIEW_DETAILED, VIEW_COMPACT, VIEW_GRID, HIDDEN, SORT_NAME, SORT_SIZE, SORT_DATE, SORT_DESC,

    // screen bars: the overflow menu and the way back
    MORE_VERT, BACK,

    // find bar: the replace row is closed or open
    CHEVRON_RIGHT, CHEVRON_DOWN,

    // key rows: set a bookmark, and go to the next or previous one
    BOOKMARK, BOOKMARK_NEXT, BOOKMARK_PREVIOUS,
}

/**
 * One [Icon], drawn with paths on a 24 x 24 grid and scaled to whatever size it is given.
 * It is drawn in white; tint it with a colour filter (see [Icons.button] and [KeyView.setIcon]) to give it its colour.
 */
class VectorIcon(private val icon: Icon, private val sizePx: Int) : Drawable() {

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.7f
        color = Color.WHITE
    }
    private val fine = Paint(line).apply { strokeWidth = 1.2f }
    private val dashed = Paint(line).apply { pathEffect = DashPathEffect(floatArrayOf(2.2f, 1.8f), 0f) }
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
        textSize = 9.5f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx

    override fun draw(canvas: Canvas) {
        val b = bounds
        val s = min(b.width(), b.height()) / 24f
        canvas.save()
        canvas.translate(b.left + (b.width() - 24 * s) / 2f, b.top + (b.height() - 24 * s) / 2f)
        canvas.scale(s, s)
        when (icon) {
            Icon.PLUGINS -> plug(canvas)
            Icon.PREVIOUS -> arrow(canvas, 180f)
            Icon.TERMINAL -> terminal(canvas)
            Icon.RUN -> run(canvas)
            Icon.GIT -> gitBranch(canvas)
            Icon.NEXT -> arrow(canvas, 0f)
            Icon.UP -> arrow(canvas, 270f)
            Icon.DOWN -> arrow(canvas, 90f)
            Icon.CLOSE -> close(canvas)
            Icon.SETTINGS -> gear(canvas)
            Icon.REPLACE -> replace(canvas, all = false)
            Icon.REPLACE_ALL -> replace(canvas, all = true)
            Icon.TAB -> tab(canvas)
            Icon.FIND -> find(canvas)
            Icon.UNDO -> undo(canvas, mirror = false)
            Icon.REDO -> undo(canvas, mirror = true)
            Icon.SAVE -> save(canvas)
            Icon.MOVE_UP -> moveLines(canvas, up = true)
            Icon.MOVE_DOWN -> moveLines(canvas, up = false)
            Icon.COPY_DOWN -> copyDown(canvas)
            Icon.DELETE_LINE -> trash(canvas)
            Icon.MATCH -> matchPair(canvas)
            Icon.EXPAND -> expand(canvas)
            Icon.WRAP_TAG -> wrapTag(canvas)
            Icon.MENU -> menu(canvas)
            Icon.COMMANDS -> commands(canvas)
            Icon.FILES -> files(canvas)
            Icon.FOLDER -> folder(canvas)
            Icon.FILE -> page(canvas, 0f, 0f)
            Icon.CODE -> code(canvas)
            Icon.PLUS -> plus(canvas)
            Icon.VIEW_DETAILED -> rows(canvas, boxes = true)
            Icon.VIEW_COMPACT -> rows(canvas, boxes = false)
            Icon.VIEW_GRID -> grid(canvas)
            Icon.HIDDEN -> hiddenPage(canvas)
            Icon.SORT_NAME -> sortName(canvas)
            Icon.SORT_SIZE -> sortSize(canvas)
            Icon.SORT_DATE -> calendar(canvas)
            Icon.SORT_DESC -> swapArrows(canvas)
            Icon.MORE_VERT -> moreVert(canvas)
            Icon.BACK -> back(canvas)
            Icon.CHEVRON_RIGHT -> chevron(canvas, 0f)
            Icon.CHEVRON_DOWN -> chevron(canvas, 90f)
            Icon.BOOKMARK -> ribbon(canvas, 7f, 17f)
            Icon.BOOKMARK_NEXT -> bookmarkStep(canvas, forward = true)
            Icon.BOOKMARK_PREVIOUS -> bookmarkStep(canvas, forward = false)
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        line.alpha = alpha
        fine.alpha = alpha
        dashed.alpha = alpha
        solid.alpha = alpha
        letters.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        line.colorFilter = colorFilter
        fine.colorFilter = colorFilter
        dashed.colorFilter = colorFilter
        solid.colorFilter = colorFilter
        letters.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    // ------------------------------------------------------------------ the shapes

    /** A triangle pointing right: the Run button. */
    private fun run(c: Canvas) {
        val p = Path().apply {
            moveTo(8f, 5f)
            lineTo(19f, 12f)
            lineTo(8f, 19f)
            close()
        }
        c.drawPath(p, solid)
        c.drawPath(p, line)
    }

    /** A branch: a line with a side line that leaves it and comes back, and a dot on each end. */
    private fun gitBranch(c: Canvas) {
        val p = Path().apply {
            moveTo(7f, 6.5f)
            lineTo(7f, 17.5f)
            moveTo(17f, 8.5f)
            cubicTo(17f, 13f, 7f, 11f, 7f, 15f)
        }
        c.drawPath(p, line)
        c.drawCircle(7f, 5.5f, 2.2f, line)
        c.drawCircle(7f, 18.5f, 2.2f, line)
        c.drawCircle(17f, 7f, 2.2f, line)
    }

    /** A window with a prompt: a frame, a chevron and a line for the cursor. */
    private fun terminal(c: Canvas) {
        c.drawRoundRect(3f, 4.5f, 21f, 19.5f, 2.5f, 2.5f, line)
        c.drawLine(7f, 9f, 10.2f, 12f, line)
        c.drawLine(10.2f, 12f, 7f, 15f, line)
        c.drawLine(12.5f, 15f, 17f, 15f, line)
    }

    /** A shaft with a chevron head, drawn pointing right and turned by [degrees] (0 right, 90 down, 180 left, 270 up). */
    private fun arrow(c: Canvas, degrees: Float) {
        c.save()
        c.rotate(degrees, 12f, 12f)
        val p = Path().apply {
            moveTo(5f, 12f)
            lineTo(19f, 12f)
            moveTo(13f, 6f)
            lineTo(19f, 12f)
            lineTo(13f, 18f)
        }
        c.drawPath(p, line)
        c.restore()
    }

    /** Two square brackets with an arrow pointing both ways between them: jump to the matching one. */
    private fun matchPair(c: Canvas) {
        val p = Path().apply {
            moveTo(8f, 5f)
            lineTo(4.5f, 5f)
            lineTo(4.5f, 19f)
            lineTo(8f, 19f)
            moveTo(16f, 5f)
            lineTo(19.5f, 5f)
            lineTo(19.5f, 19f)
            lineTo(16f, 19f)
            moveTo(9.5f, 12f)
            lineTo(14.5f, 12f)
            moveTo(11.3f, 10f)
            lineTo(9.5f, 12f)
            lineTo(11.3f, 14f)
            moveTo(12.7f, 10f)
            lineTo(14.5f, 12f)
            lineTo(12.7f, 14f)
        }
        c.drawPath(p, line)
    }

    /** A dashed box with an arrow head pushing out of each corner: expand the selection. */
    private fun expand(c: Canvas) {
        c.drawRect(RectF(8.5f, 8.5f, 15.5f, 15.5f), dashed)
        val p = Path().apply {
            moveTo(4f, 8.5f)
            lineTo(4f, 4f)
            lineTo(8.5f, 4f)
            moveTo(15.5f, 4f)
            lineTo(20f, 4f)
            lineTo(20f, 8.5f)
            moveTo(20f, 15.5f)
            lineTo(20f, 20f)
            lineTo(15.5f, 20f)
            moveTo(8.5f, 20f)
            lineTo(4f, 20f)
            lineTo(4f, 15.5f)
        }
        c.drawPath(p, line)
    }

    /** Two angle brackets with a line of text between them: wrap in a tag. */
    private fun wrapTag(c: Canvas) {
        val p = Path().apply {
            moveTo(7.5f, 6f)
            lineTo(2.5f, 12f)
            lineTo(7.5f, 18f)
            moveTo(16.5f, 6f)
            lineTo(21.5f, 12f)
            lineTo(16.5f, 18f)
            moveTo(9f, 12f)
            lineTo(15f, 12f)
        }
        c.drawPath(p, line)
    }

    /** A prompt arrow and three lines of different lengths: a list of commands. */
    private fun commands(c: Canvas) {
        val p = Path().apply {
            moveTo(3.5f, 6f)
            lineTo(7.5f, 9.5f)
            lineTo(3.5f, 13f)
            moveTo(11f, 7f)
            lineTo(20.5f, 7f)
            moveTo(11f, 12f)
            lineTo(20.5f, 12f)
            moveTo(11f, 17f)
            lineTo(17f, 17f)
        }
        c.drawPath(p, line)
    }

    /** Three horizontal bars. */
    private fun menu(c: Canvas) {
        val p = Path().apply {
            moveTo(4f, 6.5f)
            lineTo(20f, 6.5f)
            moveTo(4f, 12f)
            lineTo(20f, 12f)
            moveTo(4f, 17.5f)
            lineTo(20f, 17.5f)
        }
        c.drawPath(p, line)
    }

    /** A plug: two prongs, a rounded body and the start of its cord. */
    private fun plug(c: Canvas) {
        c.drawRoundRect(5.5f, 8f, 18.5f, 17f, 2.5f, 2.5f, line)
        c.drawLine(9f, 8f, 9f, 3.5f, line)
        c.drawLine(15f, 8f, 15f, 3.5f, line)
        c.drawLine(12f, 17f, 12f, 21f, line)
    }

    /** A folder with a tab. */
    private fun folder(c: Canvas) {
        val p = Path().apply {
            moveTo(3f, 6f)
            lineTo(9.5f, 6f)
            lineTo(11.5f, 8.5f)
            lineTo(21f, 8.5f)
            lineTo(21f, 19f)
            lineTo(3f, 19f)
            close()
        }
        c.drawPath(p, line)
    }

    /** Two angle brackets with a slash between them. */
    private fun code(c: Canvas) {
        val p = Path().apply {
            moveTo(8f, 7f)
            lineTo(3f, 12f)
            lineTo(8f, 17f)
            moveTo(16f, 7f)
            lineTo(21f, 12f)
            lineTo(16f, 17f)
            moveTo(13.5f, 5f)
            lineTo(10.5f, 19f)
        }
        c.drawPath(p, line)
    }

    /** One page with a folded corner, moved by ([dx], [dy]). */
    private fun page(c: Canvas, dx: Float, dy: Float, paint: Paint = line) {
        val p = Path().apply {
            moveTo(6f + dx, 3f + dy)
            lineTo(14f + dx, 3f + dy)
            lineTo(19f + dx, 8f + dy)
            lineTo(19f + dx, 21f + dy)
            lineTo(6f + dx, 21f + dy)
            close()
            moveTo(14f + dx, 3f + dy)
            lineTo(14f + dx, 8f + dy)
            lineTo(19f + dx, 8f + dy)
        }
        c.drawPath(p, paint)
    }

    /** Two pages, one behind the other. */
    private fun files(c: Canvas) {
        c.save()
        c.translate(7f, 0f)
        c.scale(0.75f, 0.75f)
        page(c, 0f, 0f)
        c.restore()
        c.save()
        c.translate(0f, 4f)
        c.scale(0.75f, 0.75f)
        page(c, 0f, 0f)
        c.restore()
    }

    private fun moreVert(c: Canvas) {
        for (y in floatArrayOf(5.5f, 12f, 18.5f)) c.drawCircle(12f, y, 1.8f, solid)
    }

    private fun back(c: Canvas) {
        val p = Path().apply {
            moveTo(15f, 5f)
            lineTo(8f, 12f)
            lineTo(15f, 19f)
        }
        c.drawPath(p, line)
    }

    /** A chevron pointing right, turned by [degrees]. */
    private fun chevron(c: Canvas, degrees: Float) {
        c.save()
        c.rotate(degrees, 12f, 12f)
        val p = Path().apply {
            moveTo(9f, 5f)
            lineTo(16f, 12f)
            lineTo(9f, 19f)
        }
        c.drawPath(p, line)
        c.restore()
    }

    private fun ribbon(c: Canvas, left: Float, right: Float) {
        val p = Path().apply {
            moveTo(left, 4f)
            lineTo(right, 4f)
            lineTo(right, 20f)
            lineTo((left + right) / 2f, 15.5f)
            lineTo(left, 20f)
            close()
        }
        c.drawPath(p, line)
    }

    /** A narrow bookmark with a chevron on the side it leads to. */
    private fun bookmarkStep(c: Canvas, forward: Boolean) {
        ribbon(c, if (forward) 3f else 12f, if (forward) 12f else 21f)
        val tip = if (forward) 21f else 3f
        val back = if (forward) 16f else 8f
        val p = Path().apply {
            moveTo(back, 7f)
            lineTo(tip, 12f)
            lineTo(back, 17f)
        }
        c.drawPath(p, line)
    }

    private fun close(c: Canvas) {
        val p = Path().apply {
            moveTo(6f, 6f)
            lineTo(18f, 18f)
            moveTo(18f, 6f)
            lineTo(6f, 18f)
        }
        c.drawPath(p, line)
    }

    /** A cog: eight teeth round a hub with a hole in the middle. */
    private fun gear(c: Canvas) {
        fun at(r: Float, deg: Float): Pair<Float, Float> {
            val a = Math.toRadians(deg.toDouble())
            return (12 + r * cos(a)).toFloat() to (12 + r * sin(a)).toFloat()
        }
        val p = Path().apply { fillType = Path.FillType.EVEN_ODD }
        for (i in 0 until 8) {
            val a = i * 45f
            val pts = listOf(at(7.6f, a - 15f), at(10.4f, a - 9f), at(10.4f, a + 9f), at(7.6f, a + 15f))
            for ((n, pt) in pts.withIndex()) {
                if (i == 0 && n == 0) p.moveTo(pt.first, pt.second) else p.lineTo(pt.first, pt.second)
            }
        }
        p.close()
        p.addCircle(12f, 12f, 3.2f, Path.Direction.CW)
        c.drawPath(p, solid)
    }

    /**
     * A dashed selection box, an arrow bending down and across from it, and what it lands on:
     * one box for a single replacement, a row of three small ones for replace all.
     */
    private fun replace(c: Canvas, all: Boolean) {
        c.drawRect(RectF(2.5f, 3.5f, 12f, 9.5f), dashed)
        val arrow = Path().apply {
            moveTo(7f, 9.5f)
            lineTo(7f, 16f)
            lineTo(11f, 16f)
            moveTo(9f, 14f)
            lineTo(11f, 16f)
            lineTo(9f, 18f)
        }
        c.drawPath(arrow, line)
        if (all) {
            for (i in 0 until 3) {
                val x = 12.4f + i * 3.9f
                c.drawRect(RectF(x, 14.4f, x + 3.2f, 17.6f), fine)
            }
        } else {
            c.drawRect(RectF(13.5f, 12f, 21.5f, 20f), line)
        }
    }

    /** An arrow running into a bar: the Tab key. */
    private fun tab(c: Canvas) {
        val p = Path().apply {
            moveTo(4f, 12f)
            lineTo(16f, 12f)
            moveTo(11f, 7f)
            lineTo(16f, 12f)
            lineTo(11f, 17f)
            moveTo(20f, 6f)
            lineTo(20f, 18f)
        }
        c.drawPath(p, line)
    }

    /** A magnifying glass. */
    private fun find(c: Canvas) {
        c.drawCircle(10.5f, 10.5f, 6f, line)
        c.drawLine(15f, 15f, 20.5f, 20.5f, line)
    }

    /** A line that turns back on itself with its head on the left (undo); mirrored it is redo. */
    private fun undo(c: Canvas, mirror: Boolean) {
        c.save()
        if (mirror) {
            c.translate(24f, 0f)
            c.scale(-1f, 1f)
        }
        val p = Path().apply {
            moveTo(5f, 9f)
            lineTo(13f, 9f)
            arcTo(RectF(7f, 9f, 19f, 21f), -90f, 180f)
            lineTo(8f, 21f)
            moveTo(9f, 5f)
            lineTo(5f, 9f)
            lineTo(9f, 13f)
        }
        c.drawPath(p, line)
        c.restore()
    }

    /** A floppy disk. */
    private fun save(c: Canvas) {
        val p = Path().apply {
            moveTo(4f, 4f)
            lineTo(17f, 4f)
            lineTo(20f, 7f)
            lineTo(20f, 20f)
            lineTo(4f, 20f)
            close()
            moveTo(8f, 4f)
            lineTo(8f, 9f)
            lineTo(15f, 9f)
            lineTo(15f, 4f)
            moveTo(7f, 20f)
            lineTo(7f, 13f)
            lineTo(17f, 13f)
            lineTo(17f, 20f)
        }
        c.drawPath(p, line)
    }

    /** An arrow on the right, up or down, and text lines on the left. */
    private fun lineArrow(c: Canvas, up: Boolean) {
        val end = if (up) 6f else 18f
        val start = if (up) 18f else 6f
        val back = end + if (up) 4f else -4f
        val p = Path().apply {
            moveTo(19f, start)
            lineTo(19f, end)
            moveTo(15.5f, back)
            lineTo(19f, end)
            lineTo(22.5f, back)
        }
        c.drawPath(p, line)
    }

    /** Move line up or down: three lines of text and an arrow. */
    private fun moveLines(c: Canvas, up: Boolean) {
        for (y in listOf(6f, 12f, 18f)) c.drawLine(3.5f, y, 13f, y, line)
        lineArrow(c, up)
    }

    /** Copy line down: a line, a dashed copy of it below, and a down arrow. */
    private fun copyDown(c: Canvas) {
        c.drawLine(3.5f, 7f, 13f, 7f, line)
        c.drawLine(3.5f, 17f, 13f, 17f, dashed)
        lineArrow(c, up = false)
    }

    /** A plus: the add button. */
    private fun plus(c: Canvas) {
        val p = Path().apply {
            moveTo(12f, 5f)
            lineTo(12f, 19f)
            moveTo(5f, 12f)
            lineTo(19f, 12f)
        }
        c.drawPath(p, line)
    }

    /** Three rows: each with a small box and two lines of text ([boxes]), or a dot and one line. */
    private fun rows(c: Canvas, boxes: Boolean) {
        for (y in listOf(6.5f, 12f, 17.5f)) {
            if (boxes) {
                c.drawRect(RectF(3.5f, y - 2f, 7.5f, y + 2f), fine)
                c.drawLine(10f, y - 1.2f, 20.5f, y - 1.2f, fine)
                c.drawLine(10f, y + 1.4f, 17f, y + 1.4f, fine)
            } else {
                c.drawCircle(4.8f, y, 1.1f, solid)
                c.drawLine(8.5f, y, 20.5f, y, line)
            }
        }
    }

    /** Four tiles. */
    private fun grid(c: Canvas) {
        c.drawRoundRect(RectF(4f, 4f, 10.5f, 10.5f), 1.2f, 1.2f, line)
        c.drawRoundRect(RectF(13.5f, 4f, 20f, 10.5f), 1.2f, 1.2f, line)
        c.drawRoundRect(RectF(4f, 13.5f, 10.5f, 20f), 1.2f, 1.2f, line)
        c.drawRoundRect(RectF(13.5f, 13.5f, 20f, 20f), 1.2f, 1.2f, line)
    }

    /** A page drawn with a dashed line: the files that are hidden. */
    private fun hiddenPage(c: Canvas) = page(c, 0f, 0f, dashed)

    /** A over Z, and an arrow pointing down: by name. */
    private fun sortName(c: Canvas) {
        c.drawText("A", 7.5f, 10.5f, letters)
        c.drawText("Z", 7.5f, 20.5f, letters)
        val p = Path().apply {
            moveTo(17f, 4.5f)
            lineTo(17f, 19.5f)
            moveTo(14.2f, 16.7f)
            lineTo(17f, 19.5f)
            lineTo(19.8f, 16.7f)
        }
        c.drawPath(p, line)
    }

    /** Three lines, each shorter than the one above: by size. */
    private fun sortSize(c: Canvas) {
        c.drawLine(4f, 6f, 20f, 6f, line)
        c.drawLine(4f, 12f, 15f, 12f, line)
        c.drawLine(4f, 18f, 10f, 18f, line)
    }

    /** A calendar page: by date. */
    private fun calendar(c: Canvas) {
        c.drawRoundRect(RectF(4f, 5.5f, 20f, 20f), 1.8f, 1.8f, line)
        val p = Path().apply {
            moveTo(4f, 10f)
            lineTo(20f, 10f)
            moveTo(8.5f, 3.5f)
            lineTo(8.5f, 7.5f)
            moveTo(15.5f, 3.5f)
            lineTo(15.5f, 7.5f)
        }
        c.drawPath(p, line)
    }

    /** One arrow down and one up, side by side: the order turned round. */
    private fun swapArrows(c: Canvas) {
        val p = Path().apply {
            moveTo(8f, 5f)
            lineTo(8f, 19f)
            moveTo(5f, 16f)
            lineTo(8f, 19f)
            lineTo(11f, 16f)
            moveTo(16f, 19f)
            lineTo(16f, 5f)
            moveTo(13f, 8f)
            lineTo(16f, 5f)
            lineTo(19f, 8f)
        }
        c.drawPath(p, line)
    }

    /** A bin: the Delete line key. */
    private fun trash(c: Canvas) {
        val p = Path().apply {
            moveTo(5f, 7f)
            lineTo(19f, 7f)
            moveTo(9f, 7f)
            lineTo(9f, 4.5f)
            lineTo(15f, 4.5f)
            lineTo(15f, 7f)
            moveTo(7f, 7f)
            lineTo(8f, 20f)
            lineTo(16f, 20f)
            lineTo(17f, 7f)
        }
        c.drawPath(p, line)
    }
}

/** A key that can show a drawn [Icon] centred in it instead of (or as well as) text. Used by the key rows. */
class KeyView(context: Context) : TextView(context) {
    private var icon: VectorIcon? = null

    /** Draws a bar under the label, for a modifier that stays on. */
    var locked = false
        set(v) {
            if (field == v) return
            field = v
            invalidate()
        }
    private val lockBar = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setIcon(kind: Icon, color: Int, sizeDp: Int = 22) {
        val px = (sizeDp * resources.displayMetrics.density).toInt()
        icon = VectorIcon(kind, px).also { it.setColorFilter(color, PorterDuff.Mode.SRC_ATOP) }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (locked) {
            val dp = resources.displayMetrics.density
            lockBar.color = currentTextColor
            canvas.drawRoundRect(width / 2f - 10 * dp, height - 9 * dp, width / 2f + 10 * dp, height - 6 * dp, 2 * dp, 2 * dp, lockBar)
        }
        val d = icon ?: return
        val l = (width - d.intrinsicWidth) / 2
        val t = (height - d.intrinsicHeight) / 2
        d.setBounds(l, t, l + d.intrinsicWidth, t + d.intrinsicHeight)
        d.draw(canvas)
    }
}

object Icons {
    /** A tappable icon: [icon] drawn at 22 dp and tinted with [color], centred in whatever room the layout gives it. */
    fun button(context: Context, icon: Icon, description: String, color: Int, onClick: () -> Unit): ImageView =
        ImageView(context).apply {
            val density = context.resources.displayMetrics.density
            setImageDrawable(VectorIcon(icon, (22 * density).toInt()))
            scaleType = ImageView.ScaleType.CENTER
            setColorFilter(color)
            contentDescription = description
            background = AppTheme.pressable(context, Color.TRANSPARENT, AppTheme.palette(context).ripple, 12f)
            setOnClickListener { onClick() }
        }
}
