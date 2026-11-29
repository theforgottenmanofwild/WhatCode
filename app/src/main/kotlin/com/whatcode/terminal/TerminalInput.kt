package com.whatcode.terminal

/** The keys a terminal sends more than a character for. The view turns Android key codes into these. */
enum class TermKey {
    UP, DOWN, LEFT, RIGHT, HOME, END, PAGE_UP, PAGE_DOWN, INSERT, DELETE,
    TAB, ENTER, ESCAPE, BACKSPACE,
    F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12,
    KP_0, KP_1, KP_2, KP_3, KP_4, KP_5, KP_6, KP_7, KP_8, KP_9, KP_DOT, KP_PLUS, KP_MINUS, KP_STAR, KP_SLASH, KP_ENTER,
}

/** The modifier keys held with a key, as flags. */
object Mods {
    const val NONE = 0
    const val SHIFT = 1
    const val ALT = 2
    const val CTRL = 4
    const val META = 8
}

/** The bytes to send a program for keys, text, pasting and the window gaining or losing focus. No Android here. */
object KeyEncoder {

    private const val ESC = 0x1B

    private fun bytes(s: String) = s.toByteArray(Charsets.UTF_8)

    /** The number xterm writes for a set of modifiers: 1 plus shift 1, alt 2, ctrl 4, meta 8. */
    fun modifierCode(mods: Int): Int =
        1 + (if (mods and Mods.SHIFT != 0) 1 else 0) + (if (mods and Mods.ALT != 0) 2 else 0) +
            (if (mods and Mods.CTRL != 0) 4 else 0) + (if (mods and Mods.META != 0) 8 else 0)

    /** The bytes for [key] held with [mods], given the keypad and cursor key modes the program set. */
    fun key(key: TermKey, mods: Int = Mods.NONE, appCursor: Boolean = false, appKeypad: Boolean = false): ByteArray {
        val m = modifierCode(mods)
        val plain = mods == Mods.NONE
        fun letter(c: Char): ByteArray = when {
            !plain -> bytes("\u001B[1;$m$c")
            appCursor -> bytes("\u001BO$c")
            else -> bytes("\u001B[$c")
        }
        fun tilde(n: Int): ByteArray = if (plain) bytes("\u001B[$n~") else bytes("\u001B[$n;$m~")
        fun fn(c: Char): ByteArray = if (plain) bytes("\u001BO$c") else bytes("\u001B[1;$m$c")
        fun withAlt(b: ByteArray): ByteArray = if (mods and Mods.ALT != 0) byteArrayOf(ESC.toByte()) + b else b
        return when (key) {
            TermKey.UP -> letter('A')
            TermKey.DOWN -> letter('B')
            TermKey.RIGHT -> letter('C')
            TermKey.LEFT -> letter('D')
            TermKey.HOME -> letter('H')
            TermKey.END -> letter('F')
            TermKey.INSERT -> tilde(2)
            TermKey.DELETE -> tilde(3)
            TermKey.PAGE_UP -> tilde(5)
            TermKey.PAGE_DOWN -> tilde(6)
            TermKey.F1 -> fn('P')
            TermKey.F2 -> fn('Q')
            TermKey.F3 -> fn('R')
            TermKey.F4 -> fn('S')
            TermKey.F5 -> tilde(15)
            TermKey.F6 -> tilde(17)
            TermKey.F7 -> tilde(18)
            TermKey.F8 -> tilde(19)
            TermKey.F9 -> tilde(20)
            TermKey.F10 -> tilde(21)
            TermKey.F11 -> tilde(23)
            TermKey.F12 -> tilde(24)
            TermKey.TAB -> when {
                mods and Mods.SHIFT != 0 -> withAlt(bytes("\u001B[Z"))
                else -> withAlt(byteArrayOf(0x09))
            }
            TermKey.ENTER -> withAlt(byteArrayOf(0x0D))
            TermKey.ESCAPE -> withAlt(byteArrayOf(ESC.toByte()))
            TermKey.BACKSPACE -> withAlt(byteArrayOf(if (mods and Mods.CTRL != 0) 0x08 else 0x7F))
            TermKey.KP_ENTER -> if (appKeypad) bytes("\u001BOM") else withAlt(byteArrayOf(0x0D))
            else -> keypad(key, appKeypad)
        }
    }

    private fun keypad(key: TermKey, application: Boolean): ByteArray {
        val (plain, app) = when (key) {
            TermKey.KP_0 -> '0' to 'p'
            TermKey.KP_1 -> '1' to 'q'
            TermKey.KP_2 -> '2' to 'r'
            TermKey.KP_3 -> '3' to 's'
            TermKey.KP_4 -> '4' to 't'
            TermKey.KP_5 -> '5' to 'u'
            TermKey.KP_6 -> '6' to 'v'
            TermKey.KP_7 -> '7' to 'w'
            TermKey.KP_8 -> '8' to 'x'
            TermKey.KP_9 -> '9' to 'y'
            TermKey.KP_DOT -> '.' to 'n'
            TermKey.KP_PLUS -> '+' to 'l'
            TermKey.KP_MINUS -> '-' to 'm'
            TermKey.KP_STAR -> '*' to 'j'
            TermKey.KP_SLASH -> '/' to 'o'
            else -> '?' to '?'
        }
        return if (application) bytes("\u001BO$app") else bytes(plain.toString())
    }

