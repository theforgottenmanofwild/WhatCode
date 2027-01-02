package com.whatcode.explorer

import android.app.Activity
import android.graphics.Color
import android.os.StatFs
import android.text.TextUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.ui.AppTheme

/** The list that drops from the folder's name: each place with its path, and a storage with the space used on it. */
internal class PlacesPopup(private val activity: Activity, private val palette: AppTheme.Palette) {

    /** [go] is what a tap does for a place on another screen; without it the folder [path] is opened here. */
    class Place(val label: String, val path: String, val storage: Boolean = false, val go: (() -> Unit)? = null)

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private fun text(words: CharSequence, size: Float, color: Int) = TextView(activity).apply {
        text = words
        textSize = size
        setTextColor(color)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.MIDDLE
    }

    private fun used(path: String): String? = runCatching {
        val stat = StatFs(path)
        val total = stat.totalBytes
        Formatter.formatShortFileSize(activity, total - stat.availableBytes) + "/\n" + Formatter.formatShortFileSize(activity, total)
    }.getOrNull()

    fun show(anchor: View, places: List<Place>, extra: String?, onExtra: () -> Unit, open: (String) -> Unit) {
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(activity)
        scroll.addView(list)
        scroll.background = AppTheme.rounded(activity, palette.surface, 18f, palette.outline)
        val window = PopupWindow(scroll, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        window.elevation = dp(8).toFloat()

        fun line(tap: () -> Unit) = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            background = AppTheme.pressable(activity, Color.TRANSPARENT, palette.ripple, 0f)
            setOnClickListener {
                window.dismiss()
                tap()
            }
            list.addView(this)
        }
        for (place in places) {
            val row = line { place.go?.invoke() ?: open(place.path) }
            row.addView(
                ImageView(activity).apply { setImageDrawable(FolderIcon(place.path.substringAfterLast('/'), dp(32), palette)) },
                LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(12) },
            )
            val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            column.addView(text(place.label, 16f, palette.text))
            column.addView(text(place.path, 13f, palette.muted))
            row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (place.storage) used(place.path)?.let { row.addView(text(it, 12f, palette.text).apply { gravity = Gravity.END }) }
        }
        if (extra != null) line(onExtra).addView(text(extra, 16f, palette.text))
        window.showAsDropDown(anchor, 0, dp(4))
    }
}
