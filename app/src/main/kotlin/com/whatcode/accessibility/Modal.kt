package com.whatcode.accessibility

import android.view.View
import android.view.ViewGroup

/** Keeps a screen reader out of what lies behind a panel that covers it. */
object Modal {
    fun cover(panel: View, covering: Boolean) {
        val parent = panel.parent as? ViewGroup ?: return
        for (i in 0 until parent.childCount) {
            val other = parent.getChildAt(i)
            if (other === panel) continue
            other.importantForAccessibility =
                if (covering) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
    }
}
