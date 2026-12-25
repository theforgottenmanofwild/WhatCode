package com.whatcode.terminal

import com.whatcode.settings.EditorFont
import com.whatcode.settings.AppearanceSettings
import com.whatcode.settings.Tweaks
import com.whatcode.settings.TweakSettings
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.text.InputType
import android.view.ActionMode
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import com.whatcode.accessibility.AccessibilityText
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.OverScroller
import com.whatcode.settings.TerminalSettings
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Draws one session's screen and turns touches and keys into what the program expects. The rows are kept in a
 * picture and only the ones that changed are drawn again; however fast the output comes, a redraw is asked for at
 * most once per frame.
 */
class TerminalView(context: Context) : View(context) {

    /** The sticky Ctrl and Alt of the extra-keys row. */
    interface Modifiers {
        fun held(): Int

        /** A key was typed: a modifier that was for one key only is released. */
        fun used()
    }

    var modifiers: Modifiers? = null
    var onOpenLink: (String) -> Unit = {}
    var onFontSize: (Int) -> Unit = {}

    /** Enter was pressed in a session whose shell has ended. */
    var onCloseRequest: (TerminalSession) -> Unit = {}

    @Volatile private var session: TerminalSession? = null
    private var drawn: TerminalEmulator? = null

    private lateinit var colors: TerminalColors
    private var cursorChoice = TerminalSettings.CursorChoice.BLOCK
    private var blinkChosen = true
    private var mouseOn = true
    private var bracketedOn = true
    private var fontSize = 13

    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val fill = Paint()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var cellW = 10f
    private var cellH = 20
    private var baseline = 15f

    private var bitmap: Bitmap? = null
    private var bitmapCanvas: Canvas? = null
    private var redrawAll = true

    /** How many lines above the newest the view is scrolled. */
    private var scrolled = 0
    private var seenPushed = 0L

    private var blinkOn = true
    private var blinkMs = 530L
    private var flashMs = 120L
    private var flashAlpha = 85
    private var flashing = false

    // selection, in line numbers that stay the same while lines leave the scrollback
    private var selStart: Pair<Long, Int>? = null
    private var selEnd: Pair<Long, Int>? = null
    private var selecting = false
    private var actionMode: ActionMode? = null

    private var scrollRest = 0f
    private val scroller = OverScroller(context)
    private var flingLast = 0
    private var mouseButton = -1
    private var pinchSize = 0f

