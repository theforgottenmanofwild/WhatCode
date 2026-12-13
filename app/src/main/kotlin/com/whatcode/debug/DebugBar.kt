package com.whatcode.debug

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.ui.AppTheme

/** The strip under the editor while a program is being debugged: where it stands, and the buttons that move it on. */
internal class DebugBar(
    context: Context,
    private val session: () -> DapSession?,
    private val details: () -> Unit,
    private val stop: () -> Unit,
) {
    private val palette = AppTheme.palette(context)
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val title = TextView(context).apply {
        setTextColor(palette.muted)
        textSize = 12f
        maxLines = 1
        setPadding(dp(12), dp(4), dp(12), 0)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val buttons = LinearLayout(context)

    val view = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.surface)
        visibility = View.GONE
        addView(title)
        addView(HorizontalScrollView(context).apply { addView(buttons) })
    }

    private val resume = button(context, "Continue") { session()?.resume() }
    private val pause = button(context, "Pause") { session()?.pause() }
    private val over = button(context, "Step over") { session()?.stepOver() }
    private val into = button(context, "Step into") { session()?.stepInto() }
    private val out = button(context, "Step out") { session()?.stepOut() }

    init {
        button(context, "Stop") { stop() }
        button(context, "Details") { details() }
    }

    private fun button(context: Context, label: String, action: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 14f
        setTextColor(palette.accent)
        gravity = Gravity.CENTER
        minWidth = dp(64)
        setPadding(dp(12), 0, dp(12), 0)
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
        buttons.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
    }

    /** Shows what [now] says; hides the strip when there is no session. */
    fun render(now: DapSession?) {
        if (now == null || now.status == DapSession.Status.ENDED) {
            view.visibility = View.GONE
            return
        }
        view.visibility = View.VISIBLE
        val stopped = now.status == DapSession.Status.STOPPED
        title.text = when (now.status) {
            DapSession.Status.STARTING -> "Starting the debugger\u2026"
            DapSession.Status.STOPPED -> {
                val at = now.frame
                "Stopped (${now.reason})" + if (at != null) " in ${at.name}, line ${at.line}" else ""
            }
            else -> "Running"
        }
        for (b in listOf(resume, over, into, out)) {
            b.isEnabled = stopped
            b.alpha = if (stopped) 1f else 0.4f
        }
        pause.visibility = if (stopped) View.GONE else View.VISIBLE
        resume.visibility = if (stopped) View.VISIBLE else View.GONE
    }
}
