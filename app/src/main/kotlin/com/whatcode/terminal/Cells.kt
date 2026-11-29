package com.whatcode.terminal

/**
 * A colour as the emulator stores it: 0 is "the default", `1 shl 24 or index` is one of the 256 palette colours,
 * `2 shl 24 or 0xRRGGBB` is a true colour. The view decides what the default and the 16 first palette colours look like.
 */
object TermColor {
    const val DEFAULT = 0
    const val TAG_INDEXED = 1
    const val TAG_RGB = 2

    fun indexed(i: Int): Int = (TAG_INDEXED shl 24) or (i and 0xFF)
    fun rgb(r: Int, g: Int, b: Int): Int = (TAG_RGB shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    fun tag(c: Int): Int = c ushr 24
    fun index(c: Int): Int = c and 0xFF
    fun rgbValue(c: Int): Int = c and 0xFFFFFF

    /** The 256-colour palette beyond the first 16: the 6x6x6 cube, then 24 greys, as 0xRRGGBB. */
    fun cubeColor(i: Int): Int {
        require(i in 16..255)
        if (i >= 232) {
            val v = 8 + (i - 232) * 10
            return (v shl 16) or (v shl 8) or v
        }
        val n = i - 16
        fun level(x: Int) = if (x == 0) 0 else 55 + x * 40
        return (level(n / 36) shl 16) or (level((n / 6) % 6) shl 8) or level(n % 6)
    }
}

/** The flags a cell can carry. */
object Attr {
    const val BOLD = 1
    const val DIM = 2
    const val ITALIC = 4
    const val UNDERLINE = 8
    const val STRIKE = 16
    const val BLINK = 32
    const val INVERSE = 64
    const val HIDDEN = 128

    /** The left half of a double-width character. The cell after it has [WIDE_TAIL] and holds nothing. */
    const val WIDE = 256
    const val WIDE_TAIL = 512
    const val DOUBLE_UNDERLINE = 1024
    const val CURLY_UNDERLINE = 2048
    const val DOTTED_UNDERLINE = 4096
    const val DASHED_UNDERLINE = 8192

    const val ANY_UNDERLINE = UNDERLINE or DOUBLE_UNDERLINE or CURLY_UNDERLINE or DOTTED_UNDERLINE or DASHED_UNDERLINE

    /** What is kept when a cell is erased: nothing (the background colour is kept in its own field). */
    const val ERASED = 0
}

/** One row of cells. Rows kept in the scrollback keep the width they had when they were written. */
class Line(val cols: Int) {
    val cp = IntArray(cols)
    val fg = IntArray(cols)
    val bg = IntArray(cols)
    val attr = IntArray(cols)

    /** Link numbers (see [TerminalEmulator.linkAt]), made only when a cell of the row has a link. */
    var link: IntArray? = null

    /** Combining marks that follow the base character of a cell, by column. */
    var combining: HashMap<Int, String>? = null

    /** True when the text goes on in the next row (the row was filled and the cursor wrapped). */
    var wrapped = false

    fun blank(from: Int, to: Int, background: Int) {
        val end = minOf(to, cols)
        for (x in maxOf(from, 0) until end) {
            cp[x] = 0
            fg[x] = 0
            bg[x] = background
            attr[x] = Attr.ERASED
        }
        link?.let { l -> for (x in maxOf(from, 0) until end) l[x] = 0 }
        combining?.let { m -> if (m.isNotEmpty()) m.keys.removeAll { it in from until end } }
    }

    /** Moves the cells from [x] on to the right by [n] and leaves [n] blank ones at [x]; what falls off the end is lost. */
    fun insertBlank(x: Int, n: Int, background: Int) {
        val count = minOf(n, cols - x)
        if (count <= 0) return
        val move = cols - x - count
        if (move > 0) {
            System.arraycopy(cp, x, cp, x + count, move)
            System.arraycopy(fg, x, fg, x + count, move)
            System.arraycopy(bg, x, bg, x + count, move)
            System.arraycopy(attr, x, attr, x + count, move)
            link?.let { System.arraycopy(it, x, it, x + count, move) }
        }
        combining?.let { m ->
            if (m.isNotEmpty()) {
                val moved = HashMap<Int, String>()
                for ((k, v) in m) if (k < x) moved[k] = v else if (k + count < cols) moved[k + count] = v
                m.clear()
                m.putAll(moved)
            }
        }
        blank(x, x + count, background)
    }

    /** Removes [n] cells at [x], pulling the rest of the row to the left and leaving blank cells at the right end. */
    fun deleteChars(x: Int, n: Int, background: Int) {
        val count = minOf(n, cols - x)
        if (count <= 0) return
        val move = cols - x - count
        if (move > 0) {
            System.arraycopy(cp, x + count, cp, x, move)
            System.arraycopy(fg, x + count, fg, x, move)
            System.arraycopy(bg, x + count, bg, x, move)
            System.arraycopy(attr, x + count, attr, x, move)
            link?.let { System.arraycopy(it, x + count, it, x, move) }
        }
        combining?.let { m ->
            if (m.isNotEmpty()) {
                val moved = HashMap<Int, String>()
                for ((k, v) in m) if (k < x) moved[k] = v else if (k >= x + count) moved[k - count] = v
                m.clear()
                m.putAll(moved)
            }
        }
        blank(cols - count, cols, background)
    }

    fun copyCell(from: Int, to: Int) {
        cp[to] = cp[from]
        fg[to] = fg[from]
        bg[to] = bg[from]
        attr[to] = attr[from]
        link?.let { it[to] = it[from] }
        combining?.let { m ->
            val s = m[from]
            if (s != null) m[to] = s else m.remove(to)
        }
    }

    fun setLink(x: Int, id: Int) {
        var l = link
        if (l == null) {
            if (id == 0) return
            l = IntArray(cols)
            link = l
        }
        l[x] = id
    }

    fun linkAt(x: Int): Int = link?.getOrNull(x) ?: 0

    fun addCombining(x: Int, mark: Int) {
        val m = combining ?: HashMap<Int, String>().also { combining = it }
        m[x] = (m[x] ?: "") + String(Character.toChars(mark))
    }

    /** The text of the cell at [x]: its character with its combining marks, or a space when it is empty. */
    fun textAt(x: Int): String {
        val c = cp[x]
        if (c == 0) return " "
        val base = String(Character.toChars(c))
        return base + (combining?.get(x) ?: "")
    }

    fun isBlank(): Boolean {
        for (x in 0 until cols) if (cp[x] != 0 || attr[x] != 0 || bg[x] != 0) return false
        return true
    }
}
