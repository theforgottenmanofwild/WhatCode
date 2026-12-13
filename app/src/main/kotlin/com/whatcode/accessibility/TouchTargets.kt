package com.whatcode.accessibility

import android.view.View
import android.view.ViewGroup
import java.util.Collections
import java.util.WeakHashMap

/**
 * Makes everything that can be tapped in a window at least 48dp on each side, and the fixed-height bars that hold such
 * things tall enough for them. Watching a window does it again after each layout, so rows made later are covered too.
 */
object TouchTargets {

    private val watched: MutableSet<View> = Collections.newSetFromMap(WeakHashMap())

    /** Fits [root] now and after every later layout of it. */
    fun watch(root: View) {
        if (!watched.add(root)) return
        root.viewTreeObserver.addOnGlobalLayoutListener { fit(root) }
        fit(root)
    }

    fun fit(root: View) {
        val min = (AccessibilityText.MIN_TARGET_DP * root.resources.displayMetrics.density + 0.5f).toInt()
        walk(root, min)
    }

    /** True when [view] or something in it can be tapped. */
    private fun walk(view: View, min: Int): Boolean {
        if (view.visibility != View.VISIBLE) return false
        val self = view.isClickable || view.isLongClickable
        var inside = false
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) if (walk(view.getChildAt(i), min)) inside = true
        }
        if (!self && !inside) return false
        val params = view.layoutParams
        if (params != null) {
            val height = AccessibilityText.grown(params.height, min)
            val width = if (self) AccessibilityText.grown(params.width, min) else params.width
            if (height != params.height || width != params.width) {
                params.height = height
                params.width = width
                view.layoutParams = params
            }
            if (self) {
                if (params.height == ViewGroup.LayoutParams.WRAP_CONTENT && view.minimumHeight < min) view.minimumHeight = min
                if (params.width == ViewGroup.LayoutParams.WRAP_CONTENT && view.minimumWidth < min) view.minimumWidth = min
            }
        }
        return true
    }
}