    private val blink = object : Runnable {
        override fun run() {
            blinkOn = !blinkOn
            invalidate()
            postDelayed(this, blinkMs)
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    /** A screen reader gets the rows that are on screen. */
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        val em = session?.emulator
        val rows = if (em == null) emptyList() else {
            val top = (em.historySize - scrolled).coerceAtLeast(0)
            em.textBetween(top, 0, top + em.rows - 1, em.cols - 1).split('\n')
        }
        info.text = AccessibilityText.terminal(rows)
    }

    // ------------------------------------------------------------------ what the owner sets

    fun configure(settings: TerminalSettings, newColors: TerminalColors) {
        colors = newColors
        cursorChoice = settings.cursor
        blinkChosen = settings.cursorBlink
        mouseOn = settings.mouse
        bracketedOn = settings.bracketedPaste
        isHapticFeedbackEnabled = true
        val tweaks = TweakSettings(context)
        blinkMs = tweaks[Tweaks.TERM_BLINK].toLong()
        flashMs = tweaks[Tweaks.TERM_BELL_MS].toLong()
        flashAlpha = tweaks[Tweaks.TERM_BELL_ALPHA]
        // A new interval takes over at the next draw.
        removeCallbacksIfStill(false)
        text.typeface = when (tweaks[Tweaks.TERM_FONT]) {
            Tweaks.FONT_MONOSPACE -> Typeface.MONOSPACE
            Tweaks.FONT_EDITOR -> AppearanceSettings(context).font.typeface()
            else -> EditorFont.SERIF_MONOSPACE.typeface()
        }
        setFontSize(settings.fontSize)
        redrawAll = true
        invalidate()
    }

    private fun setFontSize(sp: Int) {
        fontSize = sp
        text.textSize = sp * resources.displayMetrics.scaledDensity
        cellW = text.measureText("M")
        val m = text.fontMetrics
        cellH = maxOf((m.descent - m.ascent).roundToInt(), 1)
        baseline = -m.ascent
        fitSize()
    }

    fun show(s: TerminalSession?) {
        if (s !== session) {
            session = s
            scrolled = 0
            seenPushed = s?.emulator?.pushedCount ?: 0
            clearSelection()
        }
        fitSize()
        redrawAll = true
        invalidate()
    }

    /**
     * Asks for a redraw because [changed] printed something; safe from any thread. However often it is called, the
     * system draws once at the next frame.
     */
    fun requestFrame(changed: TerminalSession) {
        if (changed === session) postInvalidateOnAnimation()
    }

    fun flash() {
        flashing = true
        invalidate()
        postDelayed({
            flashing = false
            invalidate()
        }, flashMs)
    }

    private fun fitSize() {
        val s = session ?: return
        if (width <= 0 || height <= 0) return
        val cols = maxOf((width / cellW).toInt(), 2)
        val rows = maxOf(height / cellH, 1)
        s.emulator.cellWidthPx = cellW.roundToInt()
        s.emulator.cellHeightPx = cellH
        s.resize(cols, rows)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        bitmap = null
        redrawAll = true
        fitSize()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        redrawAll = true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(blink)
        blinking = false
        actionMode?.finish()
        super.onDetachedFromWindow()
    }

    // ------------------------------------------------------------------ drawing

    private fun argb(color: Int, fallback: Int): Int = when (TermColor.tag(color)) {
        TermColor.TAG_INDEXED -> {
            val i = TermColor.index(color)
            if (i < 16) colors.ansi[i] else 0xFF000000.toInt() or TermColor.cubeColor(i)
        }
        TermColor.TAG_RGB -> 0xFF000000.toInt() or TermColor.rgbValue(color)
        else -> fallback
    }

    override fun onDraw(canvas: Canvas) {
        if (!::colors.isInitialized) return
        val s = session
        if (s == null || width <= 0 || height <= 0) {
            canvas.drawColor(colors.background)
            return
        }
        val em = s.emulator
        if (em !== drawn) {
            drawn = em
            em.cellWidthPx = cellW.roundToInt()
            em.cellHeightPx = cellH
            scrolled = 0
            seenPushed = em.pushedCount
            redrawAll = true
        }
        val picture = bitmap ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            bitmap = it
            bitmapCanvas = Canvas(it)
            redrawAll = true
        }
        synchronized(em.lock) {
            em.defaultForeground = colors.foreground and 0xFFFFFF
            em.defaultBackground = colors.background and 0xFFFFFF
            em.defaultCursorColor = colors.cursor and 0xFFFFFF
            // A scrolled view stays on the same lines while new ones arrive below.
            val pushed = em.pushedCount
            if (scrolled > 0 && pushed != seenPushed) {
                scrolled += (pushed - seenPushed).toInt()
                redrawAll = true
            }
            seenPushed = pushed
            scrolled = scrolled.coerceIn(0, em.historySize)
            // A program that is half way through drawing (mode 2026) is shown once it has finished.
            if (!em.synchronizedOutput || redrawAll) {
                val dirty = em.takeDirty()
                val c = bitmapCanvas!!
                val top = em.historySize - scrolled
                if (redrawAll || scrolled > 0) {
                    c.drawColor(background(em))
                    for (y in 0 until em.rows) drawRow(c, em, em.lineAt(top + y), y)
                    redrawAll = false
                } else if (dirty != null) {
                    for (y in dirty) if (y in 0 until em.rows) drawRow(c, em, em.lineAt(top + y), y)
                }
            }
            canvas.drawBitmap(picture, 0f, 0f, null)
            drawSelection(canvas, em)
            drawCursor(canvas, em)
        }
        if (flashing) canvas.drawColor((colors.foreground and 0xFFFFFF) or (flashAlpha shl 24))
    }

    private fun background(em: TerminalEmulator) = if (em.reverseVideo) colors.foreground else colors.background

