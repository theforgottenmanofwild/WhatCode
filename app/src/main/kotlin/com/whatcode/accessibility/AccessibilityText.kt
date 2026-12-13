package com.whatcode.accessibility

/** The words a screen reader is given, and the size rule for touch targets. No Android here (unit tested). */
object AccessibilityText {

    /** The smallest side of something to tap, in dp. */
    const val MIN_TARGET_DP = 48

    /** The size a layout should have: a fixed one below [min] grows to it; filling, wrapping and weighted ones stay. */
    fun grown(size: Int, min: Int): Int = if (size > 0 && size < min) min else size

    fun tab(name: String, index: Int, count: Int, modified: Boolean): String =
        "$name, tab ${index + 1} of $count" + if (modified) ", unsaved changes" else ""

    fun editor(file: String, line: Int, breakpoint: Boolean, stopped: Boolean): String = buildString {
        append("Editor")
        if (file.isNotEmpty()) append(", ").append(file)
        append(", line ").append(line)
        if (breakpoint) append(", has a breakpoint")
        if (stopped) append(", the program is stopped here")
    }

    /** What the terminal shows, without the empty rows below the last one that says something. */
    fun terminal(rows: List<String>): String {
        val shown = rows.map { it.trimEnd() }.dropLastWhile { it.isEmpty() }
        return if (shown.isEmpty()) "Terminal, empty" else "Terminal\n" + shown.joinToString("\n")
    }
}
