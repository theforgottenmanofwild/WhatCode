package com.whatcode.termuxfiles

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.explorer.ExplorerSettings
import com.whatcode.explorer.FileIcons
import com.whatcode.explorer.askName
import com.whatcode.explorer.askNewFile
import com.whatcode.explorer.logic.FileTemplates
import com.whatcode.explorer.logic.ExplorerFormat
import com.whatcode.explorer.logic.ExplorerSort
import com.whatcode.explorer.logic.RowMenu
import com.whatcode.terminal.FsClash
import com.whatcode.files.FolderEntry
import com.whatcode.terminal.FsClient
import com.whatcode.terminal.FsEntry
import com.whatcode.files.TextEncoding
import com.whatcode.terminal.FsFailure
import com.whatcode.terminal.FsFileBytes
import com.whatcode.terminal.FsSaved
import com.whatcode.terminal.FsInfo
import com.whatcode.terminal.FsListing
import com.whatcode.terminal.FsResult
import com.whatcode.terminal.FsTrashItem
import com.whatcode.terminal.TerminalHub
import com.whatcode.ui.AppTheme
import com.whatcode.ui.BusyDialog
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import com.whatcode.ui.VectorIcon
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The Termux files screen: the files and folders of Termux, which the terminal server there lists and changes over a
 * WebSocket (see [FsClient]). It shows the places Termux starts from, the path as steps to tap, and the folder as a
 * list; a tap opens a folder, or opens a file in a tab of the editor that saves back to Termux. A long press starts a
 * selection (or opens the row menu, as the explorer setting says); the menus make, rename, copy, move and delete
 * things, one or many; deleting moves them to a Trash in Termux's home folder.
 */
