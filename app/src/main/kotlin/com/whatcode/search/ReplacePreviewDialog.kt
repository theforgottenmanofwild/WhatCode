package com.whatcode.search

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.StrikethroughSpan
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.ui.AppTheme

/**
 * The box that shows what a replace would change before anything is written: each file with its lines before and after,
 * each with a tick. Files are [add]ed as they are read; [ready] then lets the person go ahead. [onCancel] is called
 * when the box is closed without going ahead. [partial] says that the search did not list every match.
 */
internal class ReplacePreviewDialog(
    private val activity: Activity,
    title: String,
    partial: Boolean,
    private val onReplace: (List<ReplaceRunner.Item>) -> Unit,
    private val onCancel: () -> Unit,
) {
    private val palette = AppTheme.palette(activity)
    private val selection = ReplaceSelection()
    private val plans = ArrayList<FilePlan>()
    private val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val summary = text("Reading the files…", 13f, palette.muted)
    private var confirmed = false
    private var isReady = false
    private val dialog: AlertDialog

    init {
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), 0)
        }
        if (partial) body.addView(text("The search did not list every match. Only the lines shown here are changed.", 13f, palette.accent))
        body.addView(summary)
        val scroll = ScrollView(activity).apply { addView(list) }
        body.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        dialog = AppTheme.dialogBuilder(activity)
            .setTitle(title)
            .setView(body)
            .setPositiveButton("Replace") { _, _ ->
                confirmed = true
                onReplace(plans.filter { selection.anyOn(it.id) }.map { ReplaceRunner.Item(it, selection.lines(it.id)) })
            }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener { if (!confirmed) onCancel() }
            .create()
    }

    fun show() {
        dialog.show()
        AppTheme.styleDialog(dialog, activity)
        refresh()
    }

    fun dismiss() {
        runCatching { dialog.dismiss() }
    }

    fun add(plan: FilePlan) {
        list.addView(text(plan.path, 14f, palette.text).apply { setPadding(0, dp(12), 0, 0) })
        if (plan.problem != null) {
            list.addView(text("Left alone: ${plan.problem}", 12f, palette.muted))
            return
        }
        plans.add(plan)
        selection.add(plan.id, plan.changes.associate { it.line to it.count })
        val boxes = ArrayList<CheckBox>()
        val whole = tick("All ${ReplaceMessages.count(plan.changes.size, "line", "lines")}")
        list.addView(whole)
        whole.setOnClickListener {
            selection.setFile(plan.id, whole.isChecked)
            boxes.forEach { it.isChecked = whole.isChecked }
            refresh()
        }
        for (change in plan.changes) {
            val box = tick(diff(change)).apply {
                typeface = Typeface.MONOSPACE
                textSize = 12f
            }
            box.setOnClickListener {
                selection.set(plan.id, change.line, box.isChecked)
                whole.isChecked = selection.lines(plan.id).size == plan.changes.size
                refresh()
            }
            boxes.add(box)
            list.addView(box)
        }
        refresh()
    }

    /** Every file has been read. */
    fun ready() {
        isReady = true
        refresh()
    }

    private fun refresh() {
        val n = selection.matches
        summary.text = when {
            !isReady -> "Reading the files…"
            plans.isEmpty() -> "Nothing can be replaced."
            else -> "${ReplaceMessages.matches(n)} in ${ReplaceMessages.files(selection.files)} chosen."
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = isReady && n > 0
    }

    /** The line as it is, struck through at the match, and as it will be. */
    private fun diff(change: LineChange): CharSequence {
        val head = "${change.line}  "
        val before = change.before
        val after = change.after
        val s = SpannableString("$head${before.text}\n$head${after.text}")
        fun mark(start: Int, length: Int, span: Any) {
            if (length > 0 && start + length <= s.length) s.setSpan(span, start, start + length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        mark(head.length + before.textCol, before.textLen, StrikethroughSpan())
        mark(head.length * 2 + before.text.length + 1 + after.textCol, after.textLen, BackgroundColorSpan(palette.hit))
        return s
    }

    private fun tick(label: CharSequence) = CheckBox(activity).apply {
        text = label
        isChecked = true
        setTextColor(palette.text)
        textSize = 13f
        buttonTintList = ColorStateList.valueOf(palette.accent)
        minHeight = dp(48)
    }

    private fun text(value: String, size: Float, color: Int) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()
}
