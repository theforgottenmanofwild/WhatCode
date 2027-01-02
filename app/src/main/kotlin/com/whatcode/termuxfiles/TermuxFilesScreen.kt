package com.whatcode.termuxfiles

import com.whatcode.explorer.logic.SearchKind
import com.whatcode.explorer.iconFor
import com.whatcode.explorer.PlacesPopup
import com.whatcode.explorer.otherPlaces
import com.whatcode.explorer.ExplorerTopBar
import com.whatcode.explorer.ExplorerSheet
import com.whatcode.explorer.ExplorerRows
import com.whatcode.explorer.ExplorerOptions
import com.whatcode.explorer.ExplorerAddButton
import com.whatcode.ui.ui
import android.view.MotionEvent
import com.whatcode.explorer.PullToRefresh
import com.whatcode.files.transfer.FileClipboard
import com.whatcode.files.transfer.Held
import com.whatcode.files.transfer.Place
import com.whatcode.files.transfer.PlaceKind
import com.whatcode.files.transfer.TransferItem
import com.whatcode.files.transfer.TransferPaste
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.explorer.ExplorerSettings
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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The Termux files screen: the files and folders of Termux, which the terminal server there lists and changes over a
 * WebSocket (see [FsClient]). It shows the places Termux starts from, the folder above under its name, and the folder as a
 * list; a tap opens a folder, or opens a file in a tab of the editor that saves back to Termux. A long press starts a
 * selection (or opens the row menu, as the explorer setting says); the menus make, rename, copy, move and delete
 * things, one or many; deleting moves them to a Trash in Termux's home folder.
 */
