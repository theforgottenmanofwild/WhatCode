package com.whatcode.explorer

import com.whatcode.explorer.logic.RowMenu
import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.VectorIcon
import com.whatcode.ui.ui

/** The menu of a file or a selection: a sheet from the bottom with the name, then one action per line. */
internal class ExplorerSheet(private val activity: Activity, private val palette: AppTheme.Palette) {

    class Item(val icon: Icon, val label: String, val run: () -> Unit)

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    fun show(title: String, items: List<Item>) {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = AppTheme.rounded(activity, palette.surface, 18f)
        }
        box.addView(
            TextView(activity).apply {
                text = title
                textSize = 18f
                setTextColor(palette.text)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
                setPadding(dp(18), dp(16), dp(18), dp(14))
            }
        )
        box.addView(View(activity).apply { setBackgroundColor(palette.accent) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        for (item in items) {
            val line = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(18), 0, dp(18), 0)
                background = AppTheme.pressable(activity, Color.TRANSPARENT, palette.ripple, 0f)
                setOnClickListener {
                    dialog.dismiss()
                    item.run()
                }
            }
            line.addView(
                ImageView(activity).apply {
                    setImageDrawable(VectorIcon(item.icon, dp(22)))
                    setColorFilter(palette.text)
                },
                LinearLayout.LayoutParams(dp(22), dp(22))
            )
            line.addView(
                TextView(activity).apply {
                    text = context.ui(item.label)
                    textSize = 16f
                    setTextColor(palette.text)
                    setPadding(dp(18), 0, 0, 0)
                }
            )
            list.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        }
        val scroll = ScrollView(activity)
        scroll.addView(list)
        box.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        dialog.setContentView(box)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            val most = activity.resources.displayMetrics.heightPixels * 2 / 3
            val wanted = dp(58) + dp(48) * items.size
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, minOf(most, wanted))
        }
    }
}

internal fun iconFor(action: RowMenu.Action): Icon = when (action) {
    RowMenu.Action.RENAME -> Icon.RENAME
    RowMenu.Action.COPY, RowMenu.Action.COPY_PATH -> Icon.COPY
    RowMenu.Action.MOVE -> Icon.CUT
    RowMenu.Action.DELETE, RowMenu.Action.TRASH -> Icon.TRASH
    RowMenu.Action.SHARE -> Icon.SHARE
    RowMenu.Action.PROPERTIES, RowMenu.Action.APK_INFO -> Icon.INFO
    RowMenu.Action.COMPRESS_ZIP, RowMenu.Action.COMPRESS_7Z, RowMenu.Action.COMPRESS,
    RowMenu.Action.EXTRACT, RowMenu.Action.APK_INSTALL, RowMenu.Action.SPLIT, RowMenu.Action.JOIN -> Icon.COMPRESS
    RowMenu.Action.BOOKMARK -> Icon.BOOKMARK
    RowMenu.Action.OPEN_IN_EDITOR -> Icon.CODE
    RowMenu.Action.PLUGIN_DEV -> Icon.PLUGINS
    RowMenu.Action.OPEN_WITH, RowMenu.Action.OPEN_VIEWER, RowMenu.Action.HEX_VIEWER,
    RowMenu.Action.BROWSE_CONTENTS -> Icon.EYE
}
