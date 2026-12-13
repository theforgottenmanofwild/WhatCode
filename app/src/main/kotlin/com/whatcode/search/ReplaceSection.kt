package com.whatcode.search

import android.app.Activity
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.ui.AppTheme

/**
 * The part of the Search panel that folds away: which files to include and leave out, what to replace with, and the
 * buttons that preview a replace and undo the last one. The fields are kept in [prefs], beside the search options.
 */
internal class ReplaceSection(
    private val activity: Activity,
    private val palette: AppTheme.Palette,
    private val prefs: SharedPreferences,
    private val onPreview: () -> Unit,
    private val onUndo: () -> Unit,
) {
    val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private val header = TextView(activity).apply {
        textSize = 13f
        setTextColor(palette.accent)
        minHeight = dp(48)
        gravity = android.view.Gravity.CENTER_VERTICAL
        setPadding(dp(14), 0, dp(14), 0)
    }
    private val body = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10), 0, dp(10), 0)
    }
    private val replacement = field("Replace with", "search_replace")
    private val include = field("Files to include, such as *.kt, src/", "search_include")
    private val exclude = field("Files to leave out", "search_exclude")
    private val undo = button("Undo last replace") { onUndo() }

    init {
        body.addView(include, row())
        body.addView(exclude, row())
        body.addView(replacement, row())
        val buttons = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(button("Preview replace") { onPreview() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        buttons.addView(undo, LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(8) })
        body.addView(buttons, row())
        header.setOnClickListener { setOpen(body.visibility != View.VISIBLE) }
        view.addView(header)
        view.addView(body)
        setOpen(prefs.getBoolean(KEY_OPEN, false))
    }

    val replaceText: String get() = replacement.text.toString()

    /** The filter for the include and leave out boxes. Throws [PathFilterException]. */
    fun filter(): PathFilter = PathFilter.parse(include.text.toString(), exclude.text.toString())

    fun setUndoAvailable(on: Boolean) {
        undo.isEnabled = on
        undo.alpha = if (on) 1f else 0.5f
    }

    /** Unfolds the section and puts the cursor in "Replace with". */
    fun focusReplace() {
        setOpen(true)
        replacement.post { replacement.requestFocus() }
    }

    /** Keeps what is in the fields for the next time. */
    fun save() {
        prefs.edit()
            .putString("search_replace", replacement.text.toString())
            .putString("search_include", include.text.toString())
            .putString("search_exclude", exclude.text.toString())
            .apply()
    }

    private fun setOpen(open: Boolean) {
        body.visibility = if (open) View.VISIBLE else View.GONE
        header.text = if (open) "▾ Replace and filters" else "▸ Replace and filters"
        prefs.edit().putBoolean(KEY_OPEN, open).apply()
    }

    private fun field(label: String, key: String) = EditText(activity).apply {
        hint = label
        contentDescription = label
        setText(prefs.getString(key, ""))
        setHintTextColor(palette.muted)
        setTextColor(palette.text)
        textSize = 14f
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        background = AppTheme.rounded(activity, palette.background, 10f, palette.outline)
        backgroundTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(palette.accent, palette.outline),
        )
        minHeight = dp(48)
        setPadding(dp(10), 0, dp(10), 0)
    }

    private fun button(label: String, tap: () -> Unit) = Button(activity).apply {
        text = label
        textSize = 13f
        AppTheme.button(activity, this, palette)
        setOnClickListener { tap() }
    }

    private fun row() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { bottomMargin = dp(6) }

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private companion object {
        const val KEY_OPEN = "search_more"
    }
}
