package com.whatcode.explorer

import android.app.Activity
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.explorer.logic.ExplorerEmpty
import com.whatcode.ui.AppTheme

/** The words and the button in the middle of the explorer when there is nothing to list. */
internal class ExplorerEmptyView(
    private val activity: Activity,
    palette: AppTheme.Palette,
    private val act: (ExplorerEmpty) -> Unit,
) {
    val view = LinearLayout(activity)
    private val title = TextView(activity)
    private val detail = TextView(activity)
    private val button = Button(activity)
    private var showing: ExplorerEmpty? = null

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    init {
        view.orientation = LinearLayout.VERTICAL
        view.gravity = Gravity.CENTER_HORIZONTAL
        view.setPadding(dp(32), dp(16), dp(32), dp(16))
        view.visibility = View.GONE
        title.textSize = 16f
        title.typeface = Typeface.DEFAULT_BOLD
        title.gravity = Gravity.CENTER
        title.setTextColor(palette.text)
        detail.textSize = 13f
        detail.gravity = Gravity.CENTER
        detail.setTextColor(palette.muted)
        detail.setPadding(0, dp(6), 0, 0)
        button.textSize = 14f
        button.isAllCaps = false
        AppTheme.button(activity, button, palette, primary = true)
        button.setPadding(dp(20), 0, dp(20), 0)
        button.setOnClickListener { showing?.let(act) }
        view.addView(title)
        view.addView(detail)
        view.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)).apply { topMargin = dp(16) })
    }

    /** Shows [state], or nothing when it is null. */
    fun show(state: ExplorerEmpty?) {
        showing = state
        view.visibility = if (state == null) View.GONE else View.VISIBLE
        if (state == null) return
        title.text = state.title
        detail.text = state.detail
        button.text = state.action.orEmpty()
        button.visibility = if (state.action == null) View.GONE else View.VISIBLE
    }
}
