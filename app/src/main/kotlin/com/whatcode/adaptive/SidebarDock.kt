package com.whatcode.adaptive

import android.content.SharedPreferences
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.whatcode.ui.LayoutMotion

/**
 * Puts the sidebar beside the editor, instead of sliding over it, when the window is wide ([WindowSize.docksSidebar]).
 * Docked, the sidebar's own view is only as wide as the sidebar, has no dimmed area around it and does not go away when
 * a file is opened; the button that opens it hides and shows it, and the person's choice is remembered. [onWidth] is told
 * how many pixels the screens beside it must leave free, so that nothing is hidden under it.
 *
 * [view] is the sidebar's whole view (it fills the window while the sidebar slides over), [drawer] is the sidebar
 * itself inside it and [scrim] the dimmed area.
 */
class SidebarDock(
    private val view: FrameLayout,
    private val drawer: View,
    private val scrim: View,
    private val prefs: SharedPreferences,
) {
    /** Whether the person lets the sidebar dock at all (a setting). */
    var allowed: () -> Boolean = { true }

    var onWidth: (Int) -> Unit = {}

    var docked = false
        private set

    private var hidden = prefs.getBoolean(HIDDEN, false)
    private var widthPx = 0

    /** The sidebar is on screen beside the editor. */
    val showing: Boolean get() = docked && !hidden

    /**
     * Works out again whether to dock, for a window [widthDp] wide. Returns true when that changed, so that the sidebar
     * can start again from a clean state.
     */
    fun update(widthDp: Int, density: Float): Boolean {
        val dock = WindowSize.docksSidebar(widthDp, allowed())
        val switched = dock != docked
        docked = dock
        widthPx = (WindowSize.dockWidthDp(widthDp) * density).toInt()
        if (dock) place() else if (switched) leave()
        return switched
    }

    /** Hides the docked sidebar, or shows it again. */
    fun toggle() {
        if (!docked) return
        hidden = !hidden
        prefs.edit().putBoolean(HIDDEN, hidden).apply()
        LayoutMotion.animateNext(view.parent as? ViewGroup)
        place()
    }

    /** Shows the docked sidebar if the person had hidden it. */
    fun reveal() {
        if (docked && hidden) toggle()
    }

    private fun place() {
        drawer.animate().cancel()
        scrim.animate().cancel()
        scrim.visibility = View.GONE
        view.layoutParams = (view.layoutParams as FrameLayout.LayoutParams).apply {
            width = widthPx
            gravity = Gravity.START
        }
        (drawer.layoutParams as FrameLayout.LayoutParams).width = widthPx
        drawer.translationX = 0f
        drawer.requestLayout()
        view.visibility = if (hidden) View.GONE else View.VISIBLE
        onWidth(if (hidden) 0 else widthPx)
    }

    private fun leave() {
        drawer.animate().cancel()
        scrim.animate().cancel()
        scrim.alpha = 1f
        scrim.visibility = View.VISIBLE
        view.visibility = View.GONE
        view.layoutParams = (view.layoutParams as FrameLayout.LayoutParams).apply {
            width = ViewGroup.LayoutParams.MATCH_PARENT
            gravity = Gravity.NO_GRAVITY
        }
        onWidth(0)
    }

    private companion object {
        const val HIDDEN = "dock_hidden"
    }
}
