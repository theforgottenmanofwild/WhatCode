package com.whatcode.adaptive

/** How much room the window gives the app, in the three sizes that Android's own guidance names. */
enum class WindowClass { COMPACT, MEDIUM, EXPANDED }

/**
 * The widths, in dp, at which the layout changes, so that every screen that adapts asks the same question. The width
 * is the window's, not the display's: it follows a split screen, a free-form window and a folded or unfolded phone.
 * No Android here (unit tested).
 */
object WindowSize {
    /** From here a second tab can sit beside the first. */
    const val MEDIUM_DP = 600

    /** From here the sidebar can stay open beside the editor. */
    const val EXPANDED_DP = 840

    /** From here settings pages stop stretching to the edges and keep a readable column. */
    const val READABLE_DP = 760

    /** The widths that can be changed on Settings > Tools > Code editor > Layout and sidebar. */
    data class Widths(
        val splitFrom: Int = MEDIUM_DP,
        val dockFrom: Int = EXPANDED_DP,
        val dockMin: Int = 300,
        val dockMax: Int = 380,
        val dockPercent: Int = 28,
    )

    @Volatile
    var widths = Widths()

    fun classOf(widthDp: Int): WindowClass = when {
        widthDp >= EXPANDED_DP -> WindowClass.EXPANDED
        widthDp >= MEDIUM_DP -> WindowClass.MEDIUM
        else -> WindowClass.COMPACT
    }

    fun canSplit(widthDp: Int): Boolean = widthDp >= widths.splitFrom

    fun readableColumn(widthDp: Int): Boolean = widthDp >= READABLE_DP

    /** Whether the sidebar sits beside the editor (when the person allows it) instead of sliding over it. */
    fun docksSidebar(widthDp: Int, allowed: Boolean): Boolean = allowed && widthDp >= widths.dockFrom

    /** The width of the docked sidebar: a little over a quarter of the window, never too narrow or too wide to use. */
    fun dockWidthDp(widthDp: Int): Int {
        val w = widths
        return (widthDp * w.dockPercent / 100).coerceIn(w.dockMin, maxOf(w.dockMin, w.dockMax))
    }
}
