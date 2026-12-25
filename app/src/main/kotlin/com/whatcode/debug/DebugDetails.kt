package com.whatcode.debug

import com.whatcode.settings.Tweaks
import com.whatcode.settings.TweakSettings
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.ui.AppTheme

/**
 * The box with the call stack, the variables, the watched expressions and what the program printed. [watches] is kept
 * by the caller, so it lasts from one stop to the next.
 */
internal class DebugDetails(
    private val activity: Activity,
    private val session: () -> DapSession?,
    private val watches: MutableList<String>,
    private val printed: () -> String,
    private val openFrame: () -> Unit,
) {
    private val palette = AppTheme.palette(activity)
    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val saved = TweakSettings(activity)
    private var dialog: AlertDialog? = null
    private var content: LinearLayout? = null

    val showing: Boolean get() = dialog?.isShowing == true

    fun show() {
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        content = body
        dialog = AppTheme.dialogBuilder(activity)
            .setTitle("Debugging")
            .setView(ScrollView(activity).apply { addView(body) })
            .setPositiveButton("Close", null)
            .show().also { AppTheme.styleDialog(it, activity) }
        render()
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }

    fun render() {
        val body = content ?: return
        if (!showing) return
        body.removeAllViews()
        val now = session()
        val stopped = now?.status == DapSession.Status.STOPPED
        if (now != null && stopped) {
            heading(body, "CALL STACK")
            for ((i, f) in now.frames.withIndex()) {
                val file = f.path?.substringAfterLast('/') ?: "no file"
                line(body, (if (i == now.frameIndex) "\u25B6 " else "   ") + "${f.name}  \u00B7  $file:${f.line}") {
                    now.selectFrame(i)
                    openFrame()
                }
            }
            heading(body, "VARIABLES")
            val scopes = section(body)
            now.scopes { list ->
                activity.runOnUiThread {
                    for (s in list) {
                        val open = !s.expensive && when (saved[Tweaks.DEBUG_OPEN]) {
                            Tweaks.OPEN_LOCALS -> s.name.startsWith("Local")
                            Tweaks.OPEN_FIRST -> s === list.first()
                            Tweaks.OPEN_CHEAP -> true
                            else -> false
                        }
                        variable(scopes, DapVariable(s.name, "", "", s.reference), open)
                    }
                }
            }
            heading(body, "WATCH")
            for (expression in watches) {
                val holder = section(body)
                now.evaluate(expression) { value ->
                    activity.runOnUiThread {
                        variable(holder, value, false)
                        holder.getChildAt(0)?.setOnLongClickListener { watches.remove(expression); render(); true }
                    }
                }
            }
            line(body, "+ Add an expression") { askWatch() }
            if (watches.isNotEmpty()) line(body, "Remove all expressions (hold one to remove only it)") { watches.clear(); render() }
        } else {
            line(body, "The program is running. Variables show when it stops.", null)
        }
        heading(body, "OUTPUT")
        line(body, printed().ifEmpty { "Nothing printed yet." }, null).setTextIsSelectable(true)
    }

    /** One variable; a tap opens its parts below it. */
    private fun variable(parent: LinearLayout, v: DapVariable, openNow: Boolean) {
        val children = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            visibility = View.GONE
        }
        fun toggle() {
            if (children.visibility == View.VISIBLE) {
                children.visibility = View.GONE
                return
            }
            children.visibility = View.VISIBLE
            if (children.childCount > 0) return
            session()?.variables(v.reference) { list ->
                activity.runOnUiThread {
                    val shown = saved[Tweaks.DEBUG_VARIABLES]
                    if (children.childCount == 0) for (c in list.take(shown)) variable(children, c, false)
                    if (list.size > shown) line(children, "${list.size - shown} more are not shown.", null)
                }
            }
        }
        val words = if (v.value.isEmpty()) v.name else "${v.name} = ${v.value.take(saved[Tweaks.DEBUG_PREVIEW])}"
        line(parent, (if (v.reference > 0) "\u25B8 " else "   ") + words, if (v.reference > 0) ({ toggle() }) else null)
        parent.addView(children)
        if (openNow && v.reference > 0) toggle()
    }

    private fun askWatch() {
        val box = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            hint = "Expression"
            setTextColor(palette.text)
        }
        AppTheme.dialogBuilder(activity)
            .setTitle("Watch")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Add") { _, _ ->
                val text = box.text.toString().trim()
                if (text.isNotEmpty() && text !in watches) watches.add(text)
                render()
            }
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun section(parent: LinearLayout) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        parent.addView(this)
    }

    private fun heading(parent: LinearLayout, text: String) {
        parent.addView(TextView(activity).apply {
            this.text = text
            textSize = 12f
            setTextColor(palette.muted)
            setPadding(0, dp(12), 0, dp(4))
        })
    }

    private fun line(parent: LinearLayout, text: String, action: (() -> Unit)?) = TextView(activity).apply {
        this.text = text
        textSize = 13f
        typeface = Typeface.MONOSPACE
        setTextColor(palette.text)
        setPadding(0, dp(4), 0, dp(4))
        if (action != null) {
            minHeight = dp(48)
            gravity = android.view.Gravity.CENTER_VERTICAL
            setOnClickListener { action() }
        }
        parent.addView(this)
    }
}
