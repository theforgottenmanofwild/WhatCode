package com.whatcode.explorer

import android.app.Activity
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.plugins.ui.PluginPanel
import com.whatcode.plugins.ui.PluginUiView
import com.whatcode.plugins.ui.Surface
import com.whatcode.plugins.ui.UiValues
import com.whatcode.ui.AppTheme

/** The sidebar's view of a plugin's panel: its title with the plugin's name, and what the plugin describes. */
internal class PluginPanelView(private val activity: Activity, private val palette: AppTheme.Palette) {

    var onAction: (Surface<PluginPanel>, String, String?, Map<String, Any>) -> Unit = { _, _, _, _ -> }

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private val title = TextView(activity).apply {
        setTextColor(palette.text)
        textSize = 16f
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), 0, dp(14), 0)
        setBackgroundColor(palette.surface)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }
    private val body = FrameLayout(activity).apply { setPadding(dp(12), dp(12), dp(12), dp(12)) }
    private val scroll = ScrollView(activity).apply { addView(body) }

    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** What is typed in each panel is kept while the person looks at another. */
    private val values = HashMap<String, UiValues>()
    private var drawn: PluginPanel? = null

    fun show(surface: Surface<PluginPanel>) {
        val panel = surface.item
        if (panel === drawn) return
        val key = "${surface.plugin.id}/${panel.id}"
        if (drawn?.id != panel.id) scroll.scrollTo(0, 0)
        drawn = panel
        title.text = "${panel.title}  ·  ${surface.plugin.name}"
        val own = values.getOrPut(key) { UiValues() }
        PluginUiView(activity, palette, own) { action, item -> onAction(surface, action, item, own.snapshot()) }
            .renderInto(body, panel.document)
    }
}
