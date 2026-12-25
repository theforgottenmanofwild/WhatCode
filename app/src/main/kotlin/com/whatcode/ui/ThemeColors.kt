package com.whatcode.ui

/** The colours of the screens that a theme can change besides the accent; [key] is the name in a theme's JSON. */
enum class ThemeColor(val key: String, val label: String) {
    BACKGROUND("background", "Background"),
    SURFACE("surface", "Panels and cards"),
    RAISED("raised", "Raised surface"),
    RAIL("rail", "Tab bar and side rail"),
    EDITOR("editor", "Editor background"),
    CODE("code", "Code blocks"),
    KEY("key", "Keys and buttons"),
    KEY_PRESSED("keyPressed", "Pressed key"),
    OUTLINE("outline", "Borders"),
    TEXT("text", "Text"),
    MUTED("muted", "Secondary text"),
    STATUS("status", "Status bar");

    companion object {
        fun from(key: String): ThemeColor? = values().firstOrNull { it.key == key }
    }
}

/**
 * Puts a theme's colours over a palette and keeps the result readable: the backgrounds of the light theme stay light
 * and those of the dark theme dark, and text, the accent and the status bar are moved until they can be read on them.
 * Plain Kotlin, no Android (unit tested).
 */
object ThemeColors {

    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()
    private const val DARK_INK = 0xFF17212C.toInt()

    /** The least a light background has against black, and a dark one against white. */
    private const val LIGHT_FLOOR = 9.0
    private const val DARK_FLOOR = 8.0

    /** [color] as it is used for a background of the light or the dark theme. */
    fun background(color: Int, light: Boolean): Int =
        if (light) Contrast.ensure(color, BLACK, LIGHT_FLOOR) else Contrast.ensure(color, WHITE, DARK_FLOOR)

    private fun readable(color: Int, on: List<Int>): Int = on.fold(color) { c, fill -> Contrast.ensure(c, fill, Contrast.TEXT) }

    fun apply(p: AppTheme.Palette, wanted: Map<ThemeColor, Int>): AppTheme.Palette {
        if (wanted.isEmpty()) return p
        fun fill(role: ThemeColor, default: Int) = wanted[role]?.let { background(it, p.isLight) } ?: default

        val back = fill(ThemeColor.BACKGROUND, p.background)
        val surface = fill(ThemeColor.SURFACE, p.surface)
        val raised = fill(ThemeColor.RAISED, p.raised)
        val rail = fill(ThemeColor.RAIL, p.rail)
        val editor = fill(ThemeColor.EDITOR, p.editor)
        val code = fill(ThemeColor.CODE, p.code)
        val key = fill(ThemeColor.KEY, p.key)
        val keyPressed = fill(ThemeColor.KEY_PRESSED, p.keyPressed)
        val fills = listOf(back, surface, raised, rail, editor, code, key, keyPressed)
        val text = readable(wanted[ThemeColor.TEXT] ?: p.text, fills)
        val muted = readable(wanted[ThemeColor.MUTED] ?: p.muted, fills)

        val softAmount = if (p.isLight) 0.12f else 0.16f
        var accent = readable(p.accent, listOf(back, surface, editor))
        // The soft fill is made from the accent, so it moves with it: repeat until the two agree.
        repeat(8) { accent = readable(accent, listOf(Contrast.blend(surface, accent, softAmount))) }

        /** The accent laid over the editor, as strong as it can be while the text on it can still be read. */
        fun tint(amount: Float): Float {
            var a = amount
            while (a > 0f && Contrast.ratio(text, Contrast.blend(editor, accent, a)) < Contrast.TEXT) a -= 0.02f
            return a.coerceAtLeast(0f)
        }
        val selection = (tint(if (p.isLight) 0.25f else 0.33f) * 255).toInt() shl 24 or (accent and 0xFFFFFF)
        val onAccent = Contrast.inkOn(accent, DARK_INK)

        return p.copy(
            background = back, surface = surface, raised = raised, rail = rail, editor = editor, code = code,
            key = key, keyPressed = keyPressed, outline = wanted[ThemeColor.OUTLINE] ?: p.outline,
            text = text, muted = muted, accent = accent,
            accentSoft = Contrast.blend(surface, accent, softAmount),
            onAccent = onAccent, lockedText = onAccent,
            status = Contrast.ensure(wanted[ThemeColor.STATUS] ?: p.status, WHITE, Contrast.TEXT),
            ripple = (p.ripple and (0xFF shl 24)) or (accent and 0xFFFFFF),
            currentLine = Contrast.blend(editor, accent, tint(if (p.isLight) 0.07f else 0.10f)),
            selection = selection,
        )
    }
}
