package com.whatcode.adaptive

import android.view.View
import android.view.ViewGroup
import com.whatcode.explorer.Sidebar

/**
 * What changes with the size of the window, for the editor's screen to ask for at the start, when the window changes
 * (a foldable opened or closed, a split screen, a turned tablet) and when a setting changes: the sidebar goes beside
 * the editor or over it, the screens beside it leave room, and a split view that no longer fits is closed.
 */
class AdaptiveLayout(
    private val sidebar: Sidebar,
    /** The screens that share the window with the sidebar. */
    private val screens: List<View>,
    private val dockingAllowed: () -> Boolean,
    private val widthDp: () -> Int,
    private val splitOpen: () -> Boolean,
    private val closeSplit: () -> Unit,
) {
    fun apply() {
        sidebar.applyLayout(dockingAllowed) { px -> leaveRoom(px) }
        if (splitOpen() && !WindowSize.canSplit(widthDp())) closeSplit()
    }

    private fun leaveRoom(px: Int) {
        for (screen in screens) {
            val params = screen.layoutParams as? ViewGroup.MarginLayoutParams ?: continue
            if (params.marginStart == px) continue
            params.marginStart = px
            screen.layoutParams = params
        }
    }
}
