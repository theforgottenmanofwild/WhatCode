package com.whatcode.terminal

import android.content.Context
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.whatcode.settings.TerminalSettings
import com.whatcode.ui.AppTheme

/** The panel at the bottom of the editor: a handle to drag it taller or shorter over a place for the terminal. */
class QuickPanel(context: Context, palette: AppTheme.Palette, private val screen: View) {

    /** Where the [TerminalPane] goes while the panel shows it. */
    val holder = FrameLayout(context)

    private var percent = 40

    /** False from the moment [close] is called, while the panel is still sliding away. */
    var isOpen = false
        private set
    var onResized: (Int) -> Unit = {}

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()

    val view = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
    }

    private val handle = FrameLayout(context).apply {
        setBackgroundColor(palette.surface)
        contentDescription = "Drag to resize the terminal"
        // Counted as something to tap, so that it is tall enough to take hold of.
        isClickable = true
        addView(
            View(context).apply { background = AppTheme.rounded(context, palette.muted, 2f) },
            FrameLayout.LayoutParams(dp(40), dp(4), Gravity.CENTER),
        )
    }

    init {
        view.addView(View(context).apply { setBackgroundColor(palette.outline) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        view.addView(handle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(18)))
        view.addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        var startY = 0f
        var startHeight = 0
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = e.rawY
                    startHeight = view.height
                }
                MotionEvent.ACTION_MOVE -> if (screen.height > 0) {
                    val next = PanelSize.percent(startHeight + (startY - e.rawY).toInt(), screen.height)
                    val atLimit = next == TerminalSettings.PANEL_RANGE.first || next == TerminalSettings.PANEL_RANGE.last
                    if (next != percent && atLimit) handle.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    percent = next
                    fit()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onResized(percent)
            }
            true
        }
        // The keyboard and a turned phone change the screen's height: the panel keeps its share of it.
        screen.addOnLayoutChangeListener { v, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) v.post { fit() }
        }
    }

    /** Shows the panel at [value] percent of the screen, sliding it up when [animate] is set. */
    fun open(value: Int, animate: Boolean) {
        val wasOpen = isOpen
        isOpen = true
        view.animate().cancel()
        val hidden = view.visibility != View.VISIBLE
        view.visibility = View.VISIBLE
        setPercent(value)
        if (wasOpen) return
        if (animate) {
            if (hidden) view.translationY = (view.layoutParams?.height ?: 0).coerceAtLeast(0).toFloat()
            view.animate().translationY(0f).setDuration(SLIDE_MS).withEndAction(null).start()
        } else {
            view.translationY = 0f
        }
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        view.animate().cancel()
        view.animate().translationY(view.height.toFloat()).setDuration(SLIDE_MS)
            .withEndAction { view.visibility = View.GONE }.start()
    }

    fun setPercent(value: Int) {
        percent = value
        fit()
    }

    private fun fit() {
        val params = view.layoutParams ?: return
        if (screen.height <= 0) return
        val height = PanelSize.height(percent, screen.height)
        if (params.height != height) {
            params.height = height
            view.layoutParams = params
        }
    }

    private companion object {
        const val SLIDE_MS = 180L
    }
}
