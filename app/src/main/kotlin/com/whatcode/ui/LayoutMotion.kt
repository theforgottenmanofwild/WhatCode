package com.whatcode.ui

import android.animation.ValueAnimator
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.ViewGroup

/** Animates a change of layout, such as a pane opening beside the editor. */
object LayoutMotion {

    /** Call just before changing what is in [root]. Does nothing while the person has animations turned off. */
    fun animateNext(root: ViewGroup?) {
        if (root == null || !root.isLaidOut || !ValueAnimator.areAnimatorsEnabled()) return
        val transition = AutoTransition()
            .setOrdering(TransitionSet.ORDERING_TOGETHER)
            .setDuration(150)
        TransitionManager.beginDelayedTransition(root, transition)
    }
}
