package com.whatcode.ui

import android.content.Context
import android.view.MotionEvent
import android.widget.ScrollView

/** A scrolling box that grows with its content up to [maxHeight] pixels, and scrolls by itself inside a longer page. */
class CappedScrollView(context: Context, private val maxHeight: Int) : ScrollView(context) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST))
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && (canScrollVertically(1) || canScrollVertically(-1))) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return super.onInterceptTouchEvent(event)
    }
}
