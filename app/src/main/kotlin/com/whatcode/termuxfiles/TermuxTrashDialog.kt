package com.whatcode.termuxfiles

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.whatcode.explorer.logic.ExplorerFormat
import com.whatcode.terminal.FsClash
import com.whatcode.terminal.FsClient
import com.whatcode.terminal.FsFailure
import com.whatcode.terminal.FsResult
import com.whatcode.terminal.FsTrashItem
import com.whatcode.ui.AppTheme

/**
 * The Trash of Termux's files as a box with a list: what was deleted, from where and when. A tap on an item offers
 * Restore (it goes back where it was; both are kept when the name is taken again) and Delete for good; Empty Trash
 * removes everything. [changed] is called after something was put back, so the folder showing can be read again.
 */
internal class TermuxTrashDialog(
    private val activity: Activity,
    private val palette: AppTheme.Palette,
    private val font: Typeface,
    private val client: FsClient,
    private val post: (() -> Unit) -> Unit,
    private val changed: () -> Unit,
) {
    private val items = ArrayList<FsTrashItem>()
    private var dialog: AlertDialog? = null
    private var loading = true
    private var problem: String? = null

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private val empty = TextView(activity).apply {
        setTextColor(palette.muted)
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding(dp(20), dp(40), dp(20), dp(40))
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val item = items[position]
            val line = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(10), dp(20), dp(10))
            }
            line.addView(TextView(activity).apply {
                text = if (item.isDir) item.name + "/" else item.name
                typeface = font
                setTextColor(palette.text)
                textSize = 14f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
            })
            val date = ExplorerFormat.date(
                item.deleted, System.currentTimeMillis(), ExplorerFormat.DateStyle.RELATIVE,
                android.text.format.DateFormat.is24HourFormat(activity),
            )
            val detail = listOf(TermuxTrash.from(item), date).filter { it.isNotEmpty() }.joinToString("  \u00B7  ")
            if (detail.isNotEmpty()) {
                line.addView(TextView(activity).apply {
                    text = detail
                    setTextColor(palette.muted)
                    textSize = 11f
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                })
            }
            return line
        }
    }

    private val list = ListView(activity).apply {
        divider = null
        adapter = this@TermuxTrashDialog.adapter
        setOnItemClickListener { _, v, position, _ -> items.getOrNull(position)?.let { menu(it, v) } }
    }

    fun show() {
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        box.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320)))
        box.addView(empty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320)))
        val d = AppTheme.dialogBuilder(activity)
            .setTitle("Trash")
            .setView(box)
            .setPositiveButton("Close", null)
            .setNeutralButton("Empty Trash", null)
            .create()
        d.show()
        AppTheme.styleDialog(d, activity)
        // Empty Trash asks first, so it must not close the box by itself.
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { askEmpty() }
        dialog = d
        render()
        load()
    }

    private fun render() {
        val d = dialog ?: return
        val showList = items.isNotEmpty()
        list.visibility = if (showList) View.VISIBLE else View.GONE
        empty.visibility = if (showList) View.GONE else View.VISIBLE
        empty.text = when {
            loading -> "Reading the Trash\u2026"
            problem != null -> problem
            else -> "The Trash is empty."
        }
        d.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled = showList
        adapter.notifyDataSetChanged()
    }

    private fun load() {
        loading = true
        problem = null
        render()
        client.trashList { result ->
            post {
                loading = false
                items.clear()
                when (result) {
                    is FsResult.Ok -> items.addAll(result.value.items)
                    is FsResult.Failed -> problem = result.failure.words()
                }
                render()
            }
        }
    }

    private fun menu(item: FsTrashItem, anchor: View) {
        val popup = AppTheme.popup(activity, anchor, Gravity.END)
        popup.menu.add(0, 1, 0, "Restore")
        popup.menu.add(0, 2, 1, "Delete for good")
        popup.setOnMenuItemClickListener { picked ->
            if (picked.itemId == 1) restore(item) else askDelete(item)
            true
        }
        popup.show()
    }

    private fun restore(item: FsTrashItem) {
        client.restore(item.id, "", FsClash.KEEP_BOTH) { result ->
            post {
                if (result is FsResult.Failed) say("Not put back", result.failure) else changed()
                load()
            }
        }
    }

    private fun askDelete(item: FsTrashItem) {
        AppTheme.dialogBuilder(activity)
            .setTitle("Delete ${item.name} for good?")
            .setMessage("It cannot be put back.")
            .setPositiveButton("Delete") { _, _ -> remove(item.id) }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun askEmpty() {
        if (items.isEmpty()) return
        AppTheme.dialogBuilder(activity)
            .setTitle("Empty the Trash?")
            .setMessage(TermuxTrash.emptyQuestion(items.size) + " It cannot be put back.")
            .setPositiveButton("Empty Trash") { _, _ -> remove("") }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    /** Removes one item for good, or with an empty [id] everything. */
    private fun remove(id: String) {
        client.trashDelete(id) { result ->
            post {
                if (result is FsResult.Failed) say("Not deleted", result.failure)
                load()
            }
        }
    }

    private fun say(title: String, failure: FsFailure) {
        if (activity.isFinishing || activity.isDestroyed) return
        AppTheme.dialogBuilder(activity)
            .setTitle(title)
            .setMessage(failure.words())
            .setPositiveButton("OK", null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }
}
