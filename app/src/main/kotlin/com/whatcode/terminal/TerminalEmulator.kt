package com.whatcode.terminal

import java.io.ByteArrayOutputStream

/** The shape of the cursor a program asked for with DECSCUSR. */
enum class CursorShape { BLOCK, UNDERLINE, BAR }

/**
 * The terminal: it reads the bytes a program prints, keeps the screen (a grid of cells, the scrollback, the alternate
 * screen) and the modes the program switched on, and says what it must send back (answers to questions such as the
 * cursor position). It understands what xterm does: the escape sequences for the cursor, erasing, scrolling, scroll
 * regions, tab stops, 16, 256 and true colours, text styles, the line drawing character set, titles, links, the mouse,
 * bracketed paste and focus events. No Android in here (unit tested); the view only draws what it finds here.
 *
 * Every public method may be called from any thread. A reader that needs several calls to agree (the view drawing a
 * frame) holds [lock] while it reads.
 */
class TerminalEmulator(
    initialCols: Int,
    initialRows: Int,
    scrollbackLimit: Int = 2000,
    reply: (ByteArray) -> Unit = {},
) {
    private val send = reply

    /** Held while the screen is read or changed. */
    val lock = Any()

    var cols: Int = initialCols.coerceIn(1, MAX_SIZE)
        private set
    var rows: Int = initialRows.coerceIn(1, MAX_SIZE)
        private set

    // ------------------------------------------------------------------ what the view and the owner can hook into

    /** The window title a program set (OSC 0 and 2), or "" while it has not set one. */
    var title: String = ""
        private set

    /** The folder the shell said it is in (OSC 7), as the program wrote it, or "". */
    var workingDirectory: String = ""
        private set

    var onTitleChanged: ((String) -> Unit)? = null
    var onBell: (() -> Unit)? = null

    /** The colours of the screen's defaults as 0xRRGGBB, used to answer a program that asks what they are. */
    var defaultForeground: Int = 0xD0D0D0
    var defaultBackground: Int = 0x101010
    var defaultCursorColor: Int = 0xD0D0D0

    /** The first 16 colours as 0xRRGGBB, used to answer OSC 4 questions. */
    var palette16: IntArray = DEFAULT_PALETTE.copyOf()

    /** The size of a character cell in pixels, for the size reports. Zero until the view knows. */
    var cellWidthPx: Int = 0
    var cellHeightPx: Int = 0

    // ------------------------------------------------------------------ the screens

    private var main: Array<Line> = Array(rows) { Line(cols) }
    private var alt: Array<Line>? = null
    private var screen: Array<Line> = main

    /** True while the program uses the alternate screen (full screen programs such as vim). It has no scrollback. */
    var altActive: Boolean = false
        private set

    private val history = ArrayDeque<Line>()

    var scrollbackLimit: Int = scrollbackLimit.coerceAtLeast(0)
        set(v) {
            synchronized(lock) {
                field = v.coerceAtLeast(0)
                trimHistory()
            }
        }

    /** How many lines have gone out of the top of the scrollback for good; a row's stable number is this plus its index. */
    var evictedCount: Long = 0
        private set

    /** How many lines have ever moved from the screen into the scrollback; the view uses it to keep a scrolled view still. */
    var pushedCount: Long = 0
        private set

    /** The lines above the screen that can be scrolled back to. */
    val historySize: Int get() = if (altActive) 0 else history.size

    /** History plus screen. [lineAt] takes an index below this. */
    val totalLines: Int get() = historySize + rows

    // ------------------------------------------------------------------ the cursor and the pen

    var cursorX: Int = 0
        private set
    var cursorY: Int = 0
        private set
    private var pendingWrap = false
    private var penFg = 0
    private var penBg = 0
    private var penAttr = 0
    private var penLink = 0

    var cursorVisible: Boolean = true
        private set

    /** What DECSCUSR asked for: 0 for "what the person chose", then 1 to 6 as in xterm. */
    var cursorStyleCode: Int = 0
        private set

    // modes
    var appCursorKeys = false
        private set
    var appKeypad = false
        private set
    var bracketedPaste = false
        private set
    var focusReporting = false
        private set

    /** 0 for none, else 1000 (clicks), 1002 (clicks and dragging) or 1003 (all movement). */
    var mouseTracking = 0
        private set
    var mouseSgr = false
        private set
    var mouseUtf8 = false
        private set
    var mouseUrxvt = false
        private set

    /** On the alternate screen without mouse reporting, the wheel moves the cursor up and down (xterm's 1007). */
    var alternateScroll = true
        private set
    var reverseVideo = false
        private set
    var originMode = false
        private set
    var autoWrap = true
        private set
    var cursorBlinkMode = false
        private set
    var synchronizedOutput = false
        private set
    private var insertMode = false
    private var newlineMode = false

    private var marginTop = 0
    private var marginBottom = rows - 1
    private var tabStops = BooleanArray(cols).also { setDefaultTabs(it, 0) }

    // character sets
    private var g0Graphics = false
    private var g1Graphics = false
    private var shiftedOut = false
    private var lastPrinted = 0

    private class Saved {
        var x = 0
        var y = 0
        var fg = 0
        var bg = 0
        var attr = 0
        var wrap = false
        var origin = false
        var g0 = false
        var g1 = false
        var shifted = false
    }

    private val savedMain = Saved()
    private val savedAlt = Saved()

    // links
    private val linkUrls = ArrayList<String>()
    private val linkIds = HashMap<String, Int>()

    // dirty rows of the screen, for the view
    private var dirtyFrom = 0
    private var dirtyTo = -1

    // ------------------------------------------------------------------ the parser

    private var state = S_GROUND
    private val params = IntArray(MAX_PARAMS)
    private val subFlags = BooleanArray(MAX_PARAMS)
    private var paramCount = 0
    private var currentParam = 0
    private var sawDigit = false
    private var slotIsSub = false
    private var marker = 0
    private var inter = 0
    private val utf8 = Utf8Decoder()
    private val emitCp: (Int) -> Unit = { handleCodepoint(it) }
    private val stringBuf = ByteArrayOutputStream()
    private var stringOverflow = false

    // ------------------------------------------------------------------ reading the screen

    /** The line at [index] counted from the oldest line of the scrollback; the screen's rows are the last [rows]. */
    fun lineAt(index: Int): Line {
        val h = historySize
        return if (index < h) history[index] else screen[(index - h).coerceIn(0, rows - 1)]
    }

    /** The screen row [y] (0 is the top of the screen). */
    fun screenLine(y: Int): Line = screen[y]

    /** The address a link number stands for (see [Line.linkAt]), or null. */
    fun linkUrl(id: Int): String? = if (id in 1..linkUrls.size) linkUrls[id - 1] else null

    /** The rows that changed since the last call as a range of screen rows, or null if none did. */
    fun takeDirty(): IntRange? = synchronized(lock) {
        if (dirtyTo < dirtyFrom) {
            null
        } else {
            val r = dirtyFrom..dirtyTo
            dirtyFrom = rows
            dirtyTo = -1
            r
        }
    }

    val cursorShape: CursorShape
        get() = when (cursorStyleCode) {
            3, 4 -> CursorShape.UNDERLINE
            5, 6 -> CursorShape.BAR
            else -> CursorShape.BLOCK
        }

    /** Whether the cursor blinks, if the program chose a style; null when the program left it to the person's setting. */
    val cursorBlinks: Boolean?
        get() = when (cursorStyleCode) {
            0 -> if (cursorBlinkMode) true else null
            1, 3, 5 -> true
            else -> false
        }

    /** The text of the screen as the person would copy it, one string per row without trailing blanks. For tests. */
    fun screenText(): List<String> = synchronized(lock) {
        (0 until rows).map { y -> rowText(screen[y], 0, cols - 1).trimEnd() }
    }

    /**
     * The text between two cells, both ends included, rows counted as in [lineAt]. A row that goes on in the next one
     * (the program wrapped it) joins without a line break; other rows lose their trailing blanks.
     */
    fun textBetween(fromRow: Int, fromCol: Int, toRow: Int, toCol: Int): String = synchronized(lock) {
        val sb = StringBuilder()
        val first = fromRow.coerceIn(0, totalLines - 1)
        val last = toRow.coerceIn(0, totalLines - 1)
        for (r in first..last) {
            val line = lineAt(r)
            val a = if (r == first) fromCol.coerceIn(0, line.cols - 1) else 0
            val b = if (r == last) toCol.coerceIn(0, line.cols - 1) else line.cols - 1
            var s = rowText(line, a, b)
            if (r < last) {
                if (!line.wrapped) s = s.trimEnd()
                sb.append(s)
                if (!line.wrapped) sb.append('\n')
            } else {
                // Blanks at the end are padding unless the row's text goes on after the last cell asked for.
                val endsHere = b >= line.cols - 1 || (!line.wrapped && rowText(line, b + 1, line.cols - 1).isBlank())
                sb.append(if (endsHere) s.trimEnd() else s)
            }
        }
        sb.toString()
    }

    private fun rowText(line: Line, from: Int, to: Int): String {
        val sb = StringBuilder()
        var x = from
        while (x <= to && x < line.cols) {
            if (line.attr[x] and Attr.WIDE_TAIL != 0) {
                x++
                continue
            }
            sb.append(line.textAt(x))
            x++
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ input

    fun feed(data: ByteArray, off: Int = 0, len: Int = data.size - off) {
        synchronized(lock) {
            for (i in off until off + len) byte(data[i].toInt() and 0xFF)
        }
    }

    fun feed(text: String) = feed(text.toByteArray(Charsets.UTF_8))

    private fun byte(b: Int) {
        when (state) {
            S_GROUND -> ground(b)
            S_ESC -> escape(b)
            S_ESC_INTER -> escapeInter(b)
            S_CSI -> csiByte(b)
            S_CSI_IGNORE -> csiIgnore(b)
            S_OSC -> oscByte(b)
            S_STRING -> stringByte(b)
        }
    }

    private fun ground(b: Int) {
        if (b in 0x20..0x7E && !utf8.pending) {
            print(b)
            return
        }
        if (b < 0x20 && !utf8.pending) {
            control(b)
            return
        }
        utf8.feed(b, emitCp)
    }

    private fun handleCodepoint(cp: Int) {
        when {
            cp < 0x20 -> control(cp)
            cp in 0x7F..0x9F -> {}
            else -> print(cp)
        }
    }

    private fun control(b: Int) {
        when (b) {
            0x07 -> onBell?.invoke()
            0x08 -> {
                if (cursorX > 0) cursorX--
                pendingWrap = false
            }
            0x09 -> tabForward(1)
            0x0A, 0x0B, 0x0C -> {
                lineFeed()
                if (newlineMode) cursorX = 0
            }
            0x0D -> {
                cursorX = 0
                pendingWrap = false
            }
            0x0E -> shiftedOut = true
            0x0F -> shiftedOut = false
            0x18, 0x1A -> state = S_GROUND
            0x1B -> state = S_ESC
        }
    }

    private fun escape(b: Int) {
        state = S_GROUND
        when (b) {
            '['.code -> startCsi()
            ']'.code -> {
                stringBuf.reset()
                stringOverflow = false
                state = S_OSC
            }
            'P'.code, 'X'.code, '^'.code, '_'.code -> {
                state = S_STRING
            }
            '7'.code -> saveCursor()
            '8'.code -> restoreCursor()
            '='.code -> appKeypad = true
            '>'.code -> appKeypad = false
            'D'.code -> lineFeed()
            'E'.code -> {
                lineFeed()
                cursorX = 0
            }
            'H'.code -> if (cursorX in tabStops.indices) tabStops[cursorX] = true
            'M'.code -> reverseIndex()
            'c'.code -> fullReset()
            'Z'.code -> reply(PRIMARY_DA)
            0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x29, 0x2A, 0x2B, 0x2C, 0x2D, 0x2E, 0x2F -> {
                inter = b
                state = S_ESC_INTER
            }
            0x1B -> state = S_ESC
            0x18, 0x1A -> state = S_GROUND
            else -> if (b < 0x20) control(b)
        }
    }

    private fun escapeInter(b: Int) {
        when {
            b in 0x20..0x2F -> {}
            b in 0x30..0x7E -> {
                state = S_GROUND
                when (inter) {
                    '('.code -> g0Graphics = b == '0'.code
                    ')'.code -> g1Graphics = b == '0'.code
                    '#'.code -> if (b == '8'.code) alignmentTest()
                }
            }
            b == 0x1B -> state = S_ESC
            b == 0x18 || b == 0x1A -> state = S_GROUND
            b < 0x20 -> control(b)
            else -> state = S_GROUND
        }
    }

    private fun startCsi() {
        state = S_CSI
        paramCount = 0
        currentParam = 0
        sawDigit = false
        slotIsSub = false
        marker = 0
        inter = 0
    }

    private fun pushParam() {
        if (paramCount < MAX_PARAMS) {
            params[paramCount] = currentParam
            subFlags[paramCount] = slotIsSub
            paramCount++
        }
        currentParam = 0
        sawDigit = false
    }

    private fun csiByte(b: Int) {
        when {
            b in 0x30..0x39 -> {
                currentParam = minOf(currentParam * 10 + (b - 0x30), 1_000_000)
                sawDigit = true
            }
            b == ';'.code || b == ':'.code -> {
                pushParam()
                slotIsSub = b == ':'.code
            }
            b in 0x3C..0x3F -> if (paramCount == 0 && !sawDigit && marker == 0) marker = b else state = S_CSI_IGNORE
            b in 0x20..0x2F -> inter = if (inter == 0) b else inter
            b in 0x40..0x7E -> {
                if (paramCount > 0 || sawDigit || slotIsSub) pushParam()
                state = S_GROUND
                csiDispatch(b)
            }
            b == 0x1B -> state = S_ESC
            b == 0x18 || b == 0x1A -> state = S_GROUND
            b < 0x20 -> control(b)
            else -> state = S_CSI_IGNORE
        }
    }

    private fun csiIgnore(b: Int) {
        when {
            b in 0x40..0x7E -> state = S_GROUND
            b == 0x1B -> state = S_ESC
            b == 0x18 || b == 0x1A -> state = S_GROUND
            b < 0x20 -> control(b)
        }
    }

    private fun oscByte(b: Int) {
        when (b) {
            0x07 -> {
                state = S_GROUND
                oscDispatch()
            }
            0x1B -> {
                // ESC \ ends it; anything else after the ESC starts a new sequence, either way this one is over.
                state = S_ESC
                oscDispatch()
            }
            0x18, 0x1A -> state = S_GROUND
            else -> {
                if (stringBuf.size() < MAX_STRING) stringBuf.write(b) else stringOverflow = true
            }
        }
    }

    private fun stringByte(b: Int) {
        when (b) {
            0x1B -> state = S_ESC
            0x18, 0x1A -> state = S_GROUND
        }
    }

    // ------------------------------------------------------------------ printing

    private fun print(cp0: Int) {
        var cp = cp0
        val graphics = if (shiftedOut) g1Graphics else g0Graphics
        if (graphics && cp in 0x5F..0x7E) cp = DEC_GRAPHICS[cp - 0x5F]
        val w = CharWidth.of(cp)
        if (w == 0) {
            combine(cp)
            return
        }
        if (pendingWrap) {
            pendingWrap = false
            if (autoWrap) {
                screen[cursorY].wrapped = true
                cursorX = 0
                lineFeed()
            }
        }
        if (w == 2 && cursorX >= cols - 1) {
            if (!autoWrap) return
            val l = screen[cursorY]
            clearWideAt(l, cols - 1)
            l.blank(cols - 1, cols, penBg)
            l.wrapped = true
            cursorX = 0
            lineFeed()
        }
        val line = screen[cursorY]
        if (insertMode) {
            fixWide(line, cursorX, cols)
            line.insertBlank(cursorX, w, penBg)
        }
        clearWideAt(line, cursorX)
        if (w == 2) clearWideAt(line, cursorX + 1)
        val x = cursorX
        line.cp[x] = cp
        line.fg[x] = penFg
        line.bg[x] = penBg
        line.attr[x] = if (w == 2) penAttr or Attr.WIDE else penAttr
        line.combining?.remove(x)
        if (penLink != 0 || line.link != null) line.setLink(x, penLink)
        if (w == 2) {
            line.cp[x + 1] = 0
            line.fg[x + 1] = penFg
            line.bg[x + 1] = penBg
            line.attr[x + 1] = penAttr or Attr.WIDE_TAIL
            line.combining?.remove(x + 1)
            if (penLink != 0 || line.link != null) line.setLink(x + 1, penLink)
        }
        markDirty(cursorY)
        lastPrinted = cp
        cursorX += w
        if (cursorX >= cols) {
            cursorX = cols - 1
            pendingWrap = true
        }
    }

    private fun combine(cp: Int) {
        var x = if (pendingWrap) cursorX else cursorX - 1
        if (x < 0) return
        val line = screen[cursorY]
        if (line.attr[x] and Attr.WIDE_TAIL != 0 && x > 0) x--
        if (line.cp[x] == 0) return
        line.addCombining(x, cp)
        markDirty(cursorY)
    }

    /** If the cell at [x] is half of a wide character, blanks the other half too. */
    private fun clearWideAt(line: Line, x: Int) {
        if (x < 0 || x >= line.cols) return
        val a = line.attr[x]
        if (a and Attr.WIDE_TAIL != 0 && x > 0) {
            line.cp[x - 1] = 0
            line.attr[x - 1] = line.attr[x - 1] and Attr.WIDE.inv()
            line.combining?.remove(x - 1)
        }
        if (a and Attr.WIDE != 0 && x + 1 < line.cols) {
            line.cp[x + 1] = 0
            line.attr[x + 1] = line.attr[x + 1] and Attr.WIDE_TAIL.inv()
        }
    }

    /** Before the cells from [from] until [to] are erased or shifted: a wide character cut at either edge is blanked whole. */
    private fun fixWide(line: Line, from: Int, to: Int) {
        if (from in 1 until line.cols && line.attr[from] and Attr.WIDE_TAIL != 0) {
            line.cp[from - 1] = 0
            line.attr[from - 1] = line.attr[from - 1] and Attr.WIDE.inv()
        }
        val last = minOf(to, line.cols) - 1
        if (last in 0 until line.cols - 1 && line.attr[last] and Attr.WIDE != 0) {
            line.cp[last + 1] = 0
            line.attr[last + 1] = line.attr[last + 1] and Attr.WIDE_TAIL.inv()
        }
    }

    // ------------------------------------------------------------------ moving and scrolling

    private fun markDirty(y: Int) {
        if (dirtyTo < dirtyFrom) {
            dirtyFrom = y
            dirtyTo = y
        } else {
            if (y < dirtyFrom) dirtyFrom = y
            if (y > dirtyTo) dirtyTo = y
        }
    }

    private fun markDirty(from: Int, to: Int) {
        markDirty(from)
        markDirty(to)
    }

    private fun lineFeed() {
        pendingWrap = false
        if (cursorY == marginBottom) {
            scrollUp(marginTop, marginBottom, 1)
        } else if (cursorY < rows - 1) {
            cursorY++
        }
    }

    private fun reverseIndex() {
        pendingWrap = false
        if (cursorY == marginTop) {
            scrollDown(marginTop, marginBottom, 1)
        } else if (cursorY > 0) {
            cursorY--
        }
    }

    /** Moves the rows from [top] to [bottom] up by [n]; blank rows come in at the bottom. */
    private fun scrollUp(top: Int, bottom: Int, n: Int, toHistory: Boolean = true) {
        val count = minOf(n, bottom - top + 1)
        if (count <= 0) return
        val keep = toHistory && !altActive && top == 0 && bottom == rows - 1 && scrollbackLimit > 0
        repeat(count) {
            val removed = screen[top]
            val fresh: Line
            if (keep) {
                history.addLast(removed)
                pushedCount++
                fresh = if (history.size > scrollbackLimit) recycle(history.removeFirst().also { evictedCount++ }) else Line(cols)
                if (fresh.cols == cols && fresh !== removed) fresh.blank(0, cols, penBg)
            } else {
                removed.blank(0, cols, penBg)
                removed.wrapped = false
                fresh = removed
            }
            fresh.wrapped = false
            System.arraycopy(screen, top + 1, screen, top, bottom - top)
            screen[bottom] = fresh
        }
        if (keep) trimHistory()
        markDirty(top, bottom)
    }

    private fun recycle(line: Line): Line = if (line.cols == cols) {
        line.link = null
        line.combining = null
        line
    } else {
        Line(cols)
    }

    private fun scrollDown(top: Int, bottom: Int, n: Int) {
        val count = minOf(n, bottom - top + 1)
        if (count <= 0) return
        repeat(count) {
            val removed = screen[bottom]
            removed.blank(0, cols, penBg)
            removed.wrapped = false
            System.arraycopy(screen, top, screen, top + 1, bottom - top)
            screen[top] = removed
        }
        markDirty(top, bottom)
    }

    private fun trimHistory() {
        while (history.size > scrollbackLimit) {
            history.removeFirst()
            evictedCount++
        }
    }

    private fun tabForward(n: Int) {
        pendingWrap = false
        repeat(n) {
            var x = cursorX + 1
            while (x < cols - 1 && !tabStops[x]) x++
            cursorX = minOf(x, cols - 1)
        }
    }

    private fun tabBackward(n: Int) {
        pendingWrap = false
        repeat(n) {
            var x = cursorX - 1
            while (x > 0 && !tabStops[x]) x--
            cursorX = maxOf(x, 0)
        }
    }

    private fun moveTo(row: Int, col: Int) {
        // [row] and [col] count from 0 and, with the origin mode on, from the scroll region's top.
        val top = if (originMode) marginTop else 0
        val bottom = if (originMode) marginBottom else rows - 1
        cursorY = (row + top).coerceIn(top, bottom)
        cursorX = col.coerceIn(0, cols - 1)
        pendingWrap = false
    }

    // ------------------------------------------------------------------ erasing and editing

    private fun eraseCells(y: Int, from: Int, to: Int) {
        val line = screen[y]
        val a = from.coerceIn(0, cols)
        val b = to.coerceIn(0, cols)
        if (a >= b) return
        fixWide(line, a, b)
        line.blank(a, b, penBg)
        if (b >= cols) line.wrapped = false
        markDirty(y)
    }

    private fun eraseInDisplay(mode: Int) {
        when (mode) {
            0 -> {
                eraseCells(cursorY, cursorX, cols)
                for (y in cursorY + 1 until rows) eraseCells(y, 0, cols)
            }
            1 -> {
                for (y in 0 until cursorY) eraseCells(y, 0, cols)
                eraseCells(cursorY, 0, cursorX + 1)
            }
            2 -> for (y in 0 until rows) eraseCells(y, 0, cols)
            3 -> {
                evictedCount += history.size
                history.clear()
            }
        }
    }

    private fun eraseInLine(mode: Int) {
        when (mode) {
            0 -> eraseCells(cursorY, cursorX, cols)
            1 -> eraseCells(cursorY, 0, cursorX + 1)
            2 -> eraseCells(cursorY, 0, cols)
        }
    }

    private fun insertLines(n: Int) {
        if (cursorY < marginTop || cursorY > marginBottom) return
        scrollDown(cursorY, marginBottom, n)
        cursorX = 0
        pendingWrap = false
    }

    private fun deleteLines(n: Int) {
        if (cursorY < marginTop || cursorY > marginBottom) return
        scrollUp(cursorY, marginBottom, n, toHistory = false)
        cursorX = 0
        pendingWrap = false
    }

    private fun insertChars(n: Int) {
        val line = screen[cursorY]
        fixWide(line, cursorX, cols)
        line.insertBlank(cursorX, n, penBg)
        pendingWrap = false
        markDirty(cursorY)
    }

    private fun deleteChars(n: Int) {
        val line = screen[cursorY]
        fixWide(line, cursorX, minOf(cursorX + n, cols))
        line.deleteChars(cursorX, n, penBg)
        pendingWrap = false
        markDirty(cursorY)
    }

    private fun alignmentTest() {
        for (y in 0 until rows) {
            val line = screen[y]
            for (x in 0 until cols) {
                line.cp[x] = 'E'.code
                line.fg[x] = 0
                line.bg[x] = 0
                line.attr[x] = 0
            }
            line.wrapped = false
        }
        markDirty(0, rows - 1)
        marginTop = 0
        marginBottom = rows - 1
        moveTo(0, 0)
    }

    // ------------------------------------------------------------------ saving the cursor, the screens

    private fun saveCursor() {
        val s = if (altActive) savedAlt else savedMain
        s.x = cursorX
        s.y = cursorY
        s.fg = penFg
        s.bg = penBg
        s.attr = penAttr
        s.wrap = pendingWrap
        s.origin = originMode
        s.g0 = g0Graphics
        s.g1 = g1Graphics
        s.shifted = shiftedOut
    }

    private fun restoreCursor() {
        val s = if (altActive) savedAlt else savedMain
        cursorX = s.x.coerceIn(0, cols - 1)
        cursorY = s.y.coerceIn(0, rows - 1)
        penFg = s.fg
        penBg = s.bg
        penAttr = s.attr
        pendingWrap = s.wrap
        originMode = s.origin
        g0Graphics = s.g0
        g1Graphics = s.g1
        shiftedOut = s.shifted
    }

    private fun enterAlt(clear: Boolean) {
        if (altActive) return
        altActive = true
        val a = alt ?: Array(rows) { Line(cols) }.also { alt = it }
        screen = a
        if (clear) for (l in a) {
            l.blank(0, cols, 0)
            l.wrapped = false
        }
        marginTop = 0
        marginBottom = rows - 1
        markDirty(0, rows - 1)
    }

    private fun leaveAlt() {
        if (!altActive) return
        altActive = false
        screen = main
        marginTop = 0
        marginBottom = rows - 1
        markDirty(0, rows - 1)
    }

    // ------------------------------------------------------------------ the sequences that start with CSI

    private fun raw(i: Int): Int = if (i < paramCount) params[i] else 0

    private fun arg(i: Int, default: Int = 1): Int = raw(i).let { if (it == 0) default else it }

    private fun csiDispatch(f: Int) {
        if (marker == '?'.code) {
            when (f) {
                'h'.code -> for (i in 0 until maxOf(paramCount, 1)) setDecMode(raw(i), true)
                'l'.code -> for (i in 0 until maxOf(paramCount, 1)) setDecMode(raw(i), false)
                'n'.code -> when (raw(0)) {
                    6 -> reply("\u001B[?${reportRow()};${cursorX + 1}R")
                    15 -> reply("\u001B[?13n")
                    25 -> reply("\u001B[?20n")
                    26 -> reply("\u001B[?27;1;0;0n")
                }
                'p'.code -> if (inter == '$'.code) reply("\u001B[?${raw(0)};${decModeState(raw(0))}\$y")
                'J'.code -> eraseInDisplay(raw(0))
                'K'.code -> eraseInLine(raw(0))
            }
            return
        }
        if (marker == '>'.code) {
            when (f) {
                'c'.code -> reply(SECONDARY_DA)
                'q'.code -> reply("\u001BP>|WhatCode 1\u001B\\")
            }
            return
        }
        if (marker != 0) return
        if (inter == '$'.code) {
            if (f == 'p'.code) reply("\u001B[${raw(0)};${ansiModeState(raw(0))}\$y")
            return
        }
        if (inter == ' '.code) {
            if (f == 'q'.code) {
                val v = raw(0)
                if (v in 0..6) cursorStyleCode = v
            }
            return
        }
        if (inter == '!'.code) {
            if (f == 'p'.code) softReset()
            return
        }
        if (inter != 0) return
        when (f) {
            '@'.code -> insertChars(arg(0))
            'A'.code -> {
                val top = if (cursorY >= marginTop) marginTop else 0
                cursorY = maxOf(cursorY - arg(0), top)
                pendingWrap = false
            }
            'B'.code, 'e'.code -> {
                val bottom = if (cursorY <= marginBottom) marginBottom else rows - 1
                cursorY = minOf(cursorY + arg(0), bottom)
                pendingWrap = false
            }
            'C'.code, 'a'.code -> {
                cursorX = minOf(cursorX + arg(0), cols - 1)
                pendingWrap = false
            }
            'D'.code -> {
                cursorX = maxOf(cursorX - arg(0), 0)
                pendingWrap = false
            }
            'E'.code -> {
                val bottom = if (cursorY <= marginBottom) marginBottom else rows - 1
                cursorY = minOf(cursorY + arg(0), bottom)
                cursorX = 0
                pendingWrap = false
            }
            'F'.code -> {
                val top = if (cursorY >= marginTop) marginTop else 0
                cursorY = maxOf(cursorY - arg(0), top)
                cursorX = 0
                pendingWrap = false
            }
            'G'.code, '`'.code -> {
                cursorX = (arg(0) - 1).coerceIn(0, cols - 1)
                pendingWrap = false
            }
            'H'.code, 'f'.code -> moveTo(arg(0) - 1, arg(1) - 1)
            'I'.code -> tabForward(arg(0))
            'J'.code -> eraseInDisplay(raw(0))
            'K'.code -> eraseInLine(raw(0))
            'L'.code -> insertLines(arg(0))
            'M'.code -> deleteLines(arg(0))
            'P'.code -> deleteChars(arg(0))
            'S'.code -> scrollUp(marginTop, marginBottom, arg(0))
            'T'.code -> if (paramCount <= 1) scrollDown(marginTop, marginBottom, arg(0))
            'X'.code -> {
                val n = arg(0)
                eraseCells(cursorY, cursorX, minOf(cursorX + n, cols))
            }
            'Z'.code -> tabBackward(arg(0))
            'b'.code -> {
                val c = lastPrinted
                if (c != 0) repeat(minOf(arg(0), 65535)) { print(c) }
            }
            'c'.code -> if (raw(0) == 0) reply(PRIMARY_DA)
            'd'.code -> {
                val top = if (originMode) marginTop else 0
                val bottom = if (originMode) marginBottom else rows - 1
                cursorY = (arg(0) - 1 + top).coerceIn(top, bottom)
                pendingWrap = false
            }
            'g'.code -> when (raw(0)) {
                0 -> if (cursorX in tabStops.indices) tabStops[cursorX] = false
                3 -> tabStops.fill(false)
            }
            'h'.code -> for (i in 0 until maxOf(paramCount, 1)) setAnsiMode(raw(i), true)
            'l'.code -> for (i in 0 until maxOf(paramCount, 1)) setAnsiMode(raw(i), false)
            'm'.code -> sgr()
            'n'.code -> when (raw(0)) {
                5 -> reply("\u001B[0n")
                6 -> reply("\u001B[${reportRow()};${cursorX + 1}R")
            }
            'r'.code -> {
                val top = arg(0) - 1
                val bottom = if (raw(1) == 0) rows - 1 else minOf(raw(1) - 1, rows - 1)
                if (top < bottom) {
                    marginTop = top
                    marginBottom = bottom
                    moveTo(0, 0)
                }
            }
            's'.code -> if (paramCount == 0) saveCursor()
            'u'.code -> if (paramCount == 0) restoreCursor()
            't'.code -> windowOps()
        }
    }

    private fun reportRow(): Int = if (originMode) cursorY - marginTop + 1 else cursorY + 1

    private fun windowOps() {
        when (raw(0)) {
            14 -> if (cellWidthPx > 0) reply("\u001B[4;${cellHeightPx * rows};${cellWidthPx * cols}t")
            16 -> if (cellWidthPx > 0) reply("\u001B[6;$cellHeightPx;${cellWidthPx}t")
            18 -> reply("\u001B[8;$rows;${cols}t")
            19 -> reply("\u001B[9;$rows;${cols}t")
        }
    }

    private fun setAnsiMode(mode: Int, on: Boolean) {
        when (mode) {
            4 -> insertMode = on
            20 -> newlineMode = on
        }
    }

    private fun ansiModeState(mode: Int): Int = when (mode) {
        4 -> if (insertMode) 1 else 2
        20 -> if (newlineMode) 1 else 2
        12 -> 4
        else -> 0
    }

    private fun setDecMode(mode: Int, on: Boolean) {
        when (mode) {
            1 -> appCursorKeys = on
            5 -> {
                reverseVideo = on
                markDirty(0, rows - 1)
            }
            6 -> {
                originMode = on
                moveTo(0, 0)
            }
            7 -> autoWrap = on
            12 -> cursorBlinkMode = on
            25 -> cursorVisible = on
            47 -> if (on) enterAlt(false) else leaveAlt()
            1047 -> if (on) enterAlt(true) else {
                if (altActive) alt?.forEach { it.blank(0, cols, 0) }
                leaveAlt()
            }
            1048 -> if (on) saveCursor() else restoreCursor()
            1049 -> if (on) {
                saveCursor()
                enterAlt(true)
            } else {
                leaveAlt()
                restoreCursor()
            }
            9, 1000, 1002, 1003 -> {
                val v = if (mode == 9) 1000 else mode
                if (on) mouseTracking = v else if (mouseTracking == v) mouseTracking = 0
            }
            1004 -> focusReporting = on
            1005 -> mouseUtf8 = on
            1006 -> mouseSgr = on
            1007 -> alternateScroll = on
            1015 -> mouseUrxvt = on
            2004 -> bracketedPaste = on
            2026 -> synchronizedOutput = on
        }
    }

    private fun decModeState(mode: Int): Int {
        fun b(v: Boolean) = if (v) 1 else 2
        return when (mode) {
            1 -> b(appCursorKeys)
            5 -> b(reverseVideo)
            6 -> b(originMode)
            7 -> b(autoWrap)
            12 -> b(cursorBlinkMode)
            25 -> b(cursorVisible)
            47, 1047, 1049 -> b(altActive)
            1000 -> b(mouseTracking == 1000)
            1002 -> b(mouseTracking == 1002)
            1003 -> b(mouseTracking == 1003)
            1004 -> b(focusReporting)
            1005 -> b(mouseUtf8)
            1006 -> b(mouseSgr)
            1007 -> b(alternateScroll)
            1015 -> b(mouseUrxvt)
            2004 -> b(bracketedPaste)
            2026 -> b(synchronizedOutput)
            else -> 0
        }
    }

    // ------------------------------------------------------------------ colours and styles

    private fun sgr() {
        if (paramCount == 0) {
            resetPen()
            return
        }
        var i = 0
        while (i < paramCount) {
            val p = params[i]
            when (p) {
                0 -> resetPen()
                1 -> penAttr = penAttr or Attr.BOLD
                2 -> penAttr = penAttr or Attr.DIM
                3 -> penAttr = penAttr or Attr.ITALIC
                4 -> {
                    var style = 1
                    if (i + 1 < paramCount && subFlags[i + 1]) {
                        style = params[i + 1]
                        i++
                    }
                    penAttr = penAttr and Attr.ANY_UNDERLINE.inv()
                    penAttr = penAttr or when (style) {
                        0 -> 0
                        2 -> Attr.DOUBLE_UNDERLINE
                        3 -> Attr.CURLY_UNDERLINE
                        4 -> Attr.DOTTED_UNDERLINE
                        5 -> Attr.DASHED_UNDERLINE
                        else -> Attr.UNDERLINE
                    }
                }
                5, 6 -> penAttr = penAttr or Attr.BLINK
                7 -> penAttr = penAttr or Attr.INVERSE
                8 -> penAttr = penAttr or Attr.HIDDEN
                9 -> penAttr = penAttr or Attr.STRIKE
                21 -> {
                    penAttr = penAttr and Attr.ANY_UNDERLINE.inv()
                    penAttr = penAttr or Attr.DOUBLE_UNDERLINE
                }
                22 -> penAttr = penAttr and (Attr.BOLD or Attr.DIM).inv()
                23 -> penAttr = penAttr and Attr.ITALIC.inv()
                24 -> penAttr = penAttr and Attr.ANY_UNDERLINE.inv()
                25 -> penAttr = penAttr and Attr.BLINK.inv()
                27 -> penAttr = penAttr and Attr.INVERSE.inv()
                28 -> penAttr = penAttr and Attr.HIDDEN.inv()
                29 -> penAttr = penAttr and Attr.STRIKE.inv()
                in 30..37 -> penFg = TermColor.indexed(p - 30)
                38, 48, 58 -> {
                    val (color, used) = extendedColor(i)
                    if (color != null) {
                        if (p == 38) penFg = color else if (p == 48) penBg = color
                    }
                    i += used
                }
                39 -> penFg = 0
                in 40..47 -> penBg = TermColor.indexed(p - 40)
                49 -> penBg = 0
                in 90..97 -> penFg = TermColor.indexed(p - 90 + 8)
                in 100..107 -> penBg = TermColor.indexed(p - 100 + 8)
            }
            i++
        }
    }

    /** Reads the colour that follows the 38, 48 or 58 at [i], in the `;` or the `:` form. Gives it and how many more parameters it used. */
    private fun extendedColor(i: Int): Pair<Int?, Int> {
        if (i + 1 < paramCount && subFlags[i + 1]) {
            var j = i + 1
            val list = ArrayList<Int>()
            while (j < paramCount && subFlags[j]) {
                list.add(params[j])
                j++
            }
            val used = j - i - 1
            val color = when (list.firstOrNull()) {
                5 -> if (list.size >= 2) TermColor.indexed(list[1].coerceIn(0, 255)) else null
                2 -> when {
                    list.size >= 5 -> TermColor.rgb(list[2].coerceIn(0, 255), list[3].coerceIn(0, 255), list[4].coerceIn(0, 255))
                    list.size == 4 -> TermColor.rgb(list[1].coerceIn(0, 255), list[2].coerceIn(0, 255), list[3].coerceIn(0, 255))
                    else -> null
                }
                else -> null
            }
            return color to used
        }
        if (i + 1 >= paramCount) return null to 0
        return when (params[i + 1]) {
            5 -> if (i + 2 < paramCount) TermColor.indexed(params[i + 2].coerceIn(0, 255)) to 2 else null to (paramCount - i - 1)
            2 -> if (i + 4 < paramCount) {
                TermColor.rgb(params[i + 2].coerceIn(0, 255), params[i + 3].coerceIn(0, 255), params[i + 4].coerceIn(0, 255)) to 4
            } else {
                null to (paramCount - i - 1)
            }
            else -> null to 0
        }
    }

    private fun resetPen() {
        penFg = 0
        penBg = 0
        penAttr = 0
    }

    // ------------------------------------------------------------------ the sequences that start with OSC

    private fun oscDispatch() {
        if (stringOverflow) return
        val bytes = stringBuf.toByteArray()
        val semi = bytes.indexOf(';'.code.toByte())
        val code: Int
        val text: String
        if (semi < 0) {
            code = String(bytes, Charsets.ISO_8859_1).toIntOrNull() ?: return
            text = ""
        } else {
            code = String(bytes, 0, semi, Charsets.ISO_8859_1).toIntOrNull() ?: return
            text = String(bytes, semi + 1, bytes.size - semi - 1, Charsets.UTF_8)
        }
        when (code) {
            0, 2 -> {
                title = text.take(MAX_TITLE)
                onTitleChanged?.invoke(title)
            }
            4 -> colorQuery4(text)
            7 -> workingDirectory = text
            8 -> {
                val cut = text.indexOf(';')
                if (cut >= 0) {
                    val uri = text.substring(cut + 1)
                    penLink = if (uri.isEmpty()) 0 else linkId(uri)
                }
            }
            10 -> if (text == "?") reply("\u001B]10;${rgbText(defaultForeground)}\u001B\\")
            11 -> if (text == "?") reply("\u001B]11;${rgbText(defaultBackground)}\u001B\\")
            12 -> if (text == "?") reply("\u001B]12;${rgbText(defaultCursorColor)}\u001B\\")
        }
    }

    private fun colorQuery4(text: String) {
        val parts = text.split(';')
        var i = 0
        while (i + 1 < parts.size) {
            val n = parts[i].toIntOrNull()
            if (n != null && n in 0..255 && parts[i + 1] == "?") {
                val rgb = if (n < 16) palette16[n] else TermColor.cubeColor(n)
                reply("\u001B]4;$n;${rgbText(rgb)}\u001B\\")
            }
            i += 2
        }
    }

    private fun rgbText(rgb: Int): String {
        fun h(v: Int) = String.format("%02x%02x", v, v)
        return "rgb:${h((rgb shr 16) and 0xFF)}/${h((rgb shr 8) and 0xFF)}/${h(rgb and 0xFF)}"
    }

    private fun linkId(uri: String): Int {
        linkIds[uri]?.let { return it }
        if (linkUrls.size >= MAX_LINKS) return 0
        linkUrls.add(uri)
        val id = linkUrls.size
        linkIds[uri] = id
        return id
    }

    // ------------------------------------------------------------------ answers, reset, resize

    private fun reply(text: String) = send(text.toByteArray(Charsets.UTF_8))

    private fun reply(bytes: ByteArray) = send(bytes)

    private fun softReset() {
        resetPen()
        penLink = 0
        insertMode = false
        originMode = false
        autoWrap = true
        cursorVisible = true
        appCursorKeys = false
        appKeypad = false
        marginTop = 0
        marginBottom = rows - 1
        g0Graphics = false
        g1Graphics = false
        shiftedOut = false
        cursorStyleCode = 0
    }

    private fun fullReset() {
        softReset()
        leaveAlt()
        for (l in main) {
            l.blank(0, cols, 0)
            l.wrapped = false
        }
        cursorX = 0
        cursorY = 0
        pendingWrap = false
        newlineMode = false
        bracketedPaste = false
        focusReporting = false
        mouseTracking = 0
        mouseSgr = false
        mouseUtf8 = false
        mouseUrxvt = false
        alternateScroll = true
        reverseVideo = false
        cursorBlinkMode = false
        synchronizedOutput = false
        setDefaultTabs(tabStops, 0)
        title = ""
        markDirty(0, rows - 1)
    }

    /** Back to how a new terminal starts, with the scrollback kept. */
    fun reset() = synchronized(lock) { fullReset() }

    /**
     * Gives the screen a new size. The text is not reflowed: rows are cut or padded, and when the screen gets
     * shorter the top rows go into the scrollback (when it grows, rows come back out of it).
     */
    fun resize(newCols: Int, newRows: Int) = synchronized(lock) {
        val c = newCols.coerceIn(1, MAX_SIZE)
        val r = newRows.coerceIn(1, MAX_SIZE)
        if (c == cols && r == rows) return@synchronized
        resizeMain(c, r)
        alt?.let { a -> alt = resizeAlt(a, c, r) }
        screen = if (altActive) alt!! else main
        val old = cols
        cols = c
        rows = r
        if (c > old) {
            tabStops = tabStops.copyOf(c)
            setDefaultTabs(tabStops, old)
        } else if (c < old) {
            tabStops = tabStops.copyOf(c)
        }
        marginTop = 0
        marginBottom = rows - 1
        cursorX = cursorX.coerceIn(0, cols - 1)
        cursorY = cursorY.coerceIn(0, rows - 1)
        pendingWrap = false
        for (s in arrayOf(savedMain, savedAlt)) {
            s.x = s.x.coerceIn(0, cols - 1)
            s.y = s.y.coerceIn(0, rows - 1)
        }
        markDirty(0, rows - 1)
    }

    private fun fit(line: Line, c: Int): Line {
        if (line.cols == c) return line
        val n = Line(c)
        val m = minOf(line.cols, c)
        System.arraycopy(line.cp, 0, n.cp, 0, m)
        System.arraycopy(line.fg, 0, n.fg, 0, m)
        System.arraycopy(line.bg, 0, n.bg, 0, m)
        System.arraycopy(line.attr, 0, n.attr, 0, m)
        line.link?.let { l -> for (x in 0 until m) if (l[x] != 0) n.setLink(x, l[x]) }
        line.combining?.let { map -> for ((k, v) in map) if (k < m) (n.combining ?: HashMap<Int, String>().also { n.combining = it })[k] = v }
        n.wrapped = line.wrapped
        // a wide character cut in two at the new edge
        if (m > 0 && n.attr[m - 1] and Attr.WIDE != 0 && c < line.cols) {
            n.cp[m - 1] = 0
            n.attr[m - 1] = n.attr[m - 1] and Attr.WIDE.inv()
        }
        return n
    }

    private fun resizeAlt(a: Array<Line>, c: Int, r: Int): Array<Line> =
        Array(r) { y -> if (y < a.size) fit(a[y], c) else Line(c) }

    private fun resizeMain(c: Int, r: Int) {
        val lines = ArrayList<Line>(main.toList())
        // The main screen's cursor is kept aside while the alternate screen is showing.
        var cy = if (altActive) savedMain.y else cursorY
        if (r < lines.size) {
            // Rows below the cursor that hold nothing are dropped first; then the top rows go to the scrollback.
            var drop = lines.size - r
            while (drop > 0 && lines.size - 1 > cy && lines.last().isBlank()) {
                lines.removeAt(lines.size - 1)
                drop--
            }
            repeat(drop) {
                val top = lines.removeAt(0)
                if (scrollbackLimit > 0) {
                    history.addLast(top)
                    pushedCount++
                }
                cy = maxOf(cy - 1, 0)
            }
            trimHistory()
        } else if (r > lines.size) {
            var add = r - lines.size
            // Rows come back out of the scrollback, and the cursor goes down with them.
            while (add > 0 && history.isNotEmpty()) {
                lines.add(0, history.removeLast())
                cy++
                add--
            }
            while (add > 0) {
                lines.add(Line(c))
                add--
            }
        }
        if (altActive) savedMain.y = cy else cursorY = cy
        main = Array(lines.size) { fit(lines[it], c) }
        if (!altActive) screen = main
    }

    companion object {
        const val S_GROUND = 0
        const val S_ESC = 1
        const val S_ESC_INTER = 2
        const val S_CSI = 3
        const val S_CSI_IGNORE = 4
        const val S_OSC = 5
        const val S_STRING = 6

        const val MAX_PARAMS = 32
        const val MAX_STRING = 8192
        const val MAX_TITLE = 512
        const val MAX_LINKS = 8192
        const val MAX_SIZE = 1000

        val PRIMARY_DA = "\u001B[?64;1;2;6;9;15;18;21;22c".toByteArray()
        val SECONDARY_DA = "\u001B[>41;320;0c".toByteArray()

        /** The characters of the line drawing set for the codes 0x5F to 0x7E. */
        val DEC_GRAPHICS = intArrayOf(
            0x20, 0x25C6, 0x2592, 0x2409, 0x240C, 0x240D, 0x240A, 0xB0, 0xB1, 0x2424, 0x240B, 0x2518, 0x2510, 0x250C,
            0x2514, 0x253C, 0x23BA, 0x23BB, 0x2500, 0x23BC, 0x23BD, 0x251C, 0x2524, 0x2534, 0x252C, 0x2502, 0x2264,
            0x2265, 0x3C0, 0x2260, 0xA3, 0xB7,
        )

        val DEFAULT_PALETTE = intArrayOf(
            0x000000, 0xCD0000, 0x00CD00, 0xCDCD00, 0x0000EE, 0xCD00CD, 0x00CDCD, 0xE5E5E5,
            0x7F7F7F, 0xFF0000, 0x00FF00, 0xFFFF00, 0x5C5CFF, 0xFF00FF, 0x00FFFF, 0xFFFFFF,
        )

        fun setDefaultTabs(stops: BooleanArray, from: Int) {
            for (x in from until stops.size) stops[x] = x % 8 == 0 && x > 0
        }
    }
}
