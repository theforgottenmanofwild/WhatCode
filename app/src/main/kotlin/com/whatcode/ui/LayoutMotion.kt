package com.whatcode.ui

import android.animation.ValueAnimator
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.View
import android.view.ViewGroup

/** Animates a change of layout, such as a pane opening beside the editor. */
object LayoutMotion {

    /** Shows [view], or hides it. A view that was not showing fades in. */
    fun reveal(view: View, shown: Boolean) {
        val appearing = shown && view.visibility != View.VISIBLE
        view.visibility = if (shown) View.VISIBLE else View.GONE
        if (!appearing) return
        view.animate().cancel()
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(FADE_MS).start()
    }

    private const val FADE_MS = 120L

    /** Call just before changing what is in [root]. Does nothing while the person has animations turned off. */
    fun animateNext(root: ViewGroup?) {
        if (root == null || !root.isLaidOut || !ValueAnimator.areAnimatorsEnabled()) return
        val transition = AutoTransition()
            .setOrdering(TransitionSet.ORDERING_TOGETHER)
            .setDuration(150)
        TransitionManager.beginDelayedTransition(root, transition)
    }
}
