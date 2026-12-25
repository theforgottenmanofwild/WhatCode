package com.whatcode

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.accessibility.AccessibilityText
import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons

/**
 * The tab bar under the top bar: one tab per open file, the showing one highlighted, a dot on those with unsaved
 * changes. It only shows while two or more files are open. Taps are reported by index through [onSelect], [onClose]
 * and (long press) [onMenu].
 */
internal class TabStrip(
    private val context: Context,
    private val palette: AppTheme.Palette,
    private val onSelect: (Int) -> Unit,
    private val onClose: (Int) -> Unit,
    private val onMenu: (Int, View) -> Unit,
    /** Show the bar with a single tab too. */
    private val always: Boolean = false,
) {
    /** What one tab shows. */
    class Label(val name: String, val modified: Boolean)

    private val colorBg get() = palette.background
    private val colorBar get() = palette.surface
    private val colorText get() = palette.text
    private val colorMuted get() = palette.muted
    private val colorAccent get() = palette.accent

    private val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

    val view = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        setBackgroundColor(colorBar)
        visibility = View.GONE
        addView(row)
    }

    private val tweaks = TweakSettings(context)

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    /** The views of one tab. They are kept and filled again, so a press or a scroll survives an edit. */
    private class Cell(val box: LinearLayout, val name: TextView, val close: View, val mark: View)

    private val cells = ArrayList<Cell>()

    /** Which tab the bar last scrolled to; it scrolls again only when this changes. */
    private var scrolledTo: String? = null

    /** Draws the bar for [labels], with the tab at [active] highlighted. */
    fun render(labels: List<Label>, active: Int) {
        val showOne = always || tweaks.on(Tweaks.TAB_ALWAYS)
        if (labels.isEmpty() || (labels.size < 2 && !showOne)) {
            view.visibility = View.GONE
            scrolledTo = null
            return
        }
        view.visibility = View.VISIBLE
        while (cells.size > labels.size) row.removeView(cells.removeAt(cells.lastIndex).box)
        while (cells.size < labels.size) addCell(cells.size)
        labels.forEachIndexed { i, label -> fill(cells[i], label, i, labels.size, i == active) }

        val target = "$active/${labels.size}/${labels.getOrNull(active)?.name}"
        if (target == scrolledTo) return
        scrolledTo = target
        view.post {
            val v = row.getChildAt(active) ?: return@post
            view.smoothScrollTo(maxOf(0, v.left - dp(48)), 0)
        }
    }

    /** Adds the tab at [index]. A tab stays at its place in the row, so its taps always report [index]. */
    private fun addCell(index: Int) {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val line = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val name = TextView(context).apply {
            typeface = Typeface.MONOSPACE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(4), 0)
            setOnClickListener { onSelect(index) }
            setOnLongClickListener {
                onMenu(index, this)
                true
            }
        }
        line.addView(name, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val close = Icons.button(context, Icon.CLOSE, "Close", colorMuted) { onClose(index) }
        line.addView(close, LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.MATCH_PARENT))
        box.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 0, 1f))
        val mark = View(context)
        box.addView(mark, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)))
        row.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        cells.add(Cell(box, name, close, mark))
    }

    private fun fill(cell: Cell, label: Label, index: Int, count: Int, isActive: Boolean) {
        cell.name.textSize = tweaks[Tweaks.TAB_TEXT].toFloat()
        cell.name.maxWidth = dp(tweaks[Tweaks.TAB_WIDTH])
        val mark = dp(tweaks[Tweaks.TAB_MARK])
        if (cell.mark.layoutParams.height != mark) {
            cell.mark.layoutParams = cell.mark.layoutParams.also { it.height = mark }
        }
        cell.box.setBackgroundColor(if (isActive) colorBg else colorBar)
        cell.mark.setBackgroundColor(if (isActive) colorAccent else colorBar)
        val text = (if (label.modified) "\u25CF " else "") + label.name
        // Setting the same text again would lay the row out again at every key.
        if (cell.name.text.toString() != text) cell.name.text = text
        cell.name.setTextColor(if (isActive) colorAccent else colorText)
        cell.name.contentDescription = AccessibilityText.tab(label.name, index, count, label.modified)
        cell.name.isSelected = isActive
        cell.close.contentDescription = "Close ${label.name}"
    }
}
