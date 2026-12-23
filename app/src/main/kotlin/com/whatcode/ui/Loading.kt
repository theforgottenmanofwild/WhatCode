package com.whatcode.ui

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/** The small turning circle shown while something is read in the background. */
object Loading {
    fun spinner(context: Context, palette: AppTheme.Palette) = ProgressBar(context).apply {
        isIndeterminate = true
        indeterminateTintList = ColorStateList.valueOf(palette.accent)
        // The words beside it say what is going on.
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** A spinner with [label] beside it, for the place where the answer will appear. */
    fun row(context: Context, palette: AppTheme.Palette, label: String): LinearLayout {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            addView(spinner(context, palette), LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) })
            addView(TextView(context).apply {
                text = label
                textSize = 13f
                setTextColor(palette.muted)
            })
        }
    }
}
