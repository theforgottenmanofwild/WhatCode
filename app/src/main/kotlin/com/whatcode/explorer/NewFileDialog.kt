package com.whatcode.explorer

import android.app.Activity
import android.graphics.Typeface
import android.text.InputType
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.explorer.logic.FileTemplates
import com.whatcode.files.FileNames
import com.whatcode.ui.AppTheme

/**
 * The New file box shared by the explorer and the Termux files screen: a template to start from and a name.
 * A name that can't be used is explained under the field and the box stays. [onChosen] gets the name and the
 * template picked; an empty template with no name typed is not accepted, the others fall back to their own name.
 */
internal fun askNewFile(
    activity: Activity,
    font: Typeface,
    palette: AppTheme.Palette,
    onChosen: (name: String, template: FileTemplates.Template) -> Unit,
) {
    fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()
    val templates = FileTemplates.ALL
    var chosenIdx = 0
    val input = EditText(activity).apply {
        hint = templates[0].defaultName
        typeface = font
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }
    val tplBtn = TextView(activity).apply {
        text = "Template: ${templates[0].label}  \u25BE"
        textSize = 13f
        setTextColor(palette.accent)
        setPadding(dp(4), dp(8), dp(4), dp(8))
    }
    tplBtn.setOnClickListener {
        val labels = templates.map { it.label }.toTypedArray()
        AppTheme.dialogBuilder(activity)
            .setTitle("Choose template")
            .setItems(labels) { _, which ->
                chosenIdx = which
                val tpl = templates[which]
                tplBtn.text = "Template: ${tpl.label}  \u25BE"
                if (input.text.isNullOrBlank() || templates.any { it.defaultName == input.text.toString().trim() }) {
                    input.setText(tpl.defaultName)
                    val dot = tpl.defaultName.lastIndexOf('.')
                    input.setSelection(0, if (dot > 0) dot else tpl.defaultName.length)
                }
                input.hint = tpl.defaultName
            }
            .show().also { AppTheme.styleDialog(it, activity) }
    }
    val box = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), 0)
        addView(tplBtn)
        addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    val dialog = AppTheme.dialogBuilder(activity)
        .setTitle("New file")
        .setView(box)
        .setPositiveButton("Create", null)
        .setNegativeButton("Cancel", null)
        .create()
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    dialog.show()
    AppTheme.styleDialog(dialog, activity)
    // The button must not close the box when the name is no good, so its click is set after show().
    dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val raw = input.text.toString().trim()
        val tpl = templates[chosenIdx]
        val name = raw.ifEmpty { if (tpl.id != "empty") tpl.defaultName else "" }
        val problem = FileNames.problem(name)
        if (problem != null) {
            input.error = problem
        } else {
            dialog.dismiss()
            onChosen(name, tpl)
        }
    }
    input.requestFocus()
}
