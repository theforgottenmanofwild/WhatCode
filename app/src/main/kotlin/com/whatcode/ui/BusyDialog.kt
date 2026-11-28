package com.whatcode.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.os.Handler
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.app.AlertDialog
import com.whatcode.files.IoPlan
import com.whatcode.files.JobProgress

/**
 * A box with a message, a bar and, if [onCancel] is given, a Cancel button, for a job that runs in the background.
 * It shows only after [IoPlan.SHOW_AFTER_MS], so a job that ends at once never flashes it. Every method is for the
 * main thread. The box cannot be dismissed by touching outside it or by Back, only by Cancel, by Hide or when the job
 * ends.
 *
 * [watch] hands it a [JobProgress] to follow: it then shows the name of what the job is at, the bar and the amount
 * done, and looks at it a few times a second, so a job that reports very often never floods the screen. With
 * [withHide] it also has a "Keep the screen from turning off" box and a Hide button (the job goes on and the box does
 * not come back; whoever started the job says when it is done).
 */
internal class BusyDialog(
    private val activity: Activity,
    private val handler: Handler,
    private val title: String,
    private val onCancel: (() -> Unit)?,
) {
    private var longJob = false

    /** Gives the box a Hide button and a "Keep the screen from turning off" choice. Call before [start]. */
    fun withHide(): BusyDialog {
        longJob = true
        return this
    }

    private val palette = AppTheme.palette(activity)
    private val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100
        isIndeterminate = true
        progressTintList = ColorStateList.valueOf(palette.accent)
        indeterminateTintList = ColorStateList.valueOf(palette.accent)
    }
    private val current = TextView(activity).apply {
        setTextColor(palette.text)
        textSize = 14f
        gravity = Gravity.START
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.MIDDLE
        visibility = android.view.View.GONE
    }
    private val detail = TextView(activity).apply {
        setTextColor(palette.muted)
        textSize = 13f
        gravity = Gravity.START
    }
    private var dialog: AlertDialog? = null
    private var ended = false
    private var hidden = false
    private var keepAwake = false
    private var watched: JobProgress? = null
    private val showTask = Runnable { if (!ended && !hidden) show() }
    private val pollTask = object : Runnable {
        override fun run() {
            if (ended) return
            watched?.let { pull(it) }
            handler.postDelayed(this, POLL_MS)
        }
    }

    /** Starts the wait before the box shows. */
    fun start() {
        handler.postDelayed(showTask, IoPlan.SHOW_AFTER_MS)
        if (watched != null) handler.post(pollTask)
    }

    /** Follows [progress] for as long as the box lives. Call before [start]. */
    fun watch(progress: JobProgress) {
        watched = progress
        current.visibility = android.view.View.VISIBLE
        pull(progress)
    }

    private fun pull(progress: JobProgress) {
        val pct = progress.percent()
        bar.isIndeterminate = pct < 0
        if (pct >= 0) bar.progress = pct
        detail.text = progress.describe()
        current.text = progress.current
    }

    private fun show() {
        if (activity.isFinishing || activity.isDestroyed) return
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(current, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = pad / 2 })
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(detail, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = pad / 2 })
        }
        if (longJob) {
            body.addView(
                CheckBox(activity).apply {
                    text = "Keep the screen from turning off"
                    setTextColor(palette.text)
                    buttonTintList = ColorStateList.valueOf(palette.accent)
                    textSize = 14f
                    isChecked = keepAwake
                    setOnCheckedChangeListener { _, on ->
                        keepAwake = on
                        body.keepScreenOn = on
                    }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = pad / 2 },
            )
        }
        body.keepScreenOn = keepAwake
        val b = AppTheme.dialogBuilder(activity).setTitle(title).setView(body).setCancelable(false)
        if (onCancel != null) b.setNegativeButton("Cancel") { _, _ -> onCancel.invoke() }
        if (longJob) b.setPositiveButton("Hide") { _, _ -> hidden = true }
        dialog = b.show().also { AppTheme.styleDialog(it, activity) }
    }

    /** Moves the bar to [done] of [total] and says so. A [total] that is not known leaves the bar moving. */
    fun update(done: Long, total: Long) {
        val pct = IoPlan.percent(done, total)
        bar.isIndeterminate = pct < 0
        if (pct >= 0) bar.progress = pct
        detail.text = IoPlan.describe(done, total)
    }

    /** Takes the box away, or stops it from ever showing. */
    fun end() {
        ended = true
        handler.removeCallbacks(showTask)
        handler.removeCallbacks(pollTask)
        runCatching { dialog?.dismiss() }
        dialog = null
    }

    private companion object {
        const val POLL_MS = 120L
    }
}
