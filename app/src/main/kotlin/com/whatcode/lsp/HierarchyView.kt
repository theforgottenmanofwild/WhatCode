package com.whatcode.lsp

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.text.Spannable
import android.text.SpannableString
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.whatcode.ui.AppTheme
import java.util.concurrent.Executors

/**
 * The screen of a call hierarchy (who calls a function, and what it calls) or of a type hierarchy (the parents and the
 * children of a class): a tree in a dialog that grows as it is tapped. The tree itself and its guards are [HierarchyTree]
 * (plain code, unit tested); this class only draws it and asks the server, one entry at a time, on a thread of its own.
 *
 * A tap on a name opens or closes what is below it; the server is asked the first time. **Open** at the end of a line goes
 * to that entry in the code and closes the screen. Two buttons above the tree switch the way it is read (callers or what
 * is called, parents or children), and each way keeps the part of the tree that was opened. An entry that is the same as
 * one above it, or that is too far down, is shown with what is the matter instead of being opened. A server that refuses,
 * is slow or is gone is written on the line of the entry, and a tap on it asks again.
 *
 * Every line and both buttons are at least 48dp high. Nothing needs hover, and the keyboard is never asked for.
 */
internal class HierarchyView(
    private val context: Context,
    private val handler: Handler,
    private val ui: LspUiSettings,
    private val root: HierarchyItem,
    private val types: Boolean,
    /** The folder open in the editor, to write the paths of the files from. */
    private val workspace: () -> String?,
    /** Called, on the main thread, with the entry whose Open was tapped, after the screen is closed. */
    private val onOpen: (HierarchyItem) -> Unit,
) {
    private var dialog: AlertDialog? = null
    private val ways = if (types) listOf(HierarchyWay.PARENTS, HierarchyWay.CHILDREN) else listOf(HierarchyWay.CALLERS, HierarchyWay.CALLEES)
    private val trees = HashMap<HierarchyWay, HierarchyTree>()
    private var way = ways[0]
    private var rows: List<HierarchyTree.Row> = emptyList()

    /** What a tap said that is shown instead of the usual line under the buttons, until the next tap. */
    private var note: String? = null

    private lateinit var status: TextView
    private lateinit var adapter: BaseAdapter
    private lateinit var tabs: List<TextView>

    private val tree: HierarchyTree get() = treeFor(way)

    private fun treeFor(w: HierarchyWay): HierarchyTree = trees.getOrPut(w) {
        HierarchyTree(root, w, ui.hierarchyDepth, ui.hierarchyMax).also {
            // The first entry is asked about at once, so the tree has something to show.
            it.start()
            load(it, it.root)
        }
    }

    fun show() {
        val palette = AppTheme.palette(context)
        val metrics = context.resources.displayMetrics
        fun dp(v: Int) = (v * metrics.density).toInt()

        status = TextView(context).apply {
            setTextColor(palette.muted)
            textSize = 13f
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        val bar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        tabs = ways.map { w ->
            TextView(context).apply {
                text = w.label
                textSize = 15f
                gravity = Gravity.CENTER
                minHeight = dp(MIN_ROW_DP)
                setOnClickListener { switchTo(w) }
            }
        }
        for (t in tabs) bar.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        adapter = object : BaseAdapter() {
            override fun getCount() = rows.size
            override fun getItem(i: Int) = rows[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getViewTypeCount() = 2
            override fun getItemViewType(i: Int) = if (rows[i].more > 0) 1 else 0
            override fun getView(i: Int, convert: View?, parent: ViewGroup?): View = rowView(rows[i], convert, palette) { dp(it) }
        }
        val list = ListView(context).apply {
            this.adapter = this@HierarchyView.adapter
            divider = null
            setOnItemClickListener { _, _, i, _ -> rows.getOrNull(i)?.let { tapped(it) } }
        }
        val frame = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), 0)
        }
        frame.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        frame.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // No keyboard is up here, so the tree may take most of the screen.
        val tall = minOf(dp(520), metrics.heightPixels * 62 / 100)
        frame.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, tall))
        val d = AppTheme.dialogBuilder(context)
            .setTitle(if (types) "Type hierarchy" else "Call hierarchy")
            .setView(frame)
            .setNegativeButton("Close", null)
            .create()
        d.setOnDismissListener { dialog = null }
        dialog = d
        refresh()
        d.show()
        AppTheme.styleDialog(d, context)
    }

    /** Closes the screen, if it is showing (the editor is being left). */
    fun dismiss() {
        dialog?.dismiss()
    }

    private fun switchTo(w: HierarchyWay) {
        if (w == way) return
        way = w
        note = null
        refresh()
    }

    private fun tapped(row: HierarchyTree.Row) {
        if (row.more > 0) return
        val node = row.node
        val t = tree
        note = null
        when (t.toggle(node)) {
            HierarchyTree.Toggle.LOAD -> load(t, node)
            HierarchyTree.Toggle.CHANGED -> {}
            HierarchyTree.Toggle.NOTHING -> note = when {
                node.recursive -> "${node.item.name} is already above, so it is not opened again."
                node.depth >= t.maxDepth -> "${t.maxDepth} levels is as far as it goes (Settings > Language servers > Editing)."
                else -> null
            }
        }
        refresh()
    }

    /** Asks the server about [node] away from the main thread; the answer is put into [t] on the main thread, if the screen is still up. */
    private fun load(t: HierarchyTree, node: HierarchyNode) {
        val owner = node.item.owner
        LOADER.execute {
            var edges: List<HierarchyEdge>? = null
            var why: String? = null
            try {
                if (owner == null) throw LspException("The server is not connected.")
                edges = when (t.way) {
                    HierarchyWay.CALLERS -> owner.calls(node.item, incoming = true)
                    HierarchyWay.CALLEES -> owner.calls(node.item, incoming = false)
                    HierarchyWay.PARENTS -> owner.types(node.item, supertypes = true)
                    HierarchyWay.CHILDREN -> owner.types(node.item, supertypes = false)
                }
            } catch (e: Exception) {
                why = Hierarchies.explain(e)
            }
            handler.post {
                if (trees[t.way] !== t) return@post
                if (edges != null) t.loaded(node, edges) else t.failed(node, why ?: "The server did not answer")
                if (dialog?.isShowing == true) refresh()
            }
        }
    }

    private fun refresh() {
        val palette = AppTheme.palette(context)
        rows = tree.rows()
        adapter.notifyDataSetChanged()
        for ((i, t) in tabs.withIndex()) {
            val on = ways[i] == way
            t.setTextColor(if (on) palette.accent else palette.muted)
            t.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
        }
        val r = tree.root
        status.text = note ?: when {
            r.state == HierarchyNode.State.LOADING -> "Asking the server\u2026"
            r.state == HierarchyNode.State.FAILED -> (r.failure ?: "No answer") + ". Tap the first line to try again."
            r.state == HierarchyNode.State.LOADED && r.children.isEmpty() -> way.nothing
            else -> START_HINT
        }
    }

    private fun rowView(row: HierarchyTree.Row, convert: View?, palette: AppTheme.Palette, dp: (Int) -> Int): View {
        val t = tree
        val node = row.node
        val indent = dp(8 + Hierarchies.INDENT_DP * minOf(node.depth, Hierarchies.MAX_INDENT_LEVELS))
        if (row.more > 0) {
            val note = (convert as? TextView) ?: TextView(context).apply {
                setTextColor(palette.muted)
                textSize = 13f
                minHeight = dp(MIN_ROW_DP)
                gravity = Gravity.CENTER_VERTICAL
            }
            note.setPadding(indent + dp(MARKER_DP), dp(4), dp(8), dp(4))
            note.text = Hierarchies.moreNote(row.more)
            return note
        }
        val line = (convert as? LinearLayout) ?: LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(MIN_ROW_DP)
            addView(TextView(context).apply {
                tag = "marker"
                gravity = Gravity.CENTER
                textSize = 16f
                setTextColor(palette.accent)
            }, LinearLayout.LayoutParams(dp(MARKER_DP), dp(MIN_ROW_DP)))
            addView(TextView(context).apply {
                tag = "text"
                textSize = 15f
                maxLines = 4
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(6), dp(4), dp(6))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(context).apply {
                tag = "open"
                text = "Open"
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(palette.accent)
                minWidth = dp(OPEN_DP)
                minHeight = dp(MIN_ROW_DP)
                // The tap on it is its own, so the line itself still opens and closes.
                isFocusable = false
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        line.setPadding(indent, 0, 0, 0)
        val marker = line.findViewWithTag<TextView>("marker")
        val text = line.findViewWithTag<TextView>("text")
        val open = line.findViewWithTag<TextView>("open")
        marker.text = Hierarchies.marker(t, node)
        val title = Hierarchies.title(node.item)
        val full = title + "\n" + Hierarchies.where(node, workspace(), t.maxDepth)
        val out = SpannableString(full)
        out.setSpan(RelativeSizeSpan(0.85f), title.length + 1, full.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        out.setSpan(ForegroundColorSpan(palette.muted), title.length + 1, full.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (node.item.deprecated) out.setSpan(StrikethroughSpan(), 0, node.item.name.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setTextColor(if (node.recursive) palette.muted else palette.text)
        text.text = out
        open.contentDescription = "Open ${node.item.name} in the code"
        open.setOnClickListener {
            dialog?.dismiss()
            onOpen(node.item)
        }
        return line
    }

    private companion object {
        const val MIN_ROW_DP = 48
        const val MARKER_DP = 28
        const val OPEN_DP = 56
        const val START_HINT = "Tap a name to open what is below it. Open goes to it in the code."

        /** Two threads: a slow server does not hold up the answers of another. */
        val LOADER = Executors.newFixedThreadPool(2) { r -> Thread(r, "lsp-hierarchy").apply { isDaemon = true } }
    }
}
