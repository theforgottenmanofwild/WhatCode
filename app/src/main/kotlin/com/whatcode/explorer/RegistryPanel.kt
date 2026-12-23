package com.whatcode.explorer

import android.app.Activity
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.plugins.PluginAddActivity
import com.whatcode.plugins.registry.RegistryView
import com.whatcode.ui.AppTheme

/**
 * The sidebar's Find plugins panel: a search of the public plugin list, one tap from the editor. Choosing a plugin
 * opens the same download and permission review as the Plugins screen does; [close] closes the sidebar first.
 */
internal class RegistryPanel(private val activity: Activity, palette: AppTheme.Palette, close: () -> Unit) {

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private val registry = RegistryView(activity, palette) { entry, tag ->
        close()
        activity.startActivity(PluginAddActivity.intentFor(activity, entry.repo.url, review = tag == null, version = tag))
    }

    fun goBack(): Boolean = registry.goBack()

    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        val title = TextView(activity).apply {
            text = "Find plugins"
            setTextColor(palette.text)
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            setBackgroundColor(palette.surface)
        }
        addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        val scroll = ScrollView(activity).apply {
            addView(registry.view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setPadding(dp(12), dp(10), dp(12), dp(12))
            clipToPadding = false
        }
        addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }
}