    private fun drawRow(c: Canvas, em: TerminalEmulator, row: Line, y: Int) {
        val topPx = (y * cellH).toFloat()
        val defaultFg = if (em.reverseVideo) colors.background else colors.foreground
        val defaultBg = background(em)
        fill.color = defaultBg
        c.drawRect(0f, topPx, width.toFloat(), topPx + cellH, fill)
        val count = minOf(row.cols, em.cols)
        // All backgrounds first, so a glyph that reaches into the next cell is not cut off.
        for (x in 0 until count) {
            val attr = row.attr[x]
            val bg = if (attr and Attr.INVERSE != 0) argb(row.fg[x], defaultFg) else argb(row.bg[x], defaultBg)
            if (bg != defaultBg) {
                fill.color = bg
                c.drawRect(x * cellW, topPx, (x + 1) * cellW, topPx + cellH, fill)
            }
        }
        for (x in 0 until count) {
            val attr = row.attr[x]
            if (attr and (Attr.WIDE_TAIL or Attr.HIDDEN) != 0) continue
            val link = row.linkAt(x) != 0
            val underlined = attr and Attr.ANY_UNDERLINE != 0 || link
            val blank = row.cp[x] == 0 || row.cp[x] == ' '.code
            if (blank && !underlined && attr and Attr.STRIKE == 0) continue
            var fg = if (attr and Attr.INVERSE != 0) argb(row.bg[x], defaultBg) else argb(row.fg[x], defaultFg)
            if (attr and Attr.DIM != 0) fg = (fg and 0xFFFFFF) or 0x99000000.toInt()
            val left = x * cellW
            val w = if (attr and Attr.WIDE != 0) cellW * 2 else cellW
            if (!blank) {
                text.color = fg
                text.isFakeBoldText = attr and Attr.BOLD != 0
                text.textSkewX = if (attr and Attr.ITALIC != 0) -0.2f else 0f
                val s = row.textAt(x)
                val measured = text.measureText(s)
                // A glyph from a fallback font can be wider than its cells: squeeze it in.
                if (measured > w * 1.05f) text.textScaleX = w / measured
                c.drawText(s, left, topPx + baseline, text)
                text.textScaleX = 1f
            }
            line.color = fg
            line.strokeWidth = maxOf(cellH / 18f, 1f)
            line.pathEffect = null
            val under = topPx + cellH - line.strokeWidth * 1.5f
            if (underlined) {
                when {
                    attr and Attr.DOUBLE_UNDERLINE != 0 -> {
                        c.drawLine(left, under, left + w, under, line)
                        c.drawLine(left, under - line.strokeWidth * 2, left + w, under - line.strokeWidth * 2, line)
                    }
                    attr and Attr.CURLY_UNDERLINE != 0 -> {
                        val wave = Path()
                        wave.moveTo(left, under)
                        wave.quadTo(left + w / 4, under - line.strokeWidth * 3, left + w / 2, under)
                        wave.quadTo(left + w * 3 / 4, under + line.strokeWidth * 2, left + w, under)
                        c.drawPath(wave, line)
                    }
                    else -> {
                        if (attr and Attr.DOTTED_UNDERLINE != 0) line.pathEffect = DashPathEffect(floatArrayOf(2f, 3f), 0f)
                        if (attr and Attr.DASHED_UNDERLINE != 0) line.pathEffect = DashPathEffect(floatArrayOf(w / 2, w / 4), 0f)
                        c.drawLine(left, under, left + w, under, line)
                    }
                }
            }
            if (attr and Attr.STRIKE != 0) c.drawLine(left, topPx + cellH / 2f, left + w, topPx + cellH / 2f, line)
        }
    }