internal class TermuxFilesScreen(
    private val activity: Activity,
    private val palette: AppTheme.Palette,
    private val font: Typeface,
    private val host: Host,
) {
    /** What the screen asks of the screen it sits in. */
    interface Host {
        /** Opens the sidebar. */
        fun openMenu()

        /** Shows [content] as a read-only tab named [name] in the editor. */
        fun openText(name: String, content: String)

        /** Shows the file at [path] as [text] in a tab that can be edited and saved back; see [TermuxDocument.Ref]. */
        fun openFile(path: String, text: String, spec: TextEncoding.Spec, modified: Long)

        /** Makes the folder [path] of Termux the code editor's folder. */
        fun openFolderInEditor(path: String)

        /** Whether the terminal is on, so that "Open terminal here" is offered. */
        fun terminalOn(): Boolean

        /** Opens a terminal tab in the folder [path]. */
        fun openTerminalHere(path: String)

        /** Runs what is left of the Termux setup and starts the server, then calls [then]. */
        fun reconnectServer(then: () -> Unit)

        /** Replaces the server in Termux with the one this app ships (after asking, as it ends open terminal sessions). */
        fun updateServer(then: () -> Unit)
    }

    private val ui = Handler(Looper.getMainLooper())
    private val prefs = activity.getSharedPreferences("termux_files", Context.MODE_PRIVATE)
    private val client = FsClient({ TerminalHub.currentEndpoint() })

    private var visible = false
    private val explorerSettings = ExplorerSettings(activity)

    /** What waits to be pasted, and whether it is to be moved. */
    private class Clip(val paths: List<String>, val move: Boolean)

    /** What the Undo button would do. */
    private class Undo(val summary: String, val run: () -> Unit)

    private var clip: Clip? = null
    private var undo: Undo? = null

    /** What is picked in the selection, by path, in the order it was picked. Empty when nothing is selected. */
    private var selected: Set<String> = emptySet()

    /** Changes still running: the connection is not closed under them. */
    private var jobs = 0
    private var info: FsInfo? = null

    /** Counts the lists asked for, so that the answer to an old one never replaces a newer one. */
    private var generation = 0
    private var path = ""
    private val rows = ArrayList<Row>()
    private val byPath = HashMap<String, FsEntry>()
    private val scrollAt = HashMap<String, Int>()
    private var truncated = false

    private class Row(val name: String, val path: String, val isDir: Boolean, val up: Boolean)

    private var showHidden: Boolean
        get() = prefs.getBoolean("hidden", true)
        set(v) = prefs.edit().putBoolean("hidden", v).apply()
    private var sortKey: ExplorerSort.Key
        get() = runCatching { ExplorerSort.Key.valueOf(prefs.getString("sort", "NAME").orEmpty()) }.getOrDefault(ExplorerSort.Key.NAME)
        set(v) = prefs.edit().putString("sort", v.name).apply()
    private var descending: Boolean
        get() = prefs.getBoolean("descending", false)
        set(v) = prefs.edit().putBoolean("descending", v).apply()
    private var lastPath: String
        get() = prefs.getString("last", "").orEmpty()
        set(v) = prefs.edit().putString("last", v).apply()

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ the views

    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.background)
    }
    private val places = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
    private val crumbs = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
    private val crumbScroll = HorizontalScrollView(activity).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(crumbs)
    }
    private val list = ListView(activity).apply {
        divider = null
        setBackgroundColor(palette.background)
        selector = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
    }
    private val message = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(24), dp(24), dp(24), dp(24))
        setBackgroundColor(palette.background)
        visibility = View.GONE
    }
    private val status = TextView(activity).apply {
        setTextColor(palette.muted)
        textSize = 12f
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        setPadding(dp(14), 0, dp(14), 0)
        setBackgroundColor(palette.surface)
    }
    private val noteText = TextView(activity).apply {
        setTextColor(palette.text)
        textSize = 13f
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.MIDDLE
    }
    private val noteAction = chip("") {}.apply { setTextColor(palette.accent) }
    private val noteCancel = chip("") {}.apply { setTextColor(palette.muted) }
    private val note = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(palette.surface)
        setPadding(dp(14), 0, dp(4), 0)
        visibility = View.GONE
    }
    private lateinit var title: TextView

    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val line = convertView ?: newRow()
            bind(line, rows[position])
            return line
        }
    }

    init {
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        bar.addView(
            Icons.button(activity, Icon.MENU, "Sidebar", palette.text) { host.openMenu() },
            LinearLayout.LayoutParams(dp(44), dp(40)),
        )
        title = TextView(activity).apply {
            text = "Termux files"
            setTextColor(palette.accent)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(6), 0, 0, 0)
        }
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val more = TextView(activity).apply {
            text = "\u22EE"
            textSize = 22f
            setTextColor(palette.text)
            gravity = Gravity.CENTER
            contentDescription = "Termux files menu"
        }
        more.setOnClickListener { showMenu(more) }
        bar.addView(more, LinearLayout.LayoutParams(dp(44), dp(40)))
        view.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val placeScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(palette.surface)
            addView(places)
        }
        view.addView(placeScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)))
        crumbScroll.setBackgroundColor(palette.background)
        view.addView(crumbScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)))

        val middle = FrameLayout(activity)
        middle.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        middle.addView(message, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        view.addView(middle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        note.addView(noteText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        note.addView(noteAction, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)))
        note.addView(noteCancel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)))
        view.addView(note, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        view.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(28)))

        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> rows.getOrNull(position)?.let { tapped(it) } }
        list.setOnItemLongClickListener { _, v, position, _ ->
            val row = rows.getOrNull(position)
            if (row != null && !row.up) {
                if (explorerSettings.longPress == ExplorerSettings.LongPress.SELECT) toggle(row) else rowMenu(row, v)
            }
            row != null && !row.up
        }
        renderPlaces()
        renderCrumbs()
        status.text = ""
    }

    private fun chip(text: String, onClick: () -> Unit): TextView = TextView(activity).apply {
        this.text = text
        setTextColor(palette.text)
        textSize = 13f
        typeface = Typeface.MONOSPACE
        maxLines = 1
        gravity = Gravity.CENTER
        setPadding(dp(12), 0, dp(12), 0)
        background = AppTheme.pressable(activity, android.graphics.Color.TRANSPARENT, palette.ripple, 0f)
        setOnClickListener { onClick() }
    }

    private fun renderPlaces() {
        places.removeAllViews()
        val i = info ?: return
        val items = listOf("Home" to i.home, "Programs" to i.prefix, "Temp" to i.tmp, "Root" to "/").filter { it.second.isNotEmpty() }
        for ((label, target) in items) {
            places.addView(chip(label) { open(target) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    private fun renderCrumbs() {
        crumbs.removeAllViews()
        if (path.isEmpty()) return
        val steps = TermuxPaths.crumbs(path)
        steps.forEachIndexed { index, step ->
            val last = index == steps.lastIndex
            val c = chip(step.label) { if (!last) open(step.path) }
            c.setTextColor(if (last) palette.accent else palette.muted)
            if (index > 0) {
                crumbs.addView(
                    TextView(activity).apply {
                        text = "\u203A"
                        setTextColor(palette.muted)
                        gravity = Gravity.CENTER
                    },
                    LinearLayout.LayoutParams(dp(8), ViewGroup.LayoutParams.MATCH_PARENT),
                )
            }
            crumbs.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        crumbScroll.post { crumbScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private class Holder(val icon: ImageView, val name: TextView, val detail: TextView)

    private fun newRow(): View {
        val line = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(54)
            setPadding(dp(14), 0, dp(14), 0)
            background = AppTheme.pressable(activity, android.graphics.Color.TRANSPARENT, palette.ripple, 0f)
        }
        val icon = ImageView(activity)
        line.addView(icon, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(14) })
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val name = TextView(activity).apply {
            typeface = font
            setTextColor(palette.text)
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        val detail = TextView(activity).apply {
            setTextColor(palette.muted)
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        column.addView(name)
        column.addView(detail)
        line.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        line.tag = Holder(icon, name, detail)
        return line
    }

    private fun bind(line: View, row: Row) {
        val h = line.tag as Holder
        val entry = byPath[row.path]
        val size = dp(24)
        when {
            row.up || row.isDir -> {
                h.icon.setImageDrawable(VectorIcon(Icon.FOLDER, size))
                h.icon.setColorFilter(palette.accent)
            }
            else -> {
                h.icon.clearColorFilter()
                h.icon.setImageDrawable(FileIcons.drawable(row.name, size, palette.muted))
            }
        }
        line.background = AppTheme.pressable(
            activity,
            if (row.path in selected && !row.up) palette.accentSoft else android.graphics.Color.TRANSPARENT,
            palette.ripple, 0f,
        )
        h.name.text = if (row.up) ".." else row.name
        h.detail.text = if (row.up || entry == null) "" else detail(entry)
        h.detail.visibility = if (h.detail.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun detail(e: FsEntry): String {
        val parts = ArrayList<String>()
        if (e.isLink) parts.add("\u2192 " + (e.target ?: "?"))
        if (e.isFile) parts.add(ExplorerSort.sizeLabel(e.size))
        val date = ExplorerFormat.date(
            e.modified, System.currentTimeMillis(), ExplorerFormat.DateStyle.RELATIVE,
            android.text.format.DateFormat.is24HourFormat(activity),
        )
        if (date.isNotEmpty()) parts.add(date)
        if (e.mode.isNotEmpty()) parts.add(e.mode)
        return parts.joinToString("  \u00B7  ")
    }

    // ------------------------------------------------------------------ showing and hiding

    /** The screen came into view: connects, and shows the folder it was left in (the home folder the first time). */
    fun show() {
        visible = true
        if (info == null) start() else open(path.ifEmpty { lastPath.ifEmpty { info?.home.orEmpty() } })
    }

    /** The screen went out of view: the connection ends, so that the server is not kept busy for nothing. */
    fun hide() {
        visible = false
        generation++
        selected = emptySet()
        if (jobs == 0) client.close()
    }

    /** Goes up a folder. False at the top, or when no folder is showing, so that Back leaves the screen. */
    fun back(): Boolean {
        if (selected.isNotEmpty()) {
            clearSelection()
            return true
        }
        val up = if (path.isEmpty()) null else TermuxPaths.parent(path)
        if (up == null || list.visibility != View.VISIBLE) return false
        open(up)
        return true
    }

    private fun start() {
        val gen = ++generation
        showLoading("Connecting to Termux\u2026")
        client.info { result ->
            ui.post {
                if (gen != generation || !visible) return@post
                when (result) {
                    is FsResult.Failed -> failed(result.failure, "")
                    is FsResult.Ok -> {
                        info = result.value
                        renderPlaces()
                        open(lastPath.ifEmpty { result.value.home })
                    }
                }
            }
        }
    }

    private fun reload() {
        if (info == null) start() else open(path.ifEmpty { info?.home.orEmpty() })
    }

    // ------------------------------------------------------------------ folders

    private fun open(target: String) {
        if (path.isNotEmpty()) scrollAt[path] = list.firstVisiblePosition
        val gen = ++generation
        val firstLook = rows.isEmpty() && path.isEmpty()
        if (firstLook) showLoading("Opening\u2026")
        client.list(target) { result ->
            ui.post {
                if (gen != generation || !visible) return@post
                when (result) {
                    is FsResult.Ok -> shown(result.value)
                    is FsResult.Failed -> {
                        val f = result.failure
                        // A folder that cannot be opened leaves the one that shows; only a lost server replaces it.
                        if (path.isNotEmpty() && f.code != "offline" && f.code != "old") {
                            toast("$target: ${f.words()}")
                            showList()
                        } else {
                            failed(f, target)
                        }
                    }
                }
            }
        }
    }

    private fun shown(l: FsListing) {
        selected = TermuxMenu.kept(selected, sameFolder = l.path == path, listed = l.entries.mapTo(HashSet()) { TermuxPaths.child(l.path, it.name) })
        path = l.path
        lastPath = l.path
        truncated = l.truncated
        rows.clear()
        byPath.clear()
        val entries = l.entries.map { e ->
            val full = TermuxPaths.child(l.path, e.name)
            byPath[full] = e
            ExplorerSort.Entry(e.name, full, e.isDir, e.size, e.modified)
        }
        val up = TermuxPaths.parent(l.path)
        if (up != null) rows.add(Row("..", up, isDir = true, up = true))
        for (e in ExplorerSort.arrange(entries, sortKey, descending, showHidden)) rows.add(Row(e.name, e.path, e.isDir, up = false))
        adapter.notifyDataSetChanged()
        renderCrumbs()
        val shownCount = rows.count { !it.up }
        val hiddenCount = l.entries.size - shownCount
        status.text = buildString {
            append(ExplorerFormat.count(shownCount).ifEmpty { "0 items" })
            if (hiddenCount > 0) append("  \u00B7  $hiddenCount hidden")
            if (truncated) append("  \u00B7  only the first part is listed")
        }
        showList()
        list.setSelection(scrollAt[path] ?: 0)
        selectionChanged()
    }

    private fun showList() {
        message.visibility = View.GONE
        list.visibility = View.VISIBLE
    }

    private fun showLoading(text: String) = showMessage(text)

    private fun showMessage(text: String, vararg actions: Pair<String, () -> Unit>) {
        message.removeAllViews()
        message.addView(
            TextView(activity).apply {
                this.text = text
                setTextColor(palette.text)
                textSize = 14f
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        for ((label, run) in actions) {
            message.addView(
                TextView(activity).apply {
                    this.text = label
                    setTextColor(palette.accent)
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    background = AppTheme.pressable(activity, android.graphics.Color.TRANSPARENT, palette.ripple, 8f)
                    setOnClickListener { run() }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply {
                    topMargin = dp(10)
                    gravity = Gravity.CENTER_HORIZONTAL
                },
            )
        }
        list.visibility = View.GONE
        message.visibility = View.VISIBLE
    }

    /** The server cannot show this: says why, and offers what may fix it. */
    private fun failed(f: FsFailure, target: String) {
        val where = if (target.isNotEmpty() && f.code != "offline" && f.code != "old") "$target\n\n" else ""
        when (f.code) {
            "old" -> showMessage(
                f.words() + "\n\nUpdating replaces it with this app's version and ends the terminal sessions that are open.",
                "Update the server" to { host.updateServer { info = null; start() } },
            )
            "offline" -> showMessage(
                f.words() + "\n\nTermux has to be installed and set up for the terminal.",
                "Try again" to { host.reconnectServer { info = null; start() } },
            )
            else -> showMessage(where + f.words(), "Try again" to { reload() })
        }
    }

    // ------------------------------------------------------------------ taps and menus

    private fun tapped(row: Row) {
        if (selected.isNotEmpty() && !row.up) {
            toggle(row)
            return
        }
        if (row.isDir) {
            open(row.path)
            return
        }
        val entry = byPath[row.path] ?: return
        when {
            entry.isLink && entry.targetKind == "missing" -> toast("This link points to nothing")
            !entry.isFile -> toast("This is not a regular file, so it cannot be shown")
            entry.size > TermuxPaths.TEXT_LIMIT -> askPart(row, entry)
            else -> read(row)
        }
    }

    private fun askPart(row: Row, entry: FsEntry) {
        val limit = ExplorerSort.sizeLabel(TermuxPaths.TEXT_LIMIT)
        AppTheme.dialogBuilder(activity)
            .setTitle(row.name)
            .setMessage("This file is ${ExplorerSort.sizeLabel(entry.size)}. Show the first $limit of it?")
            .setPositiveButton("Show") { _, _ -> read(row) }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun read(row: Row) {
        val cancelled = AtomicBoolean(false)
        val busy = BusyDialog(activity, ui, "Opening ${row.name}", onCancel = { cancelled.set(true) })
        busy.start()
        client.read(row.path, TermuxPaths.TEXT_LIMIT, cancelled) { result ->
            ui.post {
                busy.end()
                if (cancelled.get() || activity.isFinishing || activity.isDestroyed) return@post
                when (result) {
                    is FsResult.Failed -> {
                        val f = result.failure
                        if (f.code == "offline" || f.code == "old") failed(f, row.path) else notice(row.name, f.words())
                    }
                    is FsResult.Ok -> {
                        val file = result.value
                        when (val opened = TermuxDocument.open(file)) {
                            is TermuxDocument.Opened.Binary ->
                                notice(row.name, "This looks like a binary file (${ExplorerSort.sizeLabel(file.size)}), not text, so it is not shown.")
                            is TermuxDocument.Opened.ReadOnly -> {
                                host.openText(row.name, opened.text)
                                toast(readOnlyWords(opened))
                            }
                            is TermuxDocument.Opened.Editable -> {
                                host.openFile(row.path, opened.text, opened.spec, file.modified)
                                if (opened.invalidUtf8) toast("Not valid UTF-8; opened as ${opened.spec.label}.")
                            }
                        }
                    }
                }
            }
        }
    }

    /** Why a file is shown but cannot be edited. */
    private fun readOnlyWords(o: TermuxDocument.Opened.ReadOnly): String = when (o.reason) {
        TermuxDocument.Reason.PARTIAL ->
            "Showing the first ${ExplorerSort.sizeLabel(o.shown)} of ${ExplorerSort.sizeLabel(o.size)}. It is read-only, as saving would cut the rest off."
        TermuxDocument.Reason.NOT_EXACT ->
            "Read-only: some of its bytes are not text in any encoding the editor knows, so saving would change them."
    }

    /**
     * Saves [data] over the file at [path] for the editor (see [FsClient.save]). The connection is kept open until it
     * is done even if this screen is not showing.
     */
    fun saveFile(path: String, data: ByteArray, expect: Long, cancelled: AtomicBoolean, done: (FsResult<FsSaved>) -> Unit) {
        jobs++
        client.save(path, data, expect, cancelled) { result ->
            ui.post {
                jobs--
                if (!visible && jobs == 0) client.close()
                done(result)
            }
        }
    }

    /**
     * Lists the folder [path] for the editor's sidebar. It waits for the answer, so call it off the main thread. A
     * folder that cannot be read is thrown as an [java.io.IOException] in words.
     */
    fun listFolder(path: String): List<FolderEntry> {
        ui.post { jobs++ }
        val latch = java.util.concurrent.CountDownLatch(1)
        var answer: FsResult<FsListing>? = null
        client.list(path) { r ->
            answer = r
            latch.countDown()
        }
        val arrived = latch.await(40, java.util.concurrent.TimeUnit.SECONDS)
        ui.post {
            jobs--
            if (!visible && jobs == 0) client.close()
        }
        val result = if (arrived) answer else null
        return when (result) {
            is FsResult.Ok -> result.value.entries.map { FolderEntry(TermuxPaths.child(result.value.path, it.name), it.name, it.isDir, if (it.isDir) -1L else it.size) }
            is FsResult.Failed -> throw java.io.IOException(result.failure.words())
            null -> throw java.io.IOException("Termux did not answer. Open Termux files to reconnect.")
        }
    }

    /** Reads the file at [path] again for the editor, all of it up to the limit the screen opens files to. */
    fun readFile(path: String, cancelled: AtomicBoolean, done: (FsResult<FsFileBytes>) -> Unit) {
        jobs++
        client.read(path, TermuxPaths.TEXT_LIMIT, cancelled) { result ->
            ui.post {
                jobs--
                if (!visible && jobs == 0) client.close()
                done(result)
            }
        }
    }

    private fun notice(title: String, text: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        AppTheme.dialogBuilder(activity)
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton("OK", null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    /** The menu of one row: the actions of Settings > Tools > File explorer > Row menu that fit Termux, in its order. */
    private fun rowMenu(row: Row, anchor: View) {
        val actions = TermuxMenu.actionsFor(explorerSettings.rowMenu, 1, if (row.isDir) 1 else 0)
        val terminal = row.isDir && host.terminalOn()
        if (actions.isEmpty() && !terminal) {
            toast("Nothing in the row menu fits this one. Change it in Settings > Tools > File explorer > Row menu.")
            return
        }
        val popup = AppTheme.popup(activity, anchor, Gravity.END)
        actions.forEachIndexed { i, action -> popup.menu.add(0, action.ordinal + 1, i, action.label) }
        if (terminal) popup.menu.add(0, OPEN_TERMINAL, actions.size, "Open terminal here")
        popup.setOnMenuItemClickListener { item ->
            if (item.itemId == OPEN_TERMINAL) host.openTerminalHere(row.path) else act(RowMenu.Action.values()[item.itemId - 1], listOf(row))
            true
        }
        popup.show()
    }

    // ------------------------------------------------------------------ the selection

    private fun toggle(row: Row) {
        selected = TermuxMenu.toggled(selected, row.path)
        selectionChanged()
    }

    private fun clearSelection() {
        if (selected.isEmpty()) return
        selected = emptySet()
        selectionChanged()
    }

    private fun selectAll() {
        selected = rows.filter { !it.up }.mapTo(LinkedHashSet()) { it.path }
        selectionChanged()
    }

    private fun selectionChanged() {
        title.text = if (selected.isEmpty()) "Termux files" else "${selected.size} selected"
        adapter.notifyDataSetChanged()
    }

    private fun chosenRows(): List<Row> = rows.filter { !it.up && it.path in selected }

    /** The menu of the selection: Select all, then the row-menu actions that work on many things. */
    private fun selectionMenu(anchor: View) {
        val chosen = chosenRows()
        val popup = AppTheme.popup(activity, anchor, Gravity.END)
        popup.menu.add(0, SELECT_ALL, 0, "Select all")
        TermuxMenu.actionsFor(explorerSettings.rowMenu, chosen.size, chosen.count { it.isDir }).forEachIndexed { i, action ->
            popup.menu.add(0, action.ordinal + 1, i + 1, action.label)
        }
        popup.menu.add(0, CLEAR_SELECTION, 99, "Clear selection")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                SELECT_ALL -> selectAll()
                CLEAR_SELECTION -> clearSelection()
                else -> act(RowMenu.Action.values()[item.itemId - 1], chosen)
            }
            true
        }
        popup.show()
    }

    /** Does [action] on [chosen], from the row menu (one thing) or the selection (one or more). */
    private fun act(action: RowMenu.Action, chosen: List<Row>) {
        val one = chosen.singleOrNull()
        val paths = chosen.map { it.path }
        clearSelection()
        when (action) {
            RowMenu.Action.RENAME -> one?.let { rename(it) }
            RowMenu.Action.COPY -> hold(paths, move = false)
            RowMenu.Action.MOVE -> hold(paths, move = true)
            RowMenu.Action.DELETE -> askDelete(chosen)
            RowMenu.Action.TRASH -> askTrash(chosen)
            RowMenu.Action.PROPERTIES -> one?.let { properties(it) }
            RowMenu.Action.COPY_PATH -> copy(paths.joinToString("\n"))
            RowMenu.Action.OPEN_IN_EDITOR -> one?.let { host.openFolderInEditor(it.path) }
            else -> {}
        }
    }

    // ------------------------------------------------------------------ changing things

    private fun make(dir: Boolean) {
        val folder = path
        if (dir) {
            askName(activity, font, "New folder", "", "Create") { name ->
                one<String>({ client.create(TermuxPaths.child(folder, name), true, it) }) {}
            }
            return
        }
        askNewFile(activity, font, palette) { name, template ->
            one<String>({ client.create(TermuxPaths.child(folder, name), false, it) }) { created ->
                // The file exists now; the template's text goes in as a normal save. A shell script is made runnable.
                val body = FileTemplates.render(template.id, TermuxDocument.nameOf(created))
                if (body.isNotEmpty()) {
                    one<FsSaved>({ client.save(created, body.toByteArray(Charsets.UTF_8), 0, AtomicBoolean(false), it) }) {}
                }
                if (template.id == "shell") one<String>({ client.chmod(created, "755", it) }) {}
            }
        }
    }

    private fun rename(row: Row) {
        val folder = TermuxPaths.parent(row.path) ?: return
        askName(activity, font, "Rename", row.name, "Rename") { name ->
            if (name == row.name) return@askName
            one<String>({ client.move(row.path, TermuxPaths.child(folder, name), FsClash.FAIL, it) }) {
                // What waits to be pasted may no longer be where it was.
                if (clip?.paths?.any { p -> TermuxChanges.isInside(p, row.path) } == true) clip = null
            }
        }
    }

    private fun hold(sources: List<String>, move: Boolean) {
        clip = Clip(sources, move)
        showNote()
    }

    private fun askTrash(chosen: List<Row>) {
        if (chosen.isEmpty()) return
        if (!explorerSettings.confirmDelete) {
            trash(chosen)
            return
        }
        AppTheme.dialogBuilder(activity)
            .setTitle("Move ${TermuxMenu.things(chosen.map { it.path })} to Trash?")
            .setMessage("It goes to the .WhatCodeTrash folder in Termux's home folder. Tap Undo to put it back.")
            .setPositiveButton("Move to Trash") { _, _ -> trash(chosen) }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun trash(chosen: List<Row>) {
        each("Moving to Trash\u2026", chosen.map { it.path }, { path, done -> client.trash(path, done) }) { outcome ->
            val gone = outcome.done.map { it.first }
            if (clip?.paths?.any { held -> gone.any { TermuxChanges.isInside(held, it) } } == true) clip = null
            val items = outcome.done.map { it.second }
            if (items.isNotEmpty()) {
                undo = Undo("Moved ${TermuxMenu.things(gone)} to Trash") { restore(items) }
            }
        }
    }

    /** Puts [items] back from the Trash where they were, keeping both when a name is taken again. */
    private fun restore(items: List<FsTrashItem>) {
        undo = null
        showNote()
        each("Restoring\u2026", items, { item, done -> client.restore(item.id, "", FsClash.KEEP_BOTH, done) }) {}
    }

    private fun askDelete(chosen: List<Row>) {
        if (chosen.isEmpty()) return
        AppTheme.dialogBuilder(activity)
            .setTitle("Delete ${TermuxMenu.things(chosen.map { it.path })} for good?")
            .setMessage("It does not go to the Trash and cannot be put back.")
            .setPositiveButton("Delete") { _, _ -> delete(chosen) }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun delete(chosen: List<Row>) {
        each("Deleting\u2026", chosen.map { it.path }, { path, done -> client.delete(path, done) }) { outcome ->
            val gone = outcome.done.map { it.first }
            if (clip?.paths?.any { held -> gone.any { TermuxChanges.isInside(held, it) } } == true) clip = null
        }
    }

    /**
     * Does [step] for each of [items] in turn behind a box with a Cancel, then reads the folder again and says why
     * if one failed. [after] sees what worked, before the folder is read again.
     */
    private fun <I, O> each(
        title: String,
        items: List<I>,
        step: (I, (FsResult<O>) -> Unit) -> Unit,
        after: (TermuxChanges.Outcome<I, O>) -> Unit,
    ) {
        undo = null
        showNote()
        val cancelled = AtomicBoolean(false)
        val busy = BusyDialog(activity, ui, title, onCancel = { cancelled.set(true) })
        busy.start()
        jobs++
        TermuxChanges.inTurn<I, O>(items, { cancelled.get() }, skipTaken = false, step = step) { outcome ->
            ui.post {
                busy.end()
                after(outcome)
                finishJob(outcome.failure)
            }
        }
    }

    private fun paste() {
        val held = clip ?: return
        val folder = path
        val chosen = when (explorerSettings.clash) {
            ExplorerSettings.Clash.ASK -> null
            ExplorerSettings.Clash.KEEP_BOTH -> FsClash.KEEP_BOTH
            ExplorerSettings.Clash.REPLACE -> FsClash.REPLACE
            ExplorerSettings.Clash.SKIP -> FsClash.FAIL
        }
        if (chosen != null) {
            pasteWith(held, folder, chosen)
            return
        }
        val names = byPath.keys.mapTo(HashSet()) { it.substringAfterLast('/') }
        if (TermuxChanges.taken(held.paths, folder, names) == 0) {
            // Nothing is in the way as far as the list shows; if something has appeared since, it is left alone.
            pasteWith(held, folder, FsClash.FAIL)
            return
        }
        AppTheme.dialogBuilder(activity)
            .setTitle("Name already taken")
            .setMessage("${held.paths.first().substringAfterLast('/')} is already in this folder.")
            .setPositiveButton("Keep both") { _, _ -> pasteWith(held, folder, FsClash.KEEP_BOTH) }
            .setNeutralButton("Replace") { _, _ -> pasteWith(held, folder, FsClash.REPLACE) }
            .setNegativeButton("Skip") { _, _ -> pasteWith(held, folder, FsClash.FAIL) }
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun pasteWith(held: Clip, folder: String, chosen: FsClash) {
        clip = null
        undo = null
        showNote()
        val cancelled = AtomicBoolean(false)
        val busy = BusyDialog(activity, ui, if (held.move) "Moving\u2026" else "Copying\u2026", onCancel = { cancelled.set(true) })
        busy.start()
        jobs++
        TermuxChanges.inTurn<String, String>(
            held.paths, { cancelled.get() }, skipTaken = chosen == FsClash.FAIL,
            step = { source, done ->
                val dest = TermuxPaths.child(folder, source.substringAfterLast('/'))
                val clash = TermuxChanges.clashFor(source, folder, held.move, chosen)
                if (held.move) client.move(source, dest, clash, done) else client.copy(source, dest, clash, done)
            },
        ) { outcome ->
            ui.post {
                busy.end()
                // Only what really moved, and to another folder, can be moved back.
                val moved = if (held.move) outcome.done.filter { it.first != it.second } else emptyList()
                if (moved.isNotEmpty()) {
                    val what = if (moved.size == 1) moved[0].first.substringAfterLast('/') else "${moved.size} items"
                    undo = Undo("Moved $what") {
                        for ((from, to) in moved) one<String>({ client.move(to, from, FsClash.KEEP_BOTH, it) }) {}
                    }
                }
                if (outcome.skipped > 0) toast("Skipped ${outcome.skipped}: the name is already taken")
                finishJob(outcome.failure)
            }
        }
    }

    /** Runs one change, says why if it failed, and reads the folder again. [done] runs only when it worked. */
    private fun <T> one(start: ((FsResult<T>) -> Unit) -> Unit, done: (T) -> Unit) {
        undo = null
        showNote()
        jobs++
        start { result ->
            ui.post {
                if (result is FsResult.Ok) done(result.value)
                finishJob((result as? FsResult.Failed)?.failure)
            }
        }
    }

    private fun finishJob(failure: FsFailure?) {
        jobs--
        if (activity.isFinishing || activity.isDestroyed) return
        if (!visible) {
            if (jobs == 0) client.close()
        } else {
            reload()
        }
        showNote()
        if (failure != null) {
            if (failure.code == "old") failed(failure, "") else notice("Not done", failure.words())
        }
    }

    /** The bar above the status line: what waits to be pasted, or else what can be undone. */
    private fun showNote() {
        val held = clip
        val last = undo
        note.visibility = if (held == null && last == null) View.GONE else View.VISIBLE
        if (held != null) {
            val what = TermuxMenu.things(held.paths)
            noteText.text = (if (held.move) "Moving " else "Copying ") + what
            noteAction.text = "Paste here"
            noteAction.setOnClickListener { if (list.visibility == View.VISIBLE) paste() }
            noteCancel.text = "Cancel"
            noteCancel.setOnClickListener {
                clip = null
                showNote()
            }
        } else if (last != null) {
            noteText.text = last.summary
            noteAction.text = "Undo"
            noteAction.setOnClickListener { last.run() }
            noteCancel.text = "Dismiss"
            noteCancel.setOnClickListener {
                undo = null
                showNote()
            }
        }
    }

    private fun properties(row: Row) {
        val e = byPath[row.path] ?: return
        val kind = when {
            e.isLink && e.targetKind == "dir" -> "Link to a folder"
            e.isLink && e.targetKind == "file" -> "Link to a file"
            e.isLink && e.targetKind == "missing" -> "Link to nothing"
            e.isLink -> "Link"
            e.kind == "dir" -> "Folder"
            e.kind == "file" -> "File"
            else -> "Special file"
        }
        val date = ExplorerFormat.date(
            e.modified, System.currentTimeMillis(), ExplorerFormat.DateStyle.ABSOLUTE,
            android.text.format.DateFormat.is24HourFormat(activity),
        )
        val text = buildString {
            append("Path\n").append(row.path).append("\n\n")
            append("Kind: ").append(kind).append('\n')
            if (e.target != null) append("Points to: ").append(e.target).append('\n')
            if (e.isFile) append("Size: ").append(ExplorerSort.sizeLabel(e.size)).append(" (").append(e.size).append(" bytes)\n")
            if (date.isNotEmpty()) append("Changed: ").append(date).append('\n')
            if (e.mode.isNotEmpty()) append("Permissions: ").append(e.mode).append('\n')
            append("Owner id: ").append(e.uid)
        }
        notice(row.name, text)
    }

    private fun showMenu(anchor: View) {
        if (selected.isNotEmpty()) {
            selectionMenu(anchor)
            return
        }
        val popup = AppTheme.popup(activity, anchor, Gravity.END)
        popup.menu.add(0, 1, 0, "Refresh")
        popup.menu.add(0, 2, 1, "Show hidden files").apply {
            isCheckable = true
            isChecked = showHidden
        }
        popup.menu.add(1, 10, 2, "Sort by name").apply { isCheckable = true; isChecked = sortKey == ExplorerSort.Key.NAME }
        popup.menu.add(1, 11, 3, "Sort by size").apply { isCheckable = true; isChecked = sortKey == ExplorerSort.Key.SIZE }
        popup.menu.add(1, 12, 4, "Sort by date").apply { isCheckable = true; isChecked = sortKey == ExplorerSort.Key.DATE }
        popup.menu.add(0, 13, 5, "Reverse order").apply {
            isCheckable = true
            isChecked = descending
        }
        popup.menu.add(0, 3, 6, "Copy path")
        popup.menu.add(0, 7, 7, "Trash")
        if (path.isNotEmpty() && host.terminalOn()) popup.menu.add(0, 4, 8, "Open terminal here")
        if (path.isNotEmpty() && list.visibility == View.VISIBLE) {
            popup.menu.add(0, 5, 8, "New file")
            popup.menu.add(0, 6, 9, "New folder")
        }
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                5 -> make(dir = false)
                6 -> make(dir = true)
                1 -> reload()
                2 -> {
                    showHidden = !showHidden
                    reload()
                }
                10 -> sortBy(ExplorerSort.Key.NAME)
                11 -> sortBy(ExplorerSort.Key.SIZE)
                12 -> sortBy(ExplorerSort.Key.DATE)
                13 -> {
                    descending = !descending
                    reload()
                }
                3 -> copy(path)
                4 -> host.openTerminalHere(path)
                7 -> TermuxTrashDialog(activity, palette, font, client, { ui.post(it) }, { reload() }).show()
            }
            true
        }
        popup.show()
    }

    private fun sortBy(key: ExplorerSort.Key) {
        sortKey = key
        reload()
    }

    private fun copy(text: String) {
        if (text.isEmpty()) return
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("path", text))
        toast(if (text.contains('\n')) "Paths copied" else "Path copied")
    }

    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private companion object {
        const val SELECT_ALL = 1000
        const val CLEAR_SELECTION = 1001
        const val OPEN_TERMINAL = 1002
    }
}
