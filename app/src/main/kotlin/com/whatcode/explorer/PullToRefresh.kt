package com.whatcode.explorer

import android.app.Activity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.AbsListView
import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks

/**
 * Pull to refresh for the explorer's list, without taking any touch away from it: it only watches. A drag down that
 * starts while the list is at its top goes through [State.PULLING] to [State.READY] once it is long enough, and
 * letting go then calls [onState] with [State.REFRESHING]; [done] puts it back to [State.IDLE].
 */
internal class PullToRefresh(activity: Activity, private val onState: (State) -> Unit) {

    enum class State { IDLE, PULLING, READY, REFRESHING }

    private val density = activity.resources.displayMetrics.density
    private val tweaks = TweakSettings(activity)
    private var start = 0f
    private var far = 0f

    private var downY = -1f
    private var state = State.IDLE

    private fun set(value: State) {
        if (value == state) return
        state = value
        onState(value)
    }

    fun onTouch(list: AbsListView, event: MotionEvent) {
        if (state == State.REFRESHING) return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                start = tweaks[Tweaks.PULL_START] * density
                far = tweaks[Tweaks.PULL_FAR] * density
                downY = if (list.canScrollVertically(-1)) -1f else event.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (downY < 0) return
                if (list.canScrollVertically(-1)) {
                    downY = -1f
                    set(State.IDLE)
                    return
                }
                val pulled = event.y - downY
                val wasReady = state == State.READY
                set(
                    when {
                        pulled >= far -> State.READY
                        pulled >= start -> State.PULLING
                        else -> State.IDLE
                    }
                )
                if (!wasReady && state == State.READY) list.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            }
            MotionEvent.ACTION_UP -> {
                val ready = state == State.READY
                downY = -1f
                set(if (ready) State.REFRESHING else State.IDLE)
            }
            MotionEvent.ACTION_CANCEL -> {
                downY = -1f
                set(State.IDLE)
            }
        }
    }

    /** The folder was read again (or something else read it): the line at the top goes away. */
    fun done() = set(State.IDLE)
}