    private fun drawCursor(canvas: Canvas, em: TerminalEmulator) {
        val blinks = em.cursorBlinks ?: blinkChosen
        val moving = blinks && isFocused && blinkMs > 0
        removeCallbacksIfStill(moving)
        if (!em.cursorVisible || scrolled > 0 || session?.state != SessionState.CONNECTED) return
        if (moving && !blinkOn) return
        val shape = if (em.cursorStyleCode == 0) CursorShape.valueOf(cursorChoice.name) else em.cursorShape
        val x = em.cursorX.coerceIn(0, em.cols - 1)
        val y = em.cursorY.coerceIn(0, em.rows - 1)
        val left = x * cellW
        val top = (y * cellH).toFloat()
        fill.color = colors.cursor
        if (!isFocused) {
            line.color = colors.cursor
            line.pathEffect = null
            line.strokeWidth = 2f
            canvas.drawRect(left, top, left + cellW, top + cellH, line)
            return
        }
        when (shape) {
            CursorShape.UNDERLINE -> canvas.drawRect(left, top + cellH - cellH / 8f, left + cellW, top + cellH, fill)
            CursorShape.BAR -> canvas.drawRect(left, top, left + maxOf(cellW / 6f, 2f), top + cellH, fill)
            CursorShape.BLOCK -> {
                canvas.drawRect(left, top, left + cellW, top + cellH, fill)
                val row = em.screenLine(y)
                if (x < row.cols && row.cp[x] != 0) {
                    text.color = colors.background
                    text.isFakeBoldText = false
                    text.textSkewX = 0f
                    canvas.drawText(row.textAt(x), left, top + baseline, text)
                }
            }
        }
    }

    private var blinking = false

    private fun removeCallbacksIfStill(wanted: Boolean) {
        if (wanted == blinking) return
        blinking = wanted
        removeCallbacks(blink)
        blinkOn = true
        if (wanted) postDelayed(blink, blinkMs)
    }

    private fun drawSelection(canvas: Canvas, em: TerminalEmulator) {
        val (from, to) = ordered() ?: return
        val top = em.evictedCount + em.historySize - scrolled
        fill.color = colors.selection
        for (y in 0 until em.rows) {
            val n = top + y
            if (n < from.first || n > to.first) continue
            val a = if (n == from.first) from.second else 0
            val b = if (n == to.first) to.second + 1 else em.cols
            canvas.drawRect(a * cellW, (y * cellH).toFloat(), b * cellW, ((y + 1) * cellH).toFloat(), fill)
        }
    }

    // ------------------------------------------------------------------ selecting, copying, pasting

    private fun ordered(): Pair<Pair<Long, Int>, Pair<Long, Int>>? {
        val a = selStart ?: return null
        val b = selEnd ?: return null
        return if (a.first < b.first || (a.first == b.first && a.second <= b.second)) a to b else b to a
    }

    private fun cellAt(x: Float, y: Float): Pair<Int, Int> {
        val em = session!!.emulator
        return (x / cellW).toInt().coerceIn(0, em.cols - 1) to (y / cellH).toInt().coerceIn(0, em.rows - 1)
    }

    private fun lineNumber(row: Int): Long {
        val em = session!!.emulator
        return em.evictedCount + em.historySize - scrolled + row
    }