    /**
     * The bytes for typed [text]. With [ctrl] a single letter or one of `@ [ \ ] ^ _ ? space` becomes the control
     * character; with [alt] the text is preceded by Escape. Anything else goes as UTF-8.
     */
    fun text(text: String, ctrl: Boolean = false, alt: Boolean = false): ByteArray {
        var out = text
        if (ctrl && text.codePointCount(0, text.length) == 1) {
            val c = controlOf(text.codePointAt(0))
            if (c >= 0) out = c.toChar().toString()
        }
        val b = bytes(out)
        return if (alt && text.isNotEmpty()) byteArrayOf(ESC.toByte()) + b else b
    }

    /** The control character Ctrl+[cp] makes, or -1 when there is none. */
    fun controlOf(cp: Int): Int = when (cp) {
        in 'a'.code..'z'.code -> cp - 'a'.code + 1
        in 'A'.code..'Z'.code -> cp - 'A'.code + 1
        '@'.code, ' '.code, '2'.code -> 0
        '['.code, '3'.code -> 0x1B
        '\\'.code, '4'.code -> 0x1C
        ']'.code, '5'.code -> 0x1D
        '^'.code, '6'.code -> 0x1E
        '_'.code, '/'.code, '7'.code -> 0x1F
        '?'.code, '8'.code -> 0x7F
        else -> -1
    }

    /**
     * What pasting [text] sends. Line breaks become carriage returns, as typing Enter would. With [bracketed] (the
     * program asked for mode 2004) the text is wrapped so the program knows it was pasted, and any Escape in it is
     * dropped so the pasted text cannot end the wrapper early.
     */
    fun paste(text: String, bracketed: Boolean): ByteArray {
        var t = text.replace("\r\n", "\r").replace('\n', '\r')
        if (!bracketed) return bytes(t)
        t = t.replace("\u001B", "")
        return bytes("\u001B[200~") + bytes(t) + bytes("\u001B[201~")
    }

    /** What is sent when the window gains or loses focus and the program asked to be told (mode 1004). */
    fun focus(gained: Boolean): ByteArray = bytes(if (gained) "\u001B[I" else "\u001B[O")
}

/** The bytes for mouse events, in the forms xterm knows. */
object MouseEncoder {
    const val LEFT = 0
    const val MIDDLE = 1
    const val RIGHT = 2
    const val WHEEL_UP = 64
    const val WHEEL_DOWN = 65

    /**
     * One mouse event. [button] is LEFT, MIDDLE, RIGHT, WHEEL_UP or WHEEL_DOWN; [col] and [row] count from 1.
     * [press] is false for a release; [motion] is true for a move with the button held (or any move, in mode 1003).
     * Returns null when the position cannot be written in the form chosen (the old form stops at 223).
     */
    fun encode(
        button: Int, col: Int, row: Int, press: Boolean, motion: Boolean, mods: Int,
        sgr: Boolean, utf8: Boolean = false, urxvt: Boolean = false,
    ): ByteArray? {
        var cb = button
        if (mods and Mods.SHIFT != 0) cb += 4
        if (mods and Mods.ALT != 0) cb += 8
        if (mods and Mods.CTRL != 0) cb += 16
        if (motion) cb += 32
        if (sgr) {
            return "\u001B[<$cb;$col;$row${if (press) 'M' else 'm'}".toByteArray()
        }
        // Without SGR a release does not say which button it was.
        if (!press && button < WHEEL_UP) cb = (cb and 3.inv()) or 3
        if (urxvt) return "\u001B[${cb + 32};$col;${row}M".toByteArray()
        val out = java.io.ByteArrayOutputStream()
        out.write(0x1B)
        out.write('['.code)
        out.write('M'.code)
        fun put(v: Int): Boolean {
            val n = v + 32
            if (utf8) {
                if (n > 2047) return false
                if (n < 128) out.write(n) else {
                    out.write(0xC0 or (n shr 6))
                    out.write(0x80 or (n and 0x3F))
                }
                return true
            }
            if (n > 255) return false
            out.write(n)
            return true
        }
        if (!put(cb) || !put(col) || !put(row)) return null
        return out.toByteArray()
    }

    /** Whether the mode (1000, 1002 or 1003) wants an event: [motion] for a move, [buttonDown] while a button is held. */
    fun wants(mode: Int, motion: Boolean, buttonDown: Boolean): Boolean = when {
        mode == 0 -> false
        !motion -> true
        mode == 1003 -> true
        mode == 1002 -> buttonDown
        else -> false
    }
}
