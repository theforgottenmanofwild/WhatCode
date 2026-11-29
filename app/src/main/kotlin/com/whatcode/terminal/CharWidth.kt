package com.whatcode.terminal

/** How many columns a character takes: 0 for marks that join the one before, 2 for wide ones, else 1. */
object CharWidth {
    fun of(cp: Int): Int {
        if (cp < 0x20 || cp in 0x7F..0x9F) return 0
        if (cp < 0x300) return 1
        when (Character.getType(cp)) {
            Character.NON_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt(), Character.FORMAT.toInt() -> return 0
        }
        return if (isWide(cp)) 2 else 1
    }

    private fun isWide(cp: Int): Boolean =
        cp in 0x1100..0x115F || cp in 0x2329..0x232A || cp in 0x2E80..0x303E || cp in 0x3041..0x33FF ||
            cp in 0x3400..0x4DBF || cp in 0x4E00..0x9FFF || cp in 0xA000..0xA4CF || cp in 0xA960..0xA97F ||
            cp in 0xAC00..0xD7A3 || cp in 0xF900..0xFAFF || cp in 0xFE10..0xFE19 || cp in 0xFE30..0xFE6F ||
            cp in 0xFF00..0xFF60 || cp in 0xFFE0..0xFFE6 || cp in 0x1F300..0x1F64F || cp in 0x1F680..0x1F6FF ||
            cp in 0x1F900..0x1F9FF || cp in 0x1FA70..0x1FAFF || cp in 0x20000..0x3FFFD
}

/** Turns bytes into characters a few at a time, so a character split between two reads comes out whole. */
class Utf8Decoder {
    private var need = 0
    private var cp = 0
    private var min = 0

    /** True while a character has been started and not finished. */
    val pending: Boolean get() = need != 0

    /** Drops a half-read character. */
    fun reset() {
        need = 0
    }

    /** Gives [emit] each character that [b] completes. A broken sequence gives U+FFFD, and [b] is then read again. */
    fun feed(b: Int, emit: (Int) -> Unit) {
        val x = b and 0xFF
        if (need == 0) {
            when {
                x < 0x80 -> emit(x)
                x in 0xC2..0xDF -> { need = 1; cp = x and 0x1F; min = 0x80 }
                x in 0xE0..0xEF -> { need = 2; cp = x and 0x0F; min = 0x800 }
                x in 0xF0..0xF4 -> { need = 3; cp = x and 0x07; min = 0x10000 }
                else -> emit(0xFFFD)
            }
            return
        }
        if (x and 0xC0 == 0x80) {
            cp = (cp shl 6) or (x and 0x3F)
            need--
            if (need == 0) emit(if (cp < min || cp > 0x10FFFF || cp in 0xD800..0xDFFF) 0xFFFD else cp)
            return
        }
        need = 0
        emit(0xFFFD)
        feed(x, emit)
    }
}