    private fun selectWord(x: Float, y: Float) {
        val em = session?.emulator ?: return
        val (col, row) = cellAt(x, y)
        synchronized(em.lock) {
            val r = em.lineAt((em.historySize - scrolled + row).coerceIn(0, em.totalLines - 1))
            fun word(i: Int) = i in 0 until r.cols && r.textAt(i).isNotBlank()
            var a = col
            var b = col
            if (word(col)) {
                while (word(a - 1)) a--
                while (word(b + 1)) b++
            }
            selStart = lineNumber(row) to a
            selEnd = lineNumber(row) to b
        }
        selecting = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    private fun clearSelection() {
        selStart = null
        selEnd = null
        selecting = false
        actionMode?.finish()
        invalidate()
    }

    private fun showSelectionMenu() {
        if (actionMode != null) return
        actionMode = startActionMode(object : ActionMode.Callback2() {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                menu.add(0, 1, 0, "Copy")
                menu.add(0, 2, 1, "Paste")
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (item.itemId == 1) copy() else paste()
                clearSelection()
                return true
            }

            override fun onDestroyActionMode(mode: ActionMode) {
                actionMode = null
                selStart = null
                selEnd = null
                invalidate()
            }

            override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
                val em = session?.emulator
                val range = ordered()
                if (em == null || range == null) return super.onGetContentRect(mode, view, outRect)
                val top = em.evictedCount + em.historySize - scrolled
                val a = ((range.first.first - top) * cellH).toInt().coerceIn(0, height)
                val b = ((range.second.first - top + 1) * cellH).toInt().coerceIn(0, height)
                outRect.set(0, a, width, b)
            }
        }, ActionMode.TYPE_FLOATING)
    }

    private fun copy() {
        val em = session?.emulator ?: return
        val (from, to) = ordered() ?: return
        val copied = synchronized(em.lock) {
            val first = (from.first - em.evictedCount).toInt()
            val last = (to.first - em.evictedCount).toInt()
            if (last < 0) return
            em.textBetween(maxOf(first, 0), if (first < 0) 0 else from.second, last, to.second)
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Terminal", copied))
    }

    fun paste() {
        val s = session ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
        if (clip.isNullOrEmpty()) return
        scrolled = 0
        s.send(KeyEncoder.paste(clip, bracketedOn && s.emulator.bracketedPaste))
        redrawAll = true
        invalidate()
    }

    // ------------------------------------------------------------------ touch and mouse

    private val mouseActive: Boolean get() = mouseOn && scrolled == 0 && (session?.emulator?.mouseTracking ?: 0) != 0

    private fun mouse(button: Int, x: Float, y: Float, press: Boolean, motion: Boolean = false, mods: Int = 0) {
        val s = session ?: return
        val em = s.emulator
        val (col, row) = cellAt(x, y)
        MouseEncoder.encode(button, col + 1, row + 1, press, motion, mods, em.mouseSgr, em.mouseUtf8, em.mouseUrxvt)
            ?.let { s.send(it) }
    }

    /** Scrolls by [lines] (positive: towards older output), in the way the running program expects. */
    private fun scrollLines(lines: Int, x: Float, y: Float) {
        val s = session ?: return
        val em = s.emulator
        when {
            mouseActive -> repeat(minOf(abs(lines), 20)) {
                mouse(if (lines > 0) MouseEncoder.WHEEL_UP else MouseEncoder.WHEEL_DOWN, x, y, true)
            }
            em.altActive -> if (em.alternateScroll) repeat(minOf(abs(lines), 20)) {
                s.send(KeyEncoder.key(if (lines > 0) TermKey.UP else TermKey.DOWN, appCursor = em.appCursorKeys))
            }
            else -> {
                scrolled = (scrolled + lines).coerceIn(0, em.historySize)
                redrawAll = true
                invalidate()
            }
        }
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            scrollRest = 0f
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val s = session ?: return true
            if (selStart != null) {
                clearSelection()
                return true
            }
            val em = s.emulator
            val (col, row) = cellAt(e.x, e.y)
            val url = synchronized(em.lock) {
                val r = em.lineAt((em.historySize - scrolled + row).coerceIn(0, em.totalLines - 1))
                if (col < r.cols) em.linkUrl(r.linkAt(col)) else null
            }
            if (url != null) {
                onOpenLink(url)
                return true
            }
            showKeyboard()
            if (mouseActive) {
                mouse(MouseEncoder.LEFT, e.x, e.y, true)
                mouse(MouseEncoder.LEFT, e.x, e.y, false)
            }
            return true
        }

        override fun onLongPress(e: MotionEvent) = selectWord(e.x, e.y)

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (selecting || scaling.isInProgress) return true
            scrollRest -= dy
            val lines = (scrollRest / cellH).toInt()
            if (lines != 0) {
                scrollRest -= lines * cellH
                scrollLines(lines, e2.x, e2.y)
            }
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            val em = session?.emulator ?: return false
            if (selecting || mouseActive || em.altActive) return false
            flingLast = 0
            scroller.fling(0, 0, 0, vy.toInt(), 0, 0, -1_000_000, 1_000_000)
            postInvalidateOnAnimation()
            return true
        }
    })

    private val scaling = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            pinchSize = fontSize.toFloat()
            return true
        }

        override fun onScale(d: ScaleGestureDetector): Boolean {
            pinchSize = (pinchSize * d.scaleFactor)
                .coerceIn(TerminalSettings.FONT_RANGE.first.toFloat(), TerminalSettings.FONT_RANGE.last.toFloat())
            val sp = pinchSize.roundToInt()
            if (sp != fontSize) {
                setFontSize(sp)
                redrawAll = true
                invalidate()
                onFontSize(sp)
            }
            return true
        }
    })

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        val lines = (scroller.currY - flingLast) / cellH
        if (lines != 0) {
            flingLast += lines * cellH
            scrollLines(lines, 0f, 0f)
        }
        postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (session == null) return false
        if (event.isFromSource(InputDevice.SOURCE_MOUSE) && mouseActive) return hardwareMouse(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        scaling.onTouchEvent(event)
        gestures.onTouchEvent(event)
        if (selecting) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val (col, row) = cellAt(event.x, event.y)
                    val here = lineNumber(row) to col
                    // The first move after the long press must not shrink the selected word.
                    val range = ordered()
                    if (range != null && (here.first != range.first.first || col < range.first.second || col > range.second.second)) {
                        selEnd = here
                        invalidate()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    selecting = false
                    showSelectionMenu()
                }
            }
        }
        return true
    }

    private fun hardwareMouse(event: MotionEvent): Boolean {
        val mode = session?.emulator?.mouseTracking ?: 0
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestFocus()
                mouseButton = when {
                    event.buttonState and MotionEvent.BUTTON_SECONDARY != 0 -> MouseEncoder.RIGHT
                    event.buttonState and MotionEvent.BUTTON_TERTIARY != 0 -> MouseEncoder.MIDDLE
                    else -> MouseEncoder.LEFT
                }
                mouse(mouseButton, event.x, event.y, true, mods = modsOf(event.metaState))
            }
            MotionEvent.ACTION_MOVE -> if (MouseEncoder.wants(mode, true, true)) moved(mouseButton, event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (mouseButton >= 0) mouse(mouseButton, event.x, event.y, false, mods = modsOf(event.metaState))
                mouseButton = -1
            }
        }
        return true
    }

    private var lastMotion = -1 to -1

    private fun moved(button: Int, event: MotionEvent) {
        val at = cellAt(event.x, event.y)
        if (at == lastMotion) return
        lastMotion = at
        mouse(button, event.x, event.y, true, motion = true, mods = modsOf(event.metaState))
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (session != null && event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) {
            if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
                val v = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                if (v != 0f) scrollLines(if (v > 0) 3 else -3, event.x, event.y)
                return true
            }
            // A pointer moving with no button held; 3 says "no button".
            if (event.actionMasked == MotionEvent.ACTION_HOVER_MOVE && mouseActive &&
                MouseEncoder.wants(session!!.emulator.mouseTracking, true, false)
            ) {
                moved(3, event)
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    // ------------------------------------------------------------------ keys

    fun showKeyboard() {
        requestFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(this, 0)
    }

    private fun jumpToEnd() {
        if (selStart != null) clearSelection()
        if (scrolled != 0) {
            scrolled = 0
            redrawAll = true
        }
        blinkOn = true
        invalidate()
    }

    private fun ended(): Boolean = session?.state == SessionState.EXITED

    /** Sends a special key, with the modifiers of the extra row added to [mods]. */
    fun sendKey(key: TermKey, mods: Int = 0) {
        val s = session ?: return
        if (ended()) {
            if (key == TermKey.ENTER) onCloseRequest(s)
            return
        }
        val all = mods or (modifiers?.held() ?: 0)
        jumpToEnd()
        s.send(KeyEncoder.key(key, all, s.emulator.appCursorKeys, s.emulator.appKeypad))
        modifiers?.used()
    }

    /** Sends typed text; line breaks are the Enter key. */
    fun type(typed: String, mods: Int = 0) {
        val s = session ?: return
        if (typed.isEmpty()) return
        if (typed == "\n") return sendKey(TermKey.ENTER, mods)
        if (ended()) return
        val all = mods or (modifiers?.held() ?: 0)
        jumpToEnd()
        s.send(
            KeyEncoder.text(
                typed.replace("\r\n", "\r").replace('\n', '\r'),
                ctrl = all and Mods.CTRL != 0, alt = all and Mods.ALT != 0,
            )
        )
        modifiers?.used()
    }

    private fun modsOf(meta: Int): Int {
        var m = 0
        if (meta and KeyEvent.META_SHIFT_ON != 0) m = m or Mods.SHIFT
        if (meta and KeyEvent.META_ALT_LEFT_ON != 0) m = m or Mods.ALT
        if (meta and KeyEvent.META_CTRL_ON != 0) m = m or Mods.CTRL
        return m
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (session == null) return super.onKeyDown(keyCode, event)
        // Ctrl+` belongs to the screen: it shows or hides the quick panel.
        if (keyCode == KeyEvent.KEYCODE_GRAVE && event.isCtrlPressed) return false
        val mods = modsOf(event.metaState)
        if (event.isCtrlPressed && event.isShiftPressed) {
            if (keyCode == KeyEvent.KEYCODE_V) {
                paste()
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_C) {
                copy()
                return true
            }
        }
        val special = KEYS[keyCode]
        if (special != null) {
            sendKey(special, mods)
            return true
        }
        if (KeyEvent.isModifierKey(keyCode)) return super.onKeyDown(keyCode, event)
        // The character without Ctrl and the left Alt; the right Alt still picks a keyboard's third symbols.
        val clear = KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_LEFT_ON
        var meta = event.metaState and clear.inv()
        if (event.metaState and KeyEvent.META_ALT_RIGHT_ON == 0) meta = meta and KeyEvent.META_ALT_MASK.inv()
        val c = event.getUnicodeChar(meta)
        if (c == 0 || c and android.view.KeyCharacterMap.COMBINING_ACCENT != 0) return super.onKeyDown(keyCode, event)
        type(String(Character.toChars(c)), mods and Mods.SHIFT.inv())
        return true
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // A "visible password" keyboard sends each letter at once and offers no corrections.
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, true) {
            private fun flush() {
                val e = editable ?: return
                val typed = e.toString()
                e.clear()
                type(typed)
            }

            override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
                super.commitText(text, newCursorPosition)
                flush()
                return true
            }

            override fun finishComposingText(): Boolean {
                super.finishComposingText()
                flush()
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                if (editable.isNullOrEmpty()) {
                    repeat(beforeLength.coerceIn(0, 100)) { sendKey(TermKey.BACKSPACE) }
                    return true
                }
                return super.deleteSurroundingText(beforeLength, afterLength)
            }

            override fun performEditorAction(actionCode: Int): Boolean {
                sendKey(TermKey.ENTER)
                return true
            }
        }
    }

    override fun onFocusChanged(gained: Boolean, direction: Int, previous: Rect?) {
        super.onFocusChanged(gained, direction, previous)
        val s = session
        if (s != null && s.emulator.focusReporting) s.send(KeyEncoder.focus(gained))
        invalidate()
    }

    private companion object {
        val KEYS: Map<Int, TermKey> = buildMap {
            put(KeyEvent.KEYCODE_DPAD_UP, TermKey.UP)
            put(KeyEvent.KEYCODE_DPAD_DOWN, TermKey.DOWN)
            put(KeyEvent.KEYCODE_DPAD_LEFT, TermKey.LEFT)
            put(KeyEvent.KEYCODE_DPAD_RIGHT, TermKey.RIGHT)
            put(KeyEvent.KEYCODE_MOVE_HOME, TermKey.HOME)
            put(KeyEvent.KEYCODE_MOVE_END, TermKey.END)
            put(KeyEvent.KEYCODE_PAGE_UP, TermKey.PAGE_UP)
            put(KeyEvent.KEYCODE_PAGE_DOWN, TermKey.PAGE_DOWN)
            put(KeyEvent.KEYCODE_INSERT, TermKey.INSERT)
            put(KeyEvent.KEYCODE_FORWARD_DEL, TermKey.DELETE)
            put(KeyEvent.KEYCODE_DEL, TermKey.BACKSPACE)
            put(KeyEvent.KEYCODE_TAB, TermKey.TAB)
            put(KeyEvent.KEYCODE_ENTER, TermKey.ENTER)
            put(KeyEvent.KEYCODE_ESCAPE, TermKey.ESCAPE)
            put(KeyEvent.KEYCODE_NUMPAD_ENTER, TermKey.KP_ENTER)
            val f = listOf(
                TermKey.F1, TermKey.F2, TermKey.F3, TermKey.F4, TermKey.F5, TermKey.F6,
                TermKey.F7, TermKey.F8, TermKey.F9, TermKey.F10, TermKey.F11, TermKey.F12,
            )
            f.forEachIndexed { i, k -> put(KeyEvent.KEYCODE_F1 + i, k) }
        }
    }
}