internal class TermuxFilesScreen(
    internal val activity: Activity,
    internal val palette: AppTheme.Palette,
    internal val font: Typeface,
    internal val host: Host,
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

        /** Shows the folder [path] of the phone's storage in the explorer. */
        fun openPhoneFolder(path: String)

        /** Shows the files of the saved server [id]. */
        fun openServer(id: String)

        /** Replaces the server in Termux with the one this app ships (after asking, as it ends open terminal sessions). */
        fun updateServer(then: () -> Unit)
    }

    internal val ui = Handler(Looper.getMainLooper())
    internal val prefs = activity.getSharedPreferences("termux_files", Context.MODE_PRIVATE)
    internal val client = FsClient({ TerminalHub.currentEndpoint() })

    internal var visible = false
    internal val explorerSettings = ExplorerSettings(activity)

    /** What waits to be pasted, and whether it is to be moved. */
    internal class Clip(val paths: List<String>, val move: Boolean)

    /** What the Undo button would do. */
    internal class Undo(val summary: String, val run: () -> Unit)

    /** What was copied or moved here; it is kept in the app's one [FileClipboard]. Setting it to null drops it. */
    internal var clip: Clip?
        get() = FileClipboard.held?.takeIf { it.place.kind == PlaceKind.TERMUX }
            ?.let { held -> Clip(held.items.map { it.path }, held.move) }
        set(value) {
            if (value == null && FileClipboard.held?.place?.kind == PlaceKind.TERMUX) FileClipboard.held = null
        }
    internal var undo: Undo? = null

    /** What is picked in the selection, by path, in the order it was picked. Empty when nothing is selected. */
    internal var selected: Set<String> = emptySet()

    /** Changes still running: the connection is not closed under them. */
    internal var jobs = 0
    internal var info: FsInfo? = null

    /** Counts the lists asked for, so that the answer to an old one never replaces a newer one. */
    internal var generation = 0
    internal var path = ""
    internal val rows = ArrayList<Row>()
    internal val byPath = HashMap<String, FsEntry>()
    internal val scrollAt = HashMap<String, Int>()
    internal var truncated = false

    internal class Row(val name: String, val path: String, val isDir: Boolean, val up: Boolean)

    internal var showHidden: Boolean
        get() = prefs.getBoolean("hidden", true)
        set(v) = prefs.edit().putBoolean("hidden", v).apply()
    internal var sortKey: ExplorerSort.Key
        get() = runCatching { ExplorerSort.Key.valueOf(prefs.getString("sort", "NAME").orEmpty()) }.getOrDefault(ExplorerSort.Key.NAME)
        set(v) = prefs.edit().putString("sort", v.name).apply()
    internal var descending: Boolean
        get() = prefs.getBoolean("descending", false)
        set(v) = prefs.edit().putBoolean("descending", v).apply()
    internal var lastPath: String
        get() = prefs.getString("last", "").orEmpty()
        set(v) = prefs.edit().putString("last", v).apply()

    // ------------------------------------------------------------------ for the side bar

    /** The folder that shows. */
    val folder: String get() = path

    var pins: List<String>
        get() = prefs.getString("pins", "").orEmpty().split('\n').filter { it.isNotEmpty() }
        private set(v) = prefs.edit().putString("pins", v.joinToString("\n")).apply()

    /** The files opened last, newest first. */
    var recent: List<String>
        get() = prefs.getString("recent", "").orEmpty().split('\n').filter { it.isNotEmpty() }
        private set(v) = prefs.edit().putString("recent", v.joinToString("\n")).apply()

    fun setPin(target: String, pinned: Boolean) {
        pins = if (pinned) (pins - target) + target else pins - target
    }

    fun goTo(target: String) = open(target)

    fun openRecent(target: String) = read(Row(target.substringAfterLast('/'), target, isDir = false, up = false))

    internal fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ the views

    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.background)
    }
    internal val top: ExplorerTopBar = ExplorerTopBar(
        activity, palette,
        onTitle = { placesMenu(it) },
        onView = { viewMenu(it) },
        onMore = { showMenu(it) },
        onSearch = { query, kind -> search(query, kind) },
        onSearchClosed = { restore() },
    )
    internal val painter = ExplorerRows(activity, palette, font)
    internal val options = ExplorerOptions(activity)
    internal val add = ExplorerAddButton(activity, palette, { make(dir = true) }, { make(dir = false) })

    /** Every row of the folder, which a search filters. */
    internal val all = ArrayList<Row>()
    internal val list = ListView(activity).apply {
        divider = null
        setBackgroundColor(palette.background)
        selector = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
    }
    internal val message = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(24), dp(24), dp(24), dp(24))
        setBackgroundColor(palette.background)
        visibility = View.GONE
    }
    internal val status = TextView(activity).apply {
        setTextColor(palette.muted)
        textSize = 12f
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        setPadding(dp(14), 0, dp(14), 0)
        setBackgroundColor(palette.surface)
    }
    internal val noteText = TextView(activity).apply {
        setTextColor(palette.text)
        textSize = 13f
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.MIDDLE
    }
    internal val noteAction = chip("") {}.apply { setTextColor(palette.accent) }
    internal val noteCancel = chip("") {}.apply { setTextColor(palette.muted) }
    internal val note = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(palette.surface)
        setPadding(dp(14), 0, dp(4), 0)
        visibility = View.GONE
    }

    /** Reads the folder again when the list is pulled down. */
    internal val pull = PullToRefresh(activity, palette) { reload() }

    internal val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = rows[position]
            val entry = byPath[row.path]?.let { ExplorerSort.Entry(row.name, row.path, row.isDir, it.size, it.modified) }
            val look = painter.remoteLook(options, selected, selectable = true)
            return painter.row(if (row.up) null else entry, look, convertView, { toggle(row) }, { _, anchor -> rowMenu(row, anchor) })
        }
    }

    init {
        view.addView(top.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val middle = FrameLayout(activity)
        middle.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        middle.addView(message, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        middle.addView(pull.view, pull.layoutParams())
        middle.addView(
            add.view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END)
                .apply { setMargins(0, 0, dp(16), dp(16)) },
        )
        view.addView(middle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        note.addView(noteText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        note.addView(noteAction, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)))
        note.addView(noteCancel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)))
        view.addView(note, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        view.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(28)))

        list.adapter = adapter
        list.setOnTouchListener { _, event ->
            if (explorerSettings.pullToRefresh && pull.onTouch(list, event) && event.actionMasked == MotionEvent.ACTION_UP) {
                val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                list.onTouchEvent(cancel)
                cancel.recycle()
                return@setOnTouchListener true
            }
            false
        }
        list.setOnItemClickListener { _, _, position, _ -> rows.getOrNull(position)?.let { tapped(it) } }
        list.setOnItemLongClickListener { _, v, position, _ ->
            val row = rows.getOrNull(position)
            if (row != null && !row.up) {
                if (explorerSettings.longPress == ExplorerSettings.LongPress.SELECT) toggle(row) else rowMenu(row, v)
            }
            row != null && !row.up
        }
        renderCrumbs()
        status.visibility = View.GONE
    }

    internal fun chip(text: String, onClick: () -> Unit): TextView = TextView(activity).apply {
        this.text = context.ui(text)
        setTextColor(palette.text)
        textSize = 13f
        typeface = Typeface.MONOSPACE
        maxLines = 1
        gravity = Gravity.CENTER
        setPadding(dp(12), 0, dp(12), 0)
        background = AppTheme.pressable(activity, android.graphics.Color.TRANSPARENT, palette.ripple, 0f)
        setOnClickListener { onClick() }
    }

    internal fun renderCrumbs() {
        val up = if (path.isEmpty()) null else TermuxPaths.parent(path)
        val name = if (path.isEmpty()) activity.getString(R.string.termux_title) else TermuxDocument.nameOf(path)
        top.set(name, up ?: path, up == null) { if (up == null) host.openMenu() else open(up) }
    }

    /** Home, programs, temporary files, the root and the pinned folders, from a tap on the title. */
    internal fun placesMenu(anchor: View) {
        val i = info
        val places = if (i == null) emptyList() else listOf(
            activity.getString(R.string.termux_place_home) to i.home,
            activity.getString(R.string.termux_place_programs) to i.prefix,
            activity.getString(R.string.termux_place_temp) to i.tmp,
            activity.getString(R.string.termux_place_root) to "/",
        ).filter { it.second.isNotEmpty() } + pins.map { TermuxDocument.nameOf(it) to it }
        val others = otherPlaces(activity, phone = host::openPhoneFolder, termux = null, server = { host.openServer(it.id) })
        PlacesPopup(activity, palette).show(anchor, places.map { PlacesPopup.Place(it.first, it.second) } + others, null, {}) { open(it) }
    }

    /** Lists the folder's entries that fit the search; the folders below are not searched. */
    internal fun search(query: String, kind: SearchKind?) {
        rows.clear()
        val words = query.trim()
        for (row in all) {
            if (row.up) continue
            if (row.name.contains(words, ignoreCase = true) && (kind == null || kind.matches(row.name, row.isDir))) rows.add(row)
        }
        adapter.notifyDataSetChanged()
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
        if (top.searching) {
            top.closeSearch()
            return true
        }
        if (selected.isNotEmpty()) {
            clearSelection()
            return true
        }
        val up = if (path.isEmpty()) null else TermuxPaths.parent(path)
        if (up == null || list.visibility != View.VISIBLE) return false
        open(up)
        return true
    }

    internal fun start() {
        val gen = ++generation
        showLoading(activity.getString(R.string.termux_connecting))
        client.info { result ->
            ui.post {
                if (gen != generation || !visible) return@post
                when (result) {
                    is FsResult.Failed -> failed(result.failure, "")
                    is FsResult.Ok -> {
                        info = result.value
                        open(lastPath.ifEmpty { result.value.home })
                    }
                }
            }
        }
    }

    internal fun reload() {
        if (info == null) start() else open(path.ifEmpty { info?.home.orEmpty() })
    }

    // ------------------------------------------------------------------ folders

    internal fun open(target: String) {
        if (path.isNotEmpty()) scrollAt[path] = list.firstVisiblePosition
        val gen = ++generation
        val firstLook = rows.isEmpty() && path.isEmpty()
        if (firstLook) showLoading(activity.getString(R.string.termux_opening))
        client.list(target) { result ->
            ui.post {
                if (gen != generation || !visible) return@post
                pull.done()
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

    internal fun shown(l: FsListing) {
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
        status.text = activity.getString(R.string.termux_truncated_suffix).trim(' ', ',', '\u00B7')
        status.visibility = if (truncated) View.VISIBLE else View.GONE
        showList()
        all.clear()
        all.addAll(rows)
        top.closeSearch()
        list.setSelection(scrollAt[path] ?: 0)
        selectionChanged()
        showNote()
    }

    internal fun showList() {
        message.visibility = View.GONE
        list.visibility = View.VISIBLE
        add.view.visibility = View.VISIBLE
    }

    internal fun showLoading(text: String) = showMessage(text)

    internal fun showMessage(text: String, vararg actions: Pair<String, () -> Unit>) {
        add.view.visibility = View.GONE
        message.removeAllViews()
        message.addView(
            TextView(activity).apply {
                this.text = context.ui(text)
                setTextColor(palette.text)
                textSize = 14f
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        for ((label, run) in actions) {
            message.addView(
                TextView(activity).apply {
                    this.text = context.ui(label)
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
    internal fun failed(f: FsFailure, target: String) {
        val where = if (target.isNotEmpty() && f.code != "offline" && f.code != "old") "$target\n\n" else ""
        when (f.code) {
            "old" -> showMessage(
                f.words() + activity.getString(R.string.termux_update_note),
                activity.getString(R.string.termux_update_server) to { host.updateServer { info = null; start() } },
            )
            "offline" -> showMessage(
                f.words() + activity.getString(R.string.termux_offline_note),
                activity.getString(R.string.termux_try_again) to { host.reconnectServer { info = null; start() } },
            )
            else -> showMessage(where + f.words(), activity.getString(R.string.termux_try_again) to { reload() })
        }
    }

    // ------------------------------------------------------------------ taps and menus

    internal fun tapped(row: Row) {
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
            entry.isLink && entry.targetKind == "missing" -> toast(activity.getString(R.string.termux_broken_link))
            !entry.isFile -> toast(activity.getString(R.string.termux_not_regular_file))
            entry.size > TermuxPaths.TEXT_LIMIT -> askPart(row, entry)
            else -> read(row)
        }
    }

    internal fun askPart(row: Row, entry: FsEntry) {
        val limit = ExplorerSort.sizeLabel(TermuxPaths.TEXT_LIMIT)
        AppTheme.dialogBuilder(activity)
            .setTitle(row.name)
            .setMessage(activity.getString(R.string.termux_large_file_message, ExplorerSort.sizeLabel(entry.size), limit))
            .setPositiveButton(activity.getString(R.string.termux_show)) { _, _ -> read(row) }
            .setNegativeButton(activity.getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    internal fun read(row: Row) {
        val cancelled = AtomicBoolean(false)
        val busy = BusyDialog(activity, ui, activity.getString(R.string.termux_opening_file, row.name), onCancel = { cancelled.set(true) })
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
                        recent = (listOf(row.path) + (recent - row.path)).take(15)
                        when (val opened = TermuxDocument.open(file)) {
                            is TermuxDocument.Opened.Binary ->
                                notice(row.name, activity.getString(R.string.termux_binary_file, ExplorerSort.sizeLabel(file.size)))
                            is TermuxDocument.Opened.ReadOnly -> {
                                host.openText(row.name, opened.text)
                                toast(readOnlyWords(opened))
                            }
                            is TermuxDocument.Opened.Editable -> {
                                host.openFile(row.path, opened.text, opened.spec, file.modified)
                                if (opened.invalidUtf8) toast(activity.getString(R.string.termux_invalid_utf8, opened.spec.label))
                            }
                        }
                    }
                }
            }
        }
    }

    /** Why a file is shown but cannot be edited. */
    internal fun readOnlyWords(o: TermuxDocument.Opened.ReadOnly): String = when (o.reason) {
        TermuxDocument.Reason.PARTIAL ->
            activity.getString(R.string.termux_readonly_partial, ExplorerSort.sizeLabel(o.shown), ExplorerSort.sizeLabel(o.size))
        TermuxDocument.Reason.NOT_EXACT ->
            activity.getString(R.string.termux_readonly_not_exact)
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
            null -> throw java.io.IOException(activity.getString(R.string.termux_did_not_answer))
        }
    }

    /** The whole file at [path], or null when it cannot be read or is longer than [max]. Waits; not for the main thread. */
    fun readNow(path: String, max: Long): ByteArray? {
        val result = await<FsFileBytes> { client.read(path, max, AtomicBoolean(false), it) }
        return (result as? FsResult.Ok)?.value?.takeIf { it.complete && it.data.size <= max }?.data
    }

    /** Replaces the file at [path] with [data]. Waits; not for the main thread. */
    fun writeNow(path: String, data: ByteArray): Boolean =
        await<FsSaved> { client.save(path, data, 0, AtomicBoolean(false), it) } is FsResult.Ok

    /** Makes an empty file or folder at [path], or throws why not. Waits; not for the main thread. */
    fun createNow(path: String, dir: Boolean) {
        val result = await<String> { client.create(path, dir, it) }
        if (result is FsResult.Failed) throw java.io.IOException(result.failure.words())
    }

    internal fun <T> await(ask: ((FsResult<T>) -> Unit) -> Unit): FsResult<T> {
        ui.post { jobs++ }
        val latch = java.util.concurrent.CountDownLatch(1)
        var answer: FsResult<T>? = null
        ask {
            answer = it
            latch.countDown()
        }
        val arrived = latch.await(60, java.util.concurrent.TimeUnit.SECONDS)
        ui.post {
            jobs--
            if (!visible && jobs == 0) client.close()
        }
        return answer?.takeIf { arrived }
            ?: throw java.io.IOException(activity.getString(R.string.termux_did_not_answer))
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

    internal fun notice(title: String, text: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        AppTheme.dialogBuilder(activity)
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton(activity.getString(R.string.termux_ok), null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    /** The menu of one row: the actions of Settings > Tools > File explorer > Row menu that fit Termux, in its order. */
    internal fun restore() {
        rows.clear()
        rows.addAll(all)
        adapter.notifyDataSetChanged()
    }

    internal fun viewMenu(anchor: View) {
        val popup = AppTheme.popup(activity, anchor, Gravity.END)
        val keys = listOf(ExplorerSort.Key.NAME, ExplorerSort.Key.SIZE, ExplorerSort.Key.DATE)
        val labels = listOf(R.string.termux_sort_name, R.string.termux_sort_size, R.string.termux_sort_date)
        labels.forEachIndexed { i, label ->
            popup.menu.add(0, i, i, activity.getString(label)).apply { isCheckable = true; isChecked = sortKey == keys[i] }
        }
        popup.menu.add(0, 3, 3, activity.getString(R.string.termux_reverse_order)).apply { isCheckable = true; isChecked = descending }
        popup.menu.add(0, 4, 4, activity.getString(R.string.termux_show_hidden)).apply { isCheckable = true; isChecked = showHidden }
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                3 -> { descending = !descending; reload() }
                4 -> { showHidden = !showHidden; reload() }
                else -> sortBy(keys[item.itemId])
            }
            true
        }
        popup.show()
    }

    internal fun rowMenu(row: Row, anchor: View) {
        val actions = TermuxMenu.actionsFor(explorerSettings.rowMenu, 1, if (row.isDir) 1 else 0)
        val terminal = row.isDir && host.terminalOn()
        if (actions.isEmpty() && !terminal) {
            toast(activity.getString(R.string.termux_row_menu_empty))
            return
        }
        val items = ArrayList<ExplorerSheet.Item>()
        actions.forEach { action -> items.add(ExplorerSheet.Item(iconFor(action), action.label) { act(action, listOf(row)) }) }
        if (terminal) {
            items.add(ExplorerSheet.Item(Icon.TERMINAL, activity.getString(R.string.termux_open_terminal_here)) { host.openTerminalHere(row.path) })
        }
        ExplorerSheet(activity, palette).show(row.name, items)
    }

    // ------------------------------------------------------------------ the selection

    internal fun toggle(row: Row) {
        selected = TermuxMenu.toggled(selected, row.path)
        selectionChanged()
    }

    internal fun clearSelection() {
        if (selected.isEmpty()) return
        selected = emptySet()
        selectionChanged()
    }

    internal fun selectAll() {
        selected = rows.filter { !it.up }.mapTo(LinkedHashSet()) { it.path }
        selectionChanged()
    }

    internal fun selectionChanged() {
        if (selected.isEmpty()) {
            renderCrumbs()
        } else {
            top.set(activity.getString(R.string.termux_selected_count, selected.size), path, false) { clearSelection() }
        }
        adapter.notifyDataSetChanged()
    }

    internal fun chosenRows(): List<Row> = rows.filter { !it.up && it.path in selected }

    /** The menu of the selection: Select all, then the row-menu actions that work on many things. */
    internal fun selectionMenu(anchor: View) {
        val chosen = chosenRows()
        val popup = AppTheme.popup(activity, anchor, Gravity.END)
        popup.menu.add(0, SELECT_ALL, 0, activity.getString(R.string.termux_select_all))
        TermuxMenu.actionsFor(explorerSettings.rowMenu, chosen.size, chosen.count { it.isDir }).forEachIndexed { i, action ->
            popup.menu.add(0, action.ordinal + 1, i + 1, action.label)
        }
        popup.menu.add(0, CLEAR_SELECTION, 99, activity.getString(R.string.termux_clear_selection))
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
    internal fun act(action: RowMenu.Action, chosen: List<Row>) {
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

    internal fun showMenu(anchor: View) {
        if (selected.isNotEmpty()) {
            selectionMenu(anchor)
            return
        }
        val popup = AppTheme.popup(activity, anchor, Gravity.END)
        popup.menu.add(0, 1, 0, activity.getString(R.string.termux_refresh))
        popup.menu.add(0, 8, 1, activity.getString(R.string.exp_multi_select))
        popup.menu.add(0, 3, 6, activity.getString(R.string.termux_copy_path))
        popup.menu.add(0, 7, 7, activity.getString(R.string.termux_trash))
        if (com.whatcode.tools.Tools.single(activity)) popup.menu.add(0, 99, 10, activity.getString(R.string.main_settings))
        if (path.isNotEmpty() && host.terminalOn()) popup.menu.add(0, 4, 8, activity.getString(R.string.termux_open_terminal_here))
        if (path.isNotEmpty() && list.visibility == View.VISIBLE) {
            popup.menu.add(0, 5, 8, activity.getString(R.string.termux_new_file))
            popup.menu.add(0, 6, 9, activity.getString(R.string.termux_new_folder))
        }
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                5 -> make(dir = false)
                6 -> make(dir = true)
                1 -> reload()
                8 -> selectAll()
                3 -> copy(path)
                4 -> host.openTerminalHere(path)
                99 -> activity.startActivity(android.content.Intent(activity, com.whatcode.settings.SettingsActivity::class.java))
                7 -> TermuxTrashDialog(activity, palette, font, client, { ui.post(it) }, { reload() }).show()
            }
            true
        }
        popup.show()
    }

    internal fun sortBy(key: ExplorerSort.Key) {
        sortKey = key
        reload()
    }

    internal fun copy(text: String) {
        if (text.isEmpty()) return
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("path", text))
        toast(if (text.contains('\n')) activity.getString(R.string.termux_paths_copied) else activity.getString(R.string.termux_path_copied))
    }

    internal fun toast(text: String) = Toast.makeText(activity, activity.ui(text), Toast.LENGTH_SHORT).show()

    internal companion object {
        const val SELECT_ALL = 1000
        const val CLEAR_SELECTION = 1001
        const val OPEN_TERMINAL = 1002
    }
}
