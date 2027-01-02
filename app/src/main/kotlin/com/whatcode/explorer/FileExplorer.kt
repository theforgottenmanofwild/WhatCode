package com.whatcode.explorer

import com.whatcode.explorer.logic.ExplorerFind
import com.whatcode.explorer.logic.SearchKind
import com.whatcode.settings.SettingsActivity
import com.whatcode.ui.VectorIcon
import android.text.TextUtils
import android.widget.PopupWindow
import android.widget.ImageView
import android.content.Intent
import com.whatcode.files.transfer.FileClipboard
import com.whatcode.files.transfer.Held
import com.whatcode.files.transfer.PhoneStore
import com.whatcode.files.transfer.Place
import com.whatcode.files.transfer.PlaceKind
import com.whatcode.files.transfer.TransferPaste
import com.whatcode.ui.ui
import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.content.Context
import android.text.InputType
import android.text.format.DateFormat
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.EditText
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.apk.ApkDialogs
import com.whatcode.apk.ApkNames
import com.whatcode.apk.ArchiveBrowser
import com.whatcode.apk.ArchiveDialogs
import com.whatcode.apk.ArchiveFormat
import com.whatcode.apk.ArchiveReaders
import com.whatcode.apk.JoinCache
import com.whatcode.apk.JoinCancelledException
import com.whatcode.apk.ArchivePasswords
import com.whatcode.apk.PasswordException
import com.whatcode.apk.BinaryXml
import com.whatcode.apk.HexViewerActivity
import com.whatcode.bigfile.LargeFileViewerActivity
import com.whatcode.db.SqliteRules
import com.whatcode.db.SqliteViewerActivity
import com.whatcode.explorer.logic.ExplorerAccess
import com.whatcode.ErrorLog
import com.whatcode.explorer.logic.ExplorerBookmarks
import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks
import com.whatcode.explorer.logic.ExplorerEmpty
import com.whatcode.explorer.logic.ExplorerPaths
import com.whatcode.explorer.logic.ExplorerSort
import com.whatcode.explorer.logic.ExplorerTree
import com.whatcode.explorer.logic.ExplorerTrash
import com.whatcode.explorer.logic.FileTemplates
import com.whatcode.explorer.logic.RowMenu
import com.whatcode.files.FileOpException
import com.whatcode.files.FileOps
import com.whatcode.files.JobProgress
import com.whatcode.files.JobSpeed
import com.whatcode.files.NotTextException
import com.whatcode.files.SharedFiles
import com.whatcode.files.TextFile
import com.whatcode.files.StorageAccess
import com.whatcode.plugins.dev.PluginDevHost
import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import com.whatcode.settings.ApkSettings
import com.whatcode.ui.RightClick
import com.whatcode.ui.AppTheme
import com.whatcode.ui.BusyDialog
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The file explorer: the screen the app starts on. It lists the folder it is in, folders first, with the path at the
 * top (tap a step of it to go there) and a button on the left for the sidebar. Tapping a folder goes into it and
 * tapping a file opens it in the editor, through [Host]. The menu at the end of a row (or a long press) renames,
 * copies, moves and deletes it; a copy or a move waits in a line under the path until it is pasted in another
 * folder. The round **+** button at the bottom right opens two smaller ones, New folder and New file. How the list
 * looks (details, compact or tiles, hidden files, the order) is in [options], which the sidebar changes, and [findFile]
 * is called from the sidebar's options.
 *
 * The phone's storage needs the access to all files (see [ExplorerAccess]). The explorer never asks for it when it
 * starts: the first time a folder is opened that needs it, it says why in one line and offers the system settings
 * page. Without it the explorer still shows what the app can reach.
 */
class FileExplorer(
    private val activity: Activity,
    private val palette: AppTheme.Palette,
    private val font: Typeface,
    private val host: Host,
) {
    /** What the explorer asks of the screen it sits on. */
    interface Host {
        /** Opens [file] in the editor. */
        fun openFile(file: File)

        /** Makes the folder [folder] of the phone the code editor's folder. */
        fun openFolderInEditor(folder: File)

        /** Opens read-only text (e.g. a decoded archive XML or text entry) in the editor. */
        fun openReadOnlyText(name: String, content: String)

        /** Opens the sidebar. */
        fun openMenu()

        /** Makes sure the server in Termux runs, then calls [then]. */
        fun prepareTermux(then: () -> Unit) = then()

        /** Opens the command palette. */
        fun openCommands()

        /** Shows the Termux files. */
        fun openTermuxFiles()

        /** Shows the files of the saved server [id]. */
        fun openServer(id: String)

        /** [from] was renamed or moved to [to] (a folder, or a file): open tabs that were in it follow. */
        fun pathMoved(from: String, to: String)

        /** [path] was deleted (a folder, or a file): open tabs that were in it no longer have a file. */
        fun pathDeleted(path: String)
    }

    /** Files and folders waiting to be pasted: copied, or moved when [move]. */
    private data class Clip(val files: List<File>, val move: Boolean)

    /** One undoable delete/move batch kept for the Undo banner. */
    private sealed class UndoBatch(val summary: String) {
        class Trashed(activity: Activity, val items: List<ExplorerTrash.TrashItem>) :
            UndoBatch(
                if (items.size == 1) activity.getString(R.string.exp_undo_trashed_one, items[0].name)
                else activity.getString(R.string.exp_undo_trashed_many, items.size),
            )
        class Moved(activity: Activity, val moves: List<Pair<File, File>>) :
            UndoBatch(
                if (moves.size == 1) activity.getString(R.string.exp_undo_moved_one, moves[0].second.name)
                else activity.getString(R.string.exp_undo_moved_many, moves.size),
            )
    }

    private var lastUndo: UndoBatch? = null


    /** One row of the list: a file or folder, or the way up. */
    private class Item(val entry: ExplorerSort.Entry? = null, val up: String? = null, val depth: Int = 0)

    /** The explorer's screen. It fills the space it is given and is hidden while the editor shows. */
    val view = FrameLayout(activity)

    /** The path, the line about what waits to be pasted, and the list: everything but the add button. */
    private val page = LinearLayout(activity)

    /** The layout, the hidden files and the order of the list. The sidebar's options and the settings change them. */
    val options = ExplorerOptions(activity)

    /** Where the explorer starts, how it moves and what taps do: Settings > Tools > File explorer. */
    private val settings = ExplorerSettings(activity)
    private val apkSettings = ApkSettings(activity)
    val isShown: Boolean get() = view.visibility == View.VISIBLE

    /** The phone's own storage, where the explorer starts. */
    private val sharedRoot = ExplorerPaths.normalize(Environment.getExternalStorageDirectory().path)
    private val appFolders = ExplorerAccess.appFolders(sharedRoot, activity.packageName)

    /** The folder showing. */
    var path: String = remembered?.takeIf { File(it).isDirectory } ?: startFolder()
        private set

    /** Non-null when browsing inside a `.apk`, `.zip`, `.jar` or `.aar` archive (read-only). */
    private var archiveFile: File? = null
    private var archivePath: String = ""

    private val ui = Handler(Looper.getMainLooper())
    private val top: ExplorerTopBar = ExplorerTopBar(
        activity, palette,
        onTitle = { placesMenu(it) },
        onView = { viewMenu(it) },
        onMore = { moreMenu(it) },
        onSearch = { query, kind -> search(query, kind) },
        onSearchClosed = { found = null; render() },
    )

    /** What the search has found, in place of the folder's list; null while not searching. */
    private var found: List<ExplorerSort.Entry>? = null
    private var searchRun = 0

    /** The box that takes the place of the path while a folder is typed in it (see [ExplorerSettings.pathBox]). */
    private val pathField = EditText(activity)

    /** Reads the folder again when the list is pulled down. */
    private val pull = PullToRefresh(activity, palette) { load() }
    private val note = LinearLayout(activity)
    private val noteText = TextView(activity)
    private val noteCancel = TextView(activity)
    private val noteAction = TextView(activity)
    private val listView = ListView(activity)
    private val gridView = GridView(activity)

    /** Says why there is nothing to list, and offers what would help. */
    private val empty = ExplorerEmptyView(activity, palette) { state ->
        when (state) {
            ExplorerEmpty.NEEDS_ACCESS -> askAccess()
            ExplorerEmpty.EMPTY -> newFile()
            ExplorerEmpty.HIDDEN_ONLY -> options.setShowHidden(true)
            else -> Unit
        }
    }

    /** What the folder showing holds, as it was read; null when it could not be read. */
    private var loaded: List<ExplorerSort.Entry>? = null

    /** False until the first read of a folder is done. */
    private var ready = false
    private var items: List<Item> = emptyList()
    private var token = 0

    /** The folders opened in place in the tree style, and what each was last read to hold. */
    private val expanded = HashSet<String>()
    private val children = HashMap<String, List<ExplorerSort.Entry>>()

    /** What is picked in the selection, by path, in the order it was picked. Empty when nothing is selected. */
    private val selected = LinkedHashMap<String, ExplorerSort.Entry>()

    /** The folder that was asked for while the access to all files was not yet given; opened when it is. */
    private var waiting: String? = null

    /** True after Multi-select, when a tap picks even though nothing is picked yet. */
    private var picking = false
    private val sheet = ExplorerSheet(activity, palette)

    private val rows = ExplorerRows(activity, palette, font)
    private val add = ExplorerAddButton(activity, palette, { newFolder() }, { newFile() })

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private fun alive(): Boolean = !activity.isFinishing && !activity.isDestroyed

    private fun toast(message: String) = Toast.makeText(activity, activity.ui(message), Toast.LENGTH_LONG).show()

    // ------------------------------------------------------------------ building

    private fun build() {
        view.setBackgroundColor(palette.background)
        page.orientation = LinearLayout.VERTICAL
        view.addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        buildPathField()
        page.addView(top.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        page.addView(pathField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))
        // A thin line under the bar, as under the editor's.
        page.addView(View(activity).apply { setBackgroundColor(palette.outline) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))

        note.orientation = LinearLayout.HORIZONTAL
        note.gravity = Gravity.CENTER_VERTICAL
        note.setBackgroundColor(palette.accentSoft)
        note.setPadding(dp(14), dp(6), dp(6), dp(6))
        note.visibility = View.GONE
        noteText.setTextColor(palette.text)
        noteText.textSize = 12f
        note.addView(noteText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        for ((action, color) in listOf(noteCancel to palette.muted, noteAction to palette.accent)) {
            action.setTextColor(color)
            action.textSize = 13f
            action.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            action.gravity = Gravity.CENTER
            action.setPadding(dp(12), 0, dp(12), 0)
            note.addView(action, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))
        }
        noteCancel.visibility = View.GONE
        page.addView(note, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))


        listView.divider = null
        listView.dividerHeight = 0
        // Room under the last row, so the add button never covers it.
        listView.setPadding(0, 0, 0, dp(88))
        listView.clipToPadding = false
        gridView.numColumns = GridView.AUTO_FIT
        gridView.columnWidth = dp(92)
        gridView.stretchMode = GridView.STRETCH_COLUMN_WIDTH
        gridView.horizontalSpacing = dp(2)
        gridView.verticalSpacing = dp(2)
        gridView.setPadding(dp(8), dp(8), dp(8), dp(88))
        gridView.clipToPadding = false
        gridView.visibility = View.GONE
        for (list in listOf<AbsListView>(listView, gridView)) {
            list.selector = ColorDrawable(Color.TRANSPARENT)
            list.overScrollMode = View.OVER_SCROLL_NEVER
            list.adapter = adapter
            list.setOnItemClickListener { _, _, position, _ ->
                add.setOpen(false)
                items.getOrNull(position)?.let { tap(it) }
            }
            list.setOnItemLongClickListener { _, row, position, _ ->
                val entry = items.getOrNull(position)?.entry
                if (entry != null) {
                    if (settings.longPress == ExplorerSettings.LongPress.SELECT) toggle(entry) else rowMenu(entry, row)
                }
                entry != null
            }
            val rightClick = RightClick { x, y ->
                val position = list.pointToPosition(x.toInt(), y.toInt())
                val row = list.getChildAt(position - list.firstVisiblePosition)
                val entry = items.getOrNull(position)?.entry
                if (row != null && entry != null) rowMenu(entry, row)
            }
            list.setOnGenericMotionListener { _, event -> rightClick.onButton(event) }
            list.setOnTouchListener { _, event ->
                if (rightClick.onTouch(event)) return@setOnTouchListener true
                if (settings.pullToRefresh && pull.onTouch(list, event) && event.actionMasked == MotionEvent.ACTION_UP) {
                    // Letting go of a pull is not a tap on the row under the finger.
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    list.onTouchEvent(cancel)
                    cancel.recycle()
                    return@setOnTouchListener true
                }
                false
            }
        }
        val body = FrameLayout(activity)
        body.addView(listView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        body.addView(gridView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        body.addView(empty.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        body.addView(pull.view, pull.layoutParams())
        page.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        view.addView(
            add.view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(16), dp(16))
            }
        )
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View =
            items[position].let { item ->
                if (found == null && options.mode == ExplorerSort.Mode.GRID) rows.tile(item.entry, look, convertView)
                else rows.row(item.entry, look, convertView, ::toggle, { entry, anchor -> rowMenu(entry, anchor) }, item.depth, ::expand)
            }
    }

    // ------------------------------------------------------------------ the path at the top

    private fun volumeFor(folder: String): StorageRoots.Root? {
        val norm = ExplorerPaths.normalize(folder)
        return StorageRoots.list(activity)
            .filter { ExplorerPaths.isInside(norm, it.path) }
            .maxByOrNull { it.path.length }
    }

    private fun rootFor(folder: String): String = volumeFor(folder)?.path ?: "/"

    /** The folder showing in large letters with the folder above it, and the way back (or the menu) on the left. */
    private fun renderCrumbs() {
        val root = volumeFor(path)
        val arch = archiveFile
        val atTop = arch == null && ExplorerPaths.parent(path, rootFor(path)) == null
        val name = when {
            arch != null -> archivePath.trimEnd('/').substringAfterLast('/').ifEmpty { arch.name }
            atTop -> root?.label ?: "/"
            else -> ExplorerPaths.name(path)
        }
        val parent = when {
            arch != null -> arch.path
            atTop -> path
            else -> File(path).parent ?: "/"
        }
        top.set(name, parent, atTop) {
            when {
                atTop -> host.openMenu()
                arch != null -> tap(Item(up = if (archivePath.isEmpty()) "" else archivePath.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }))
                else -> ExplorerPaths.parent(path, rootFor(path))?.let { goTo(it) }
            }
        }
    }

    /** The places a tap on the title offers, with the space used on each storage. */
    private fun placesMenu(anchor: View) {
        val places = ArrayList<PlacesPopup.Place>()
        for (r in StorageRoots.list(activity)) places.add(PlacesPopup.Place(r.label, r.path, storage = true))
        for (name in listOf(Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_MUSIC, Environment.DIRECTORY_DOCUMENTS)) {
            val folder = File(sharedRoot, name)
            if (folder.isDirectory) places.add(PlacesPopup.Place(name, folder.path))
        }
        for (b in settings.bookmarks) places.add(PlacesPopup.Place(b.label, b.path))
        places.addAll(otherPlaces(activity, phone = null, termux = host::openTermuxFiles, server = { host.openServer(it.id) }))
        val typed = if (settings.pathBox) activity.getString(R.string.exp_type_path) else null
        PlacesPopup(activity, palette).show(anchor, places, typed, ::editPath) { openPathFromSidebar(it) }
    }

    private fun viewMenu(anchor: View) {
        val rows = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(8))
            background = AppTheme.rounded(activity, palette.surface, 10f, palette.outline)
        }
        fun draw() {
            rows.removeAllViews()
            addViewAndSort(activity, palette, options, rows, ::draw)
        }
        draw()
        val width = minOf(dp(340), activity.resources.displayMetrics.widthPixels)
        val window = PopupWindow(rows, width, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        window.elevation = dp(8).toFloat()
        window.showAsDropDown(anchor, anchor.width - width, 0)
    }

    private fun moreMenu(anchor: View) {
        val popup = AppTheme.popup(activity, anchor, Gravity.END)
        val labels = listOf(
            R.string.exp_multi_select, R.string.exp_create, R.string.exp_find_filters,
            R.string.exp_command_palette, R.string.exp_settings, R.string.exp_about, R.string.exp_quit,
        )
        labels.forEachIndexed { i, label -> popup.menu.add(0, label, i, activity.getString(label)) }
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.string.exp_multi_select -> if (archiveFile == null) {
                    picking = true
                    selectionChanged()
                }
                R.string.exp_create -> if (archiveFile == null) createSheet()
                R.string.exp_find_filters -> findWithFilters()
                R.string.exp_command_palette -> host.openCommands()
                R.string.exp_about -> about()
                // The app is only left, not closed, so unsaved tabs are kept.
                R.string.exp_quit -> activity.moveTaskToBack(true)
                else -> activity.startActivity(Intent(activity, SettingsActivity::class.java))
            }
            true
        }
        popup.show()
    }

    private fun createSheet() {
        sheet.show(
            activity.getString(R.string.exp_create),
            listOf(
                ExplorerSheet.Item(Icon.FOLDER, activity.getString(R.string.exp_new_folder)) { newFolder() },
                ExplorerSheet.Item(Icon.FILE, activity.getString(R.string.exp_new_file)) { newFile() },
            ),
        )
    }

    private fun about() {
        val version = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle(activity.applicationInfo.loadLabel(activity.packageManager))
            .setMessage(version)
            .setPositiveButton(activity.getString(R.string.common_close), null)
            .show()
        AppTheme.styleDialog(dialog, activity)
    }

    /** Looks below the folder showing for what was typed and picked, and lists it in place of the folder. */
    private fun search(query: String, kind: SearchKind?) {
        val run = ++searchRun
        found = emptyList()
        render()
        if (query.isBlank() && kind == null) return
        val from = File(path)
        ui.postDelayed({
            if (run != searchRun) return@postDelayed
            Thread {
                val result = ExplorerFind.search(from, query, 200, ExplorerFind.Filter(kind = kind)) { run != searchRun }
                val entries = result.files.map {
                    ExplorerSort.Entry(it.name, it.path, it.isDirectory, if (it.isFile) it.length() else 0L, it.lastModified())
                }
                ui.post {
                    if (run != searchRun || !top.searching || !alive()) return@post
                    found = entries
                    render()
                }
            }.start()
        }, 200)
    }

    // ------------------------------------------------------------------ the list

    private fun tap(item: Item) {
        val arch = archiveFile
        val up = item.up
        val entry = item.entry
        if (arch != null) {
            when {
                up != null -> if (up.isEmpty()) {
                    if (archivePath.isEmpty()) exitArchive() else goToArchive(arch, "")
                } else {
                    goToArchive(arch, up)
                }
                entry == null -> Unit
                entry.isDir -> goToArchive(arch, entry.path)
                else -> openArchiveEntry(arch, entry)
            }
            return
        }
        when {
            up != null -> goTo(up)
            entry == null -> Unit
            picking || selected.isNotEmpty() -> toggle(entry)
            entry.isDir -> goTo(entry.path)
            reachable(entry.path) -> openTapped(File(entry.path))
        }
    }

    /**
     * Does what Settings > Tools > File explorer > Taps says for a tapped file. When a text file goes to the editor and a file
     * that isn't text only gets the editor's message, there is nothing to find out first. Otherwise the start of the
     * file is read off the main thread to tell which kind it is, and the answer is dropped if the folder changed.
     */
    private fun openTapped(file: File) {
        if (SqliteRules.isName(file.name)) {
            recordOpened(file)
            SqliteViewerActivity.launch(activity, file)
            return
        }
        if (ApkNames.isApkFile(file.name)) {
            ApkDialogs.onTap(
                activity = activity,
                file = file,
                settings = apkSettings,
                palette = palette,
                font = font,
                onShare = { share(listOf(it)) },
                onBrowse = { browseArchive(it) },
                onExtract = { extractArchive(it) },
                onRefresh = { refresh() },
            )
            return
        }
        if (ArchiveBrowser.isArchive(file.name)) {
            ApkDialogs.showArchiveSheet(
                activity = activity,
                file = file,
                onBrowse = { browseArchive(it) },
                onExtract = { extractArchive(it) },
                onHex = { HexViewerActivity.launch(activity, it) },
                onOpenWith = { openWith(it) },
                onShare = { share(listOf(it)) },
            )
            return
        }
        val textTap = settings.textTap
        val otherTap = settings.otherTap
        if (textTap == ExplorerSettings.TextTap.EDITOR && otherTap == ExplorerSettings.OtherTap.MESSAGE) {
            recordOpened(file)
            host.openFile(file)
            return
        }
        val mine = token
        Thread {
            val text = try {
                TextFile.isText(file.inputStream())
            } catch (_: Exception) {
                null
            }
            ui.post {
                if (mine != token || !alive()) return@post
                when {
                    // It could not be read: the editor says why.
                    text == null -> host.openFile(file)
                    !text && otherTap == ExplorerSettings.OtherTap.OPEN_WITH -> openWith(file)
                    !text -> toast(NotTextException().message.orEmpty())
                    textTap == ExplorerSettings.TextTap.ASK -> askHowToOpen(file)
                    else -> {
                        recordOpened(file)
                        host.openFile(file)
                    }
                }
            }
        }.start()
    }

    private fun openWith(file: File) {
        if (!SharedFiles.openWith(activity, file)) toast(activity.getString(R.string.exp_no_app_open, file.name))
    }

    private fun openInViewer(file: File) {
        val mine = token
        Thread {
            val ok = try {
                TextFile.isText(file.inputStream())
            } catch (_: Exception) {
                null
            }
            ui.post {
                if (mine != token || !alive()) return@post
                when (ok) {
                    null -> toast(activity.getString(R.string.exp_read_item_failed, file.name))
                    false -> AppTheme.dialogBuilder(activity)
                        .setTitle(activity.getString(R.string.exp_not_text_title))
                        .setMessage(activity.getString(R.string.exp_not_text_msg, file.name))
                        .setPositiveButton(activity.getString(R.string.exp_hex_viewer)) { _, _ -> HexViewerActivity.launch(activity, file) }
                        .setNegativeButton(activity.getString(R.string.common_cancel), null)
                        .show().also { AppTheme.styleDialog(it, activity) }
                    true -> LargeFileViewerActivity.launch(activity, file)
                }
            }
        }.start()
    }

    private fun askHowToOpen(file: File) {
        AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.exp_open_file_title, file.name))
            .setItems(arrayOf(activity.getString(R.string.exp_open_in_editor), activity.getString(R.string.exp_open_with_other))) { _, which ->
                if (which == 0) {
                    recordOpened(file)
                    host.openFile(file)
                } else {
                    openWith(file)
                }
            }
            .setNegativeButton(activity.getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun recordOpened(file: File) {
        settings.recentFiles = ExplorerBookmarks.recordRecent(settings.recentFiles, file.absolutePath, file.name)
    }

    /** Shows the folder [target]. Does nothing, after asking about the access to all files, if that is needed. */
    fun goTo(target: String) {
        val folder = ExplorerPaths.normalize(target)
        if (!reachable(folder)) return
        top.closeSearch()
        add.setOpen(false)
        closePath()
        archiveFile = null
        archivePath = ""
        if (folder != path) selected.clear()
        path = folder
        remembered = folder
        settings.lastFolder = folder
        options.applyFolderSort(folder)
        load()
    }

    private fun browseArchive(file: File) {
        if (file.name.endsWith(".rar", ignoreCase = true)) toast(activity.getString(R.string.apk_rar_experimental))
        if (!file.isFile || !file.canRead()) {
            toast(activity.getString(R.string.exp_open_failed, file.name))
            return
        }
        selected.clear()
        goToArchive(file, "")
    }

    private fun goToArchive(file: File, subPath: String) {
        add.setOpen(false)
        closePath()
        archiveFile = file
        archivePath = subPath
        load()
    }

    private fun exitArchive() {
        archiveFile = null
        archivePath = ""
        load()
    }

    private fun extractArchive(file: File, onlySubPath: String? = null) {
        ApkDialogs.extractArchive(
            activity = activity,
            archive = file,
            currentFolder = File(path),
            settings = apkSettings,
            onlySubPath = onlySubPath,
            onRefresh = { if (archiveFile == null) load() },
        )
    }

    /** A progress box with Cancel for reading an archive that has to be joined first; null for any other. */
    private fun joinBox(archive: File, password: String?, progress: JobProgress, stop: AtomicBoolean): BusyDialog? {
        if (!ArchiveReaders.needsCopy(archive, password)) return null
        val box = BusyDialog(activity, ui, activity.getString(R.string.apk_arch_preparing_copy, archive.name)) { stop.set(true) }
        box.watch(progress)
        box.start()
        return box
    }

    private fun openArchiveEntry(archive: File, entry: ExplorerSort.Entry) {
        val mine = token
        val progress = JobProgress()
        val stop = AtomicBoolean(false)
        val box = joinBox(archive, ArchivePasswords.get(archive), progress, stop)
        Thread {
            var decodedText: String? = null
            var tooBigOrError: String? = null
            var locked: PasswordException? = null
            val password = ArchivePasswords.get(archive)
            try {
                val bytes = JoinCache.watch(progress, { stop.get() }) {
                    ArchiveBrowser.readEntryBytes(archive, entry.path, password = password)
                }
                if (entry.name.lowercase(Locale.ROOT).endsWith(".xml") && BinaryXml.isBinaryXml(bytes)) {
                    val arsc = try {
                        val arscBytes = ArchiveBrowser.readEntryBytes(archive, "resources.arsc", 16L * 1024L * 1024L, password)
                        BinaryXml.ArscStrings.parse(arscBytes)
                    } catch (_: Exception) {
                        BinaryXml.ArscStrings.EMPTY
                    }
                    decodedText = BinaryXml.decode(bytes, arsc)
                } else if (TextFile.isText(ByteArrayInputStream(bytes))) {
                    decodedText = String(bytes, Charsets.UTF_8)
                }
            } catch (e: PasswordException) {
                locked = e
            } catch (_: JoinCancelledException) {
                // Nothing to say: the person pressed Cancel.
            } catch (e: SecurityException) {
                tooBigOrError = e.message
            } catch (e: Exception) {
                tooBigOrError = e.message ?: activity.getString(R.string.exp_read_entry_failed)
            }
            ui.post {
                box?.end()
                if (stop.get() || mine != token || !alive()) return@post
                val need = locked
                when {
                    need != null -> ArchiveDialogs.askPassword(activity, archive.name, need.wrong) { typed ->
                        ArchivePasswords.remember(archive, typed)
                        openArchiveEntry(archive, entry)
                    }
                    decodedText != null -> host.openReadOnlyText("${entry.name} (${archive.name})", decodedText!!)
                    tooBigOrError != null -> toast(tooBigOrError!!)
                    else -> HexViewerActivity.launchArchiveEntry(activity, archive, entry.path)
                }
            }
        }.start()
    }

    /** Reads the folder again. */
    fun refresh() = load()

    /** Looks at the clipboard again, as another screen may have put something in it. */
    fun showClipboard() = showNote()

    private fun load() {
        val mine = ++token
        // Keeps the joined copy of the archive being browsed, and lets go of any other.
        JoinCache.browse(archiveFile)
        renderCrumbs()
        showNote()
        val arch = archiveFile
        add.view.visibility = if (arch == null) View.VISIBLE else View.GONE
        if (arch != null) {
            val sub = archivePath
            val progress = JobProgress()
            val stop = AtomicBoolean(false)
            val box = joinBox(arch, ArchivePasswords.get(arch), progress, stop)
            Thread {
                var locked: PasswordException? = null
                val entries = try {
                    JoinCache.watch(progress, { stop.get() }) { ArchiveBrowser.listFolder(arch, sub, ArchivePasswords.get(arch)) }
                } catch (e: PasswordException) {
                    locked = e
                    null
                } catch (_: Exception) {
                    null
                }
                ui.post {
                    box?.end()
                    if (mine != token || !alive()) return@post
                    pull.done()
                    if (stop.get()) {
                        exitArchive()
                        return@post
                    }
                    val need = locked
                    if (need != null) {
                        // The names themselves are locked: ask, then read again; Cancel goes back to the folder.
                        ArchiveDialogs.askPassword(activity, arch.name, need.wrong, onCancel = { if (mine == token) exitArchive() }) { typed ->
                            ArchivePasswords.remember(arch, typed)
                            load()
                        }
                        return@post
                    }
                    show(entries)
                }
            }.start()
            return
        }
        val dir = File(path)
        val counts = options.folderCounts || options.rowStyle == ExplorerOptions.RowStyle.TREE
        val open = expanded.filter { ExplorerPaths.isInside(it, path) }
        Thread {
            val entries = read(dir, counts)
            val inside = open.associateWith { read(File(it), counts) }
            ui.post {
                if (mine != token || !alive()) return@post
                pull.done()
                for ((folder, held) in inside) {
                    // A folder that is gone is forgotten.
                    if (held == null) {
                        expanded.remove(folder)
                        children.remove(folder)
                    } else {
                        children[folder] = held
                    }
                }
                show(entries)
            }
        }.start()
    }

    /** What [dir] holds, or null when it cannot be read. Run off the main thread. */
    private fun read(dir: File, counts: Boolean): List<ExplorerSort.Entry>? {
        val kids = try {
            dir.listFiles()
        } catch (_: SecurityException) {
            null
        }
        return kids?.map {
            val folder = it.isDirectory
            // A folder's items are counted only when asked for.
            val count = if (counts && folder) (it.list()?.size ?: -1) else -1
            ExplorerSort.Entry(it.name, it.path, folder, if (it.isFile) it.length() else 0L, it.lastModified(), count)
        }
    }

    /** Opens a folder in place, or shuts it, in the tree style. */
    private fun expand(entry: ExplorerSort.Entry) {
        if (expanded.remove(entry.path)) {
            // What goes out of sight is let go of, so that nothing unseen is acted on.
            selected.keys.removeAll { it != entry.path && ExplorerPaths.isInside(it, entry.path) }
            render()
            selectionChanged()
            return
        }
        expanded.add(entry.path)
        val mine = token
        Thread {
            val held = read(File(entry.path), true)
            ui.post {
                if (mine != token || !alive() || entry.path !in expanded) return@post
                if (held == null) expanded.remove(entry.path) else children[entry.path] = held
                render()
            }
        }.start()
    }

    private fun show(entries: List<ExplorerSort.Entry>?) {
        loaded = entries
        // What was picked and is no longer there (deleted, moved) is dropped from the selection.
        if (entries == null) {
            selected.clear()
        } else {
            val there = entries + expanded.flatMap { children[it].orEmpty() }
            selected.keys.retainAll(there.map { it.path }.toSet())
        }
        ready = true
        render()
        listView.setSelection(0)
        gridView.setSelection(0)
    }

    /** Lays the folder out as [options] say: shown or hidden files, the order, and rows or tiles. */
    private fun render() {
        val entries = loaded
        val list = ArrayList<Item>()
        val arch = archiveFile
        val hits = found
        if (hits != null) {
            look = makeLook()
            items = hits.map { Item(entry = it) }
            empty.view.visibility = View.GONE
            listView.visibility = View.VISIBLE
            gridView.visibility = View.GONE
            adapter.notifyDataSetChanged()
            return
        }
        if (arch != null) {
            val up = if (archivePath.isEmpty()) "" else archivePath.trimEnd('/').substringBeforeLast('/', "").let {
                if (it.isEmpty()) "" else "$it/"
            }
            list.add(Item(up = up))
        } else {
            ExplorerPaths.parent(path, rootFor(path))?.let { list.add(Item(up = it)) }
        }
        val shown = entries?.let { ExplorerSort.arrange(it, options.sort, options.descending, options.showHidden, options.order) }.orEmpty()
        if (arch == null && options.rowStyle == ExplorerOptions.RowStyle.TREE && options.mode != ExplorerSort.Mode.GRID) {
            val arrange = { held: List<ExplorerSort.Entry> ->
                ExplorerSort.arrange(held, options.sort, options.descending, options.showHidden, options.order)
            }
            ExplorerTree.flatten(shown, expanded, children, arrange).forEach { list.add(Item(entry = it.entry, depth = it.depth)) }
        } else {
            shown.forEach { list.add(Item(entry = it)) }
        }
        look = makeLook()
        val grid = options.mode == ExplorerSort.Mode.GRID
        gridView.columnWidth = dp(look.tileDp)
        items = list
        val needsAccess = arch == null && !StorageAccess.granted(activity) && needsAccessHere()
        empty.show(ExplorerEmpty.of(entries?.size, shown.size, arch != null, needsAccess))
        listView.visibility = if (grid) View.GONE else View.VISIBLE
        gridView.visibility = if (grid) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    /** What the rows show, read from the settings each time the list is laid out. */
    private var look = makeLook()

    private var apkRefreshPending = false
    private val apkRefreshTask = Runnable {
        apkRefreshPending = false
        if (ready && alive()) adapter.notifyDataSetChanged()
    }

    private fun scheduleApkRowRefresh() {
        if (apkRefreshPending) return
        apkRefreshPending = true
        ui.postDelayed(apkRefreshTask, 40)
    }

    private fun makeLook(): ExplorerRows.Look {
        val clock = options.clock
        return ExplorerRows.Look(
            compact = options.mode == ExplorerSort.Mode.COMPACT,
            density = options.density,
            tileDp = options.tileSize.dp,
            showSize = options.showSize,
            showDate = options.showDate,
            dateStyle = options.dateStyle,
            hour24 = if (clock == ExplorerOptions.Clock.SYSTEM) DateFormat.is24HourFormat(activity) else clock == ExplorerOptions.Clock.H24,
            decimalSizes = options.decimalSizes,
            showExtensions = options.showExtensions,
            fileIcons = options.fileIcons,
            menuButton = settings.menuButton,
            now = System.currentTimeMillis(),
            selected = selected.keys.toSet(),
            apkRowMeta = apkSettings.showRowAppInfo,
            apkCacheMb = apkSettings.iconCacheMb,
            inArchive = archiveFile != null,
            onApkMetaLoaded = ::scheduleApkRowRefresh,
            tree = options.rowStyle == ExplorerOptions.RowStyle.TREE,
            expandable = options.rowStyle == ExplorerOptions.RowStyle.TREE && archiveFile == null && found == null,
            expanded = expanded.toSet(),
        )
    }

    // ------------------------------------------------------------------ typing a path, pulling to refresh, Back

    /** The folder to start in, as Settings > Tools > File explorer > Start and navigation says; Phone storage if it is gone. */
    private fun startFolder(): String {
        val wanted = when (settings.start) {
            ExplorerSettings.Start.PHONE -> null
            ExplorerSettings.Start.LAST -> settings.lastFolder
            ExplorerSettings.Start.FOLDER -> settings.startFolder
        }
        return wanted?.takeIf { it.startsWith("/") && File(it).isDirectory }?.let { ExplorerPaths.normalize(it) } ?: sharedRoot
    }

    private fun buildPathField() {
        pathField.visibility = View.GONE
        pathField.typeface = font
        pathField.textSize = 14f
        pathField.setTextColor(palette.text)
        pathField.setSingleLine()
        pathField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_URI
        pathField.imeOptions = EditorInfo.IME_ACTION_GO
        pathField.background = AppTheme.card(activity, palette, 10f)
        pathField.setPadding(dp(10), 0, dp(10), 0)
        pathField.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_ACTION_DONE) {
                goToTyped(pathField.text.toString())
                true
            } else {
                false
            }
        }
        pathField.setOnFocusChangeListener { _, focused -> if (!focused) closePath() }
    }

    /** Turns the path into a box with the folder's path in it, to type another one. */
    private fun editPath() {
        pathField.setText(path)
        top.view.visibility = View.GONE
        pathField.visibility = View.VISIBLE
        pathField.requestFocus()
        pathField.setSelection(pathField.text.length)
        keyboard().showSoftInput(pathField, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun closePath() {
        if (pathField.visibility != View.VISIBLE) return
        pathField.visibility = View.GONE
        top.view.visibility = View.VISIBLE
        keyboard().hideSoftInputFromWindow(pathField.windowToken, 0)
    }

    private fun keyboard() = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    /** Goes to the folder typed in the path box, or opens the file typed there; says so when there is neither. */
    private fun goToTyped(typed: String) {
        val text = typed.trim()
        // A path that does not start with / is read from the folder showing; ".." and "." work as in a terminal.
        val target = ExplorerPaths.normalize(File(if (text.startsWith("/")) text else "$path/$text").normalize().path)
        val file = File(target)
        when {
            text.isEmpty() -> closePath()
            file.isDirectory -> goTo(target)
            file.isFile -> {
                closePath()
                if (reachable(target)) openTapped(file)
            }
            !StorageAccess.granted(activity) && ExplorerAccess.needsAllFiles(target, sharedRoot, appFolders) -> goTo(target)
            else -> pathField.error = activity.getString(R.string.exp_path_not_found)
        }
    }

    /**
     * Back in the explorer: closes the path box if it is open, or goes up a folder when Settings > Tools > File explorer says
     * Back does. Returns false when Back should leave the app instead.
     */
    fun back(): Boolean {
        if (pathField.visibility == View.VISIBLE) {
            closePath()
            return true
        }
        if (top.searching) {
            top.closeSearch()
            return true
        }
        if (picking || selected.isNotEmpty()) {
            clearSelection()
            return true
        }
        val arch = archiveFile
        if (arch != null) {
            if (archivePath.isEmpty()) {
                exitArchive()
            } else {
                val parentSub = archivePath.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
                goToArchive(arch, parentSub)
            }
            return true
        }
        if (!settings.backGoesUp) return false
        val up = ExplorerPaths.parent(path, rootFor(path)) ?: return false
        goTo(up)
        return true
    }

    // ------------------------------------------------------------------ file operations

    /**
     * Runs [job] off the main thread, then [done] with what it returned. A failure is shown as the message it came
     * with. The folder is read again afterwards either way, as a failed copy may have left something behind.
     */
    private fun <T> work(job: () -> T, done: (T) -> Unit = {}) {
        Thread {
            var value: T? = null
            var error: String? = null
            try {
                value = job()
            } catch (e: FileOpException) {
                error = e.message
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            ui.post {
                if (!alive()) return@post
                if (error != null) {
                    val hint = if (!StorageAccess.granted(activity) && needsAccessHere()) activity.getString(R.string.exp_access_off_hint) else ""
                    toast(error + hint)
                } else {
                    @Suppress("UNCHECKED_CAST")
                    done(value as T)
                }
                load()
            }
        }.start()
    }

    /** New file: picks a template and name and creates the file in the folder showing. Called by the add button. */
    fun newFile() {
        askNewFile(activity, font, palette) { name, tpl ->
            work({
                val created = FileOps.createFile(File(path), name)
                val body = FileTemplates.render(tpl.id, created.name)
                if (body.isNotEmpty()) created.writeText(body, Charsets.UTF_8)
                created
            })
        }
    }

    /** New folder: asks for a name and makes a folder in the folder showing. Called by the add button. */
    fun newFolder() {
        askName(activity, font, activity.getString(R.string.exp_new_folder), "", activity.getString(R.string.common_create)) { name -> work({ FileOps.createFolder(File(path), name) }) }
    }

    // ------------------------------------------------------------------ the selection

    /** Picks [entry] for the selection, or drops it if it is picked already. The first pick starts the selection. */
    private fun toggle(entry: ExplorerSort.Entry) {
        if (selected.remove(entry.path) == null) selected[entry.path] = entry
        selectionChanged()
    }

    private fun clearSelection() {
        if (!picking && selected.isEmpty()) return
        picking = false
        selected.clear()
        selectionChanged()
    }

    private fun selectAll() {
        for (entry in items.mapNotNull { it.entry }) selected[entry.path] = entry
        selectionChanged()
    }

    private fun selectionChanged() {
        look = makeLook()
        adapter.notifyDataSetChanged()
        showNote()
    }

    /** A removed tool's actions are left out of the menus. */
    private fun offered(action: RowMenu.Action) = action != RowMenu.Action.PLUGIN_DEV || Tools.on(Tool.PLUGINS)

    /** The menu of the selection: Select all, then the actions of the row menu that work on many things. */
    private fun selectionMenu() {
        // A thing inside a picked folder goes with the folder.
        val chosen = selected.values.filter { one ->
            selected.values.none { it.isDir && it.path != one.path && ExplorerPaths.isInside(one.path, it.path) }
        }
        val items = arrayListOf(ExplorerSheet.Item(Icon.MATCH, activity.getString(R.string.exp_select_all)) { selectAll() })
        RowMenu.actionsFor(settings.rowMenu, chosen.size, chosen.count { it.isDir }).filter(::offered).forEach { action ->
            items.add(ExplorerSheet.Item(iconFor(action), action.label) { act(action, chosen) })
        }
        sheet.show(activity.getString(R.string.exp_note_selected, chosen.size), items)
    }

    // ------------------------------------------------------------------ the row menu and what it does

    /** The menu of one row, with the actions that Settings > Tools > File explorer > Row menu shows, in its order. */
    private fun rowMenu(entry: ExplorerSort.Entry, anchor: View) {
        val arch = archiveFile
        if (arch != null) {
            val popup = AppTheme.popup(activity, anchor, Gravity.END)
            popup.menu.add(0, 1, 0, activity.getString(R.string.exp_extract))
            if (!entry.isDir) popup.menu.add(0, 2, 1, activity.getString(R.string.exp_hex_viewer))
            popup.menu.add(0, 3, 2, activity.getString(R.string.exp_copy_entry_path))
            popup.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> extractArchive(arch, entry.path)
                    2 -> HexViewerActivity.launchArchiveEntry(activity, arch, entry.path)
                    else -> copyText(entry.path)
                }
                true
            }
            popup.show()
            return
        }
        val isApk = !entry.isDir && ApkNames.isApkFile(entry.name)
        val isArchive = !entry.isDir && ArchiveBrowser.isArchive(entry.name)
        val isPiece = !entry.isDir && entry.name.endsWith(".001")
        val actions = RowMenu.actionsFor(settings.rowMenu, 1, if (entry.isDir) 1 else 0, isApk, isArchive, isPiece).filter(::offered)
        if (actions.isEmpty()) {
            toast(activity.getString(R.string.exp_row_menu_empty))
            return
        }
        sheet.show(entry.name, actions.map { action -> ExplorerSheet.Item(iconFor(action), action.label) { act(action, listOf(entry)) } })
    }

    /** Does [action] on [chosen], from the row menu (one thing) or the selection (one or more). */
    private fun act(action: RowMenu.Action, chosen: List<ExplorerSort.Entry>) {
        val files = chosen.map { File(it.path) }
        val one = chosen.singleOrNull()
        clearSelection()
        when (action) {
            RowMenu.Action.RENAME -> one?.let { rename(it) }
            RowMenu.Action.COPY -> hold(files, move = false)
            RowMenu.Action.MOVE -> hold(files, move = true)
            RowMenu.Action.DELETE -> delete(chosen, toTrash = false)
            RowMenu.Action.TRASH -> delete(chosen, toTrash = true)
            RowMenu.Action.SHARE -> share(files)
            RowMenu.Action.PROPERTIES -> one?.let { PropertiesDialog.show(activity, File(it.path), options.decimalSizes) { p -> copyText(p) } }
            RowMenu.Action.COPY_PATH -> copyText(files.joinToString("\n") { it.absolutePath })
            RowMenu.Action.OPEN_WITH -> one?.let { openWith(File(it.path)) }
            RowMenu.Action.OPEN_IN_EDITOR -> one?.let { if (it.isDir) host.openFolderInEditor(File(it.path)) }
            RowMenu.Action.PLUGIN_DEV -> one?.let { if (it.isDir) PluginDevHost.loadFolder(activity, File(it.path)) }
            RowMenu.Action.OPEN_VIEWER -> one?.let { openInViewer(File(it.path)) }
            RowMenu.Action.HEX_VIEWER -> one?.let { HexViewerActivity.launch(activity, File(it.path)) }
            RowMenu.Action.BOOKMARK -> one?.let { toggleBookmark(it.path, it.name) }
            RowMenu.Action.COMPRESS_ZIP -> compressFiles(files, ArchiveFormat.ZIP)
            RowMenu.Action.COMPRESS_7Z -> compressFiles(files, ArchiveFormat.SEVEN_Z)
            RowMenu.Action.COMPRESS -> compressFiles(files, null)
            RowMenu.Action.APK_INFO -> one?.let { ApkDialogs.showInfo(activity, File(it.path), apkSettings, palette, font, { f -> share(listOf(f)) }, { refresh() }) }
            RowMenu.Action.APK_INSTALL -> one?.let { ApkDialogs.startInstall(activity, File(it.path), apkSettings, palette, font, { f -> share(listOf(f)) }, { refresh() }) }
            RowMenu.Action.BROWSE_CONTENTS -> one?.let { browseArchive(File(it.path)) }
            RowMenu.Action.EXTRACT -> one?.let { extractArchive(File(it.path)) }
            RowMenu.Action.SPLIT -> one?.let { splitArchive(File(it.path)) }
            RowMenu.Action.JOIN -> one?.let { joinPieces(File(it.path)) }
        }
    }

    private fun copyText(text: String) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("path", text))
        toast(activity.getString(if (text.contains('\n')) R.string.exp_paths_copied else R.string.exp_path_copied))
    }

    private fun share(files: List<File>) {
        val shareable = files.filter { it.isFile }
        if (shareable.isEmpty()) {
            toast(activity.getString(R.string.exp_cant_share_folder))
            return
        }
        val sent = try {
            SharedFiles.share(activity, shareable)
        } catch (_: Exception) {
            false
        }
        if (!sent) {
            val what = if (shareable.size == 1) shareable[0].name else activity.getString(R.string.exp_these_files)
            toast(activity.getString(R.string.exp_no_app_share, what))
        }
    }

    private fun rename(entry: ExplorerSort.Entry) {
        askName(activity, font, activity.getString(R.string.common_rename), entry.name, activity.getString(R.string.common_rename)) { name ->
            work({ FileOps.rename(File(entry.path), name) }) { renamed ->
                host.pathMoved(entry.path, renamed.path)
                settings.bookmarks = ExplorerBookmarks.rebaseBookmarks(settings.bookmarks, entry.path, renamed.path)
                settings.recentFiles = settings.recentFiles.map { r ->
                    val moved = ExplorerPaths.rebase(r.path, entry.path, renamed.path)
                    if (moved != null) ExplorerBookmarks.RecentFile(moved, File(moved).name, r.openedAt) else r
                }
                // Copies and moves that wait to be pasted follow the file or folder that was renamed.
                clip = clip?.let { held ->
                    Clip(held.files.map { f -> ExplorerPaths.rebase(f.path, entry.path, renamed.path)?.let { File(it) } ?: f }, held.move)
                }
            }
        }
    }

    private fun toggleBookmark(path: String, label: String) {
        val (updated, added) = ExplorerBookmarks.toggleBookmark(settings.bookmarks, path, label)
        settings.bookmarks = updated
        toast(if (added) activity.getString(R.string.exp_bookmarked, label) else activity.getString(R.string.exp_bookmark_removed))
    }

    /** Bookmarks or unbookmarks the folder currently open. */
    fun toggleBookmarkCurrent() {
        toggleBookmark(path, ExplorerPaths.name(path))
    }

    /** Opens a path picked from the sidebar (storage root, bookmarked folder/file, or recent file). */
    fun openPathFromSidebar(target: String) {
        val file = File(target)
        if (!reachable(target)) return
        when {
            file.isDirectory -> goTo(target)
            file.isFile -> {
                if (ArchiveBrowser.isArchive(file.name)) {
                    openTapped(file)
                } else {
                    recordOpened(file)
                    host.openFile(file)
                }
            }
            else -> toast(activity.getString(R.string.exp_path_unavailable))
        }
    }

    /** Lists what is inside [file], for an archive picked outside the explorer. */
    fun browseFromSidebar(file: File) = browseArchive(file)

    /** Asks where to extract [file], for an archive picked outside the explorer. */
    fun extractFromSidebar(file: File) = extractArchive(file)

    /** Asks how big the pieces of [file] should be, then cuts it up. */
    private fun splitArchive(file: File) {
        ArchiveDialogs.split(
            activity = activity,
            file = file,
            font = font,
            onSourceDeleted = { gone ->
                host.pathDeleted(gone.path)
                settings.recentFiles = ExplorerBookmarks.removeRecent(settings.recentFiles, gone.path)
                clip = clip?.let { held ->
                    val left = held.files.filter { f -> f.path != gone.path }
                    if (left.isEmpty()) null else Clip(left, held.move)
                }
            },
            onDone = { if (alive()) load() },
        )
    }

    /** Puts the pieces that start at [first] back into one file. */
    private fun joinPieces(first: File) {
        ArchiveDialogs.join(
            activity = activity,
            first = first,
            onPiecesDeleted = { gone ->
                gone.forEach {
                    host.pathDeleted(it.path)
                    settings.recentFiles = ExplorerBookmarks.removeRecent(settings.recentFiles, it.path)
                }
                clip = clip?.let { held ->
                    val left = held.files.filter { f -> gone.none { it.path == f.path } }
                    if (left.isEmpty()) null else Clip(left, held.move)
                }
            },
            onDone = { if (alive()) load() },
        )
    }

    /** Opens the Create archive box for [files]; [preset] is the format to start with, or null for the one used last. */
    private fun compressFiles(files: List<File>, preset: ArchiveFormat?) {
        if (files.isEmpty()) return
        ArchiveDialogs.create(
            activity = activity,
            sources = files,
            folder = File(path),
            preset = preset,
            font = font,
            onSourceDeleted = { gone ->
                host.pathDeleted(gone.path)
                settings.recentFiles = ExplorerBookmarks.removeRecent(settings.recentFiles, gone.path)
                clip = clip?.let { held ->
                    val left = held.files.filter { f -> !ExplorerPaths.isInside(f.path, gone.path) }
                    if (left.isEmpty()) null else Clip(left, held.move)
                }
            },
            onDone = { if (alive()) load() },
        )
    }

    private fun <T> eachOf(
        files: List<File>,
        cancelled: () -> Boolean = { false },
        onItem: (index: Int, file: File) -> Unit = { _, _ -> },
        step: (File) -> T,
    ): Pair<List<Pair<File, T>>, String?> {
        val done = ArrayList<Pair<File, T>>()
        for ((index, file) in files.withIndex()) {
            if (cancelled()) return done to activity.getString(R.string.exp_cancelled)
            onItem(index, file)
            try {
                done.add(file to step(file))
            } catch (e: FileOpException) {
                return done to e.message
            } catch (e: Exception) {
                return done to (e.message ?: e.javaClass.simpleName)
            }
        }
        return done to null
    }

    /** Delete permanently, or move to Trash when [toTrash] (the row menu has a separate action for each). */
    private fun delete(chosen: List<ExplorerSort.Entry>, toTrash: Boolean) {
        val useTrash = toTrash
        val targets = chosen.map { File(it.path) }
        val run = {
            val stop = AtomicBoolean(false)
            val showBusy = targets.size > 1 || chosen.any { it.isDir }
            val progress = JobProgress(JobProgress.Unit.ITEMS, if (useTrash) targets.size.toLong() else 0L)
            val box = if (showBusy) BusyDialog(activity, ui, activity.getString(if (useTrash) R.string.exp_moving_to_trash else R.string.exp_deleting)) { stop.set(true) } else null
            box?.watch(progress)
            box?.start()
            Thread {
                val (done, error) = if (useTrash) {
                    val rootOf = TrashRoots.resolver(activity)
                    eachOf(targets, cancelled = { stop.get() }, onItem = { _, f -> progress.current = f.name }) { file ->
                        ExplorerTrash.moveToTrash(file, rootOf(file), cancelled = { stop.get() }).also { progress.add(1) }
                    }
                } else {
                    // The bar counts every file and folder deleted, so they are counted first.
                    progress.current = activity.getString(R.string.exp_preparing)
                    var total = 0L
                    for (f in targets) total += FileOps.countForDelete(f, cancelled = { stop.get() }) ?: 0L
                    progress.setTotal(total)
                    eachOf(targets, cancelled = { stop.get() }) { file ->
                        FileOps.delete(file, cancelled = { stop.get() }, progress = progress)
                    }
                }
                ui.post {
                    box?.end()
                    if (!alive()) return@post
                    for ((file, _) in done) {
                        host.pathDeleted(file.path)
                        settings.recentFiles = ExplorerBookmarks.removeRecent(settings.recentFiles, file.path)
                    }
                    clip = clip?.let { held ->
                        val left = held.files.filter { f -> done.none { ExplorerPaths.isInside(f.path, it.first.path) } }
                        if (left.isEmpty()) null else Clip(left, held.move)
                    }
                    if (useTrash && done.isNotEmpty()) {
                        val items = done.mapNotNull { it.second as? ExplorerTrash.TrashItem }
                        if (items.isNotEmpty()) lastUndo = UndoBatch.Trashed(activity, items)
                    }
                    error?.let { toast(it) }
                    load()
                }
            }.start()
        }
        if (!settings.confirmDelete) {
            run()
            return
        }
        val one = chosen.singleOrNull()
        val folders = chosen.any { it.isDir }
        AppTheme.dialogBuilder(activity)
            .setTitle(
                when {
                    one != null && useTrash -> activity.getString(R.string.exp_trash_item_title, one.name)
                    one != null -> activity.getString(R.string.exp_delete_item_title, one.name)
                    useTrash -> activity.getString(R.string.exp_trash_items_title, chosen.size)
                    else -> activity.getString(R.string.exp_delete_items_title, chosen.size)
                }
            )
            .setMessage(
                activity.getString(
                    when {
                        useTrash -> R.string.exp_trash_msg
                        one != null && !one.isDir -> R.string.exp_delete_permanent_msg
                        folders -> R.string.exp_delete_folders_msg
                        else -> R.string.exp_delete_permanent_msg
                    }
                )
            )
            .setPositiveButton(activity.getString(if (useTrash) R.string.exp_move_to_trash else R.string.common_delete)) { _, _ -> run() }
            .setNegativeButton(activity.getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    /** Copy or Move: the files and folders wait under the path, to be pasted into whichever folder is opened next. */
    private fun hold(files: List<File>, move: Boolean) {
        clip = Clip(files, move)
        showNote()
    }

    /**
     * Pastes what is held into the folder showing. When a name is taken there, Settings > Tools > File explorer > Safety says
     * what to do; if it says to ask, one question is asked for the whole paste. The names are looked at off the main
     * thread, and the answer is dropped if the folder changed meanwhile.
     */
    private fun paste() {
        val held = clip ?: return
        val folder = File(path)
        val fixed = settings.clash.ops
        if (fixed != null) {
            pasteWith(held, folder, fixed)
            return
        }
        val mine = token
        Thread {
            val taken = held.files.count { FileOps.clashes(it, folder) }
            ui.post {
                if (mine != token || !alive()) return@post
                if (taken == 0) pasteWith(held, folder, FileOps.Clash.KEEP_BOTH) else askClash(held, folder, taken)
            }
        }.start()
    }

    private fun askClash(held: Clip, folder: File, taken: Int) {
        val message = if (held.files.size == 1) {
            activity.getString(R.string.exp_clash_one, held.files[0].name)
        } else {
            activity.getString(R.string.exp_clash_many, taken, held.files.size)
        }
        AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.exp_clash_title))
            .setMessage(activity.ui(message))
            .setPositiveButton(activity.getString(R.string.exp_clash_keep_both)) { _, _ -> pasteWith(held, folder, FileOps.Clash.KEEP_BOTH) }
            .setNeutralButton(activity.getString(R.string.exp_clash_replace)) { _, _ -> pasteWith(held, folder, FileOps.Clash.REPLACE) }
            .setNegativeButton(activity.getString(R.string.exp_clash_skip)) { _, _ -> pasteWith(held, folder, FileOps.Clash.SKIP) }
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun pasteWith(held: Clip, folder: File, clash: FileOps.Clash) {
        val stop = AtomicBoolean(false)
        val showBusy = held.files.size > 1 || held.files.any { it.isDirectory }
        val progress = JobProgress(JobProgress.Unit.ITEMS, held.files.size.toLong())
        val box = if (showBusy) BusyDialog(activity, ui, activity.getString(if (held.move) R.string.exp_moving else R.string.exp_copying)) { stop.set(true) }.withHide() else null
        box?.watch(progress)
        box?.start()
        Thread {
            // A move on one volume is only a rename, so it counts items; anything that copies counts bytes.
            val volumes = TrashRoots.volumes(activity)
            val rename = held.move && held.files.all { TrashRoots.sameVolume(it, folder, volumes) }
            val sizes = HashMap<File, Long>()
            if (!rename) {
                progress.current = activity.getString(R.string.exp_preparing)
                progress.begin(JobProgress.Unit.BYTES, 0L)
                var total = 0L
                for (f in held.files) {
                    val bytes = FileOps.measure(f, cancelled = { stop.get() })?.bytes ?: 0L
                    sizes[f] = bytes
                    total += bytes
                }
                progress.setTotal(total)
            }
            val (done, error) = eachOf(
                held.files,
                cancelled = { stop.get() },
                onItem = { _, f -> progress.current = f.name },
            ) { f ->
                val before = progress.done
                val result = if (held.move) FileOps.move(f, folder, clash, cancelled = { stop.get() }, progress = if (rename) null else progress)
                else FileOps.copy(f, folder, clash, cancelled = { stop.get() }, progress = progress)
                if (rename) {
                    progress.add(1)
                } else {
                    // Skipped files and renames add no bytes, so the bar is brought up to this file's size.
                    val missing = (sizes[f] ?: 0L) - (progress.done - before)
                    if (missing > 0) progress.add(missing)
                }
                result
            }
            ui.post {
                box?.end()
                if (!alive()) return@post
                if (held.move) {
                    val movedPairs = ArrayList<Pair<File, File>>()
                    for ((from, to) in done) {
                        if (to != null && to.path != from.path) {
                            host.pathMoved(from.path, to.path)
                            settings.bookmarks = ExplorerBookmarks.rebaseBookmarks(settings.bookmarks, from.path, to.path)
                            movedPairs.add(from to to)
                        }
                    }
                    if (movedPairs.isNotEmpty()) lastUndo = UndoBatch.Moved(activity, movedPairs)
                    val finished = done.map { it.first.path }.toSet()
                    val left = held.files.filter { it.path !in finished }
                    if (clip == held) clip = if (left.isEmpty()) null else Clip(left, true)
                }
                error?.let { toast(it) }
                load()
            }
        }.start()
    }

    /** Undoes the last Trash delete or Move batch from the Undo banner. */
    private fun undoLastBatch() {
        val undo = lastUndo ?: return
        lastUndo = null
        when (undo) {
            is UndoBatch.Trashed -> work({
                for (item in undo.items) ExplorerTrash.restore(item, File(item.root))
            }) { toast(activity.getString(R.string.exp_restored_from_trash)) }
            is UndoBatch.Moved -> work({
                for ((orig, current) in undo.moves) {
                    val origParent = orig.parentFile ?: continue
                    if (!origParent.exists()) origParent.mkdirs()
                    FileOps.move(current, origParent, FileOps.Clash.KEEP_BOTH)
                    host.pathMoved(current.path, orig.path)
                }
            }) { toast(activity.getString(R.string.exp_move_undone)) }
        }
    }

    /** Opens the Trash viewer dialog with Restore and Empty Trash actions. */
    fun openTrash() {
        val roots = TrashRoots.all(activity)
        val trashed = ExplorerTrash.listAll(roots)
        if (trashed.isEmpty()) {
            toast(activity.getString(R.string.exp_trash_empty))
            return
        }
        val labels = trashed.map {
            activity.getString(
                R.string.exp_trash_item_label,
                it.name,
                ExplorerSort.sizeLabel(it.size, options.decimalSizes),
                it.originalPath.substringBeforeLast('/'),
            )
        }.toTypedArray()
        AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.exp_trash_count, trashed.size))
            .setItems(labels) { _, which ->
                val item = trashed[which]
                AppTheme.dialogBuilder(activity)
                    .setTitle(item.name)
                    .setMessage(activity.getString(R.string.exp_trash_original_folder, item.originalPath.substringBeforeLast('/')))
                    .setPositiveButton(activity.getString(R.string.exp_restore)) { _, _ ->
                        work({ ExplorerTrash.restore(item, File(item.root)) }) { restored ->
                            toast(activity.getString(R.string.exp_restored_item, restored.name))
                        }
                    }
                    .setNeutralButton(activity.getString(R.string.exp_delete_permanently)) { _, _ ->
                        work({ ExplorerTrash.deleteFromTrash(item, File(item.root)) }) { toast(activity.getString(R.string.exp_deleted_permanently)) }
                    }
                    .setNegativeButton(activity.getString(R.string.common_cancel), null)
                    .show().also { AppTheme.styleDialog(it, activity) }
            }
            .setNeutralButton(activity.getString(R.string.exp_empty_trash)) { _, _ ->
                AppTheme.dialogBuilder(activity)
                    .setTitle(activity.getString(R.string.exp_empty_trash_title))
                    .setMessage(activity.getString(R.string.exp_empty_trash_msg, trashed.size))
                    .setPositiveButton(activity.getString(R.string.exp_empty_action)) { _, _ ->
                        work({ ExplorerTrash.emptyAll(roots) }) { count -> toast(activity.getString(R.string.exp_removed_items, count)) }
                    }
                    .setNegativeButton(activity.getString(R.string.common_cancel), null)
                    .show().also { AppTheme.styleDialog(it, activity) }
            }
            .setNegativeButton(activity.getString(R.string.common_close), null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    // ------------------------------------------------------------------ Find file

    /** Find file: a box to type part of a name in, and the files and folders below this one that match. */
    fun findFile() {
        if (archiveFile == null) top.openSearch() else findWithFilters()
    }

    private fun findWithFilters() {
        FindFileDialog(activity, palette, font).show(File(path)) { file ->
            if (file.isDirectory) goTo(file.path) else if (reachable(file.path)) {
                recordOpened(file)
                host.openFile(file)
            }
        }
    }

    // ------------------------------------------------------------------ access to all files

    /** True if [target] can be opened now. If not, the person is asked about the access to all files. */
    private fun reachable(target: String): Boolean {
        if (!ExplorerAccess.needsAllFiles(target, sharedRoot, appFolders) || StorageAccess.granted(activity)) return true
        waiting = target
        if (askedOnce) {
            toast(activity.getString(R.string.exp_access_needed_toast))
        } else {
            askedOnce = true
            askAccess()
        }
        return false
    }

    private fun askAccess() {
        AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.exp_access_dialog_title))
            .setMessage(activity.getString(R.string.exp_access_dialog_msg))
            .setPositiveButton(activity.getString(R.string.exp_open_settings)) { _, _ ->
                if (!StorageAccess.openSettings(activity)) toast(activity.getString(R.string.exp_open_settings_failed))
            }
            .setNegativeButton(activity.getString(R.string.exp_not_now)) { _, _ -> waiting = null }
            .setOnCancelListener { waiting = null }
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    /**
     * The line under the path: what is waiting to be pasted, or else that the access to all files is off while the
     * explorer is somewhere that needs it.
     */
    private fun showNote() {
        val waitingToPaste = clip
        noteCancel.visibility = View.GONE
        val arch = archiveFile
        if (arch != null) {
            note.visibility = View.VISIBLE
            noteText.text = activity.getString(R.string.exp_note_archive, arch.name)
            noteAction.text = activity.getString(R.string.exp_extract_all)
            noteAction.setOnClickListener { extractArchive(arch, archivePath.ifEmpty { null }) }
            noteCancel.text = activity.getString(R.string.common_close)
            noteCancel.visibility = View.VISIBLE
            noteCancel.setOnClickListener { exitArchive() }
            return
        }
        if (picking || selected.isNotEmpty()) {
            note.visibility = View.VISIBLE
            noteText.text = activity.getString(R.string.exp_note_selected, selected.size)
            noteAction.text = activity.getString(R.string.exp_actions)
            noteAction.setOnClickListener { selectionMenu() }
            noteCancel.text = activity.getString(R.string.common_cancel)
            noteCancel.visibility = View.VISIBLE
            noteCancel.setOnClickListener { clearSelection() }
            return
        }
        if (waitingToPaste != null) {
            note.visibility = View.VISIBLE
            val what = if (waitingToPaste.files.size == 1) waitingToPaste.files[0].name else activity.getString(R.string.exp_note_items, waitingToPaste.files.size)
            noteText.text = activity.getString(if (waitingToPaste.move) R.string.exp_note_moving else R.string.exp_note_copying, what)
            noteAction.text = activity.getString(R.string.exp_paste_here)
            noteAction.setOnClickListener { paste() }
            noteCancel.text = activity.getString(R.string.common_cancel)
            noteCancel.visibility = View.VISIBLE
            noteCancel.setOnClickListener {
                clip = null
                showNote()
            }
            return
        }
        val foreign = FileClipboard.held?.takeIf { it.place.kind != PlaceKind.PHONE }
        if (foreign != null) {
            note.visibility = View.VISIBLE
            noteText.text = TransferPaste.describe(activity, foreign)
            noteAction.text = activity.getString(R.string.exp_paste_here)
            noteAction.setOnClickListener {
                val folder = path
                val go = { TransferPaste.paste(activity, foreign, Place(PlaceKind.PHONE), folder) { load() } }
                if (foreign.place.kind == PlaceKind.TERMUX) host.prepareTermux(go) else go()
            }
            noteCancel.text = activity.getString(R.string.common_cancel)
            noteCancel.visibility = View.VISIBLE
            noteCancel.setOnClickListener {
                FileClipboard.held = null
                showNote()
            }
            return
        }
        val undo = lastUndo
        if (undo != null) {
            note.visibility = View.VISIBLE
            noteText.text = noteText.context.ui(undo.summary)
            noteAction.text = activity.getString(R.string.exp_undo)
            noteAction.setOnClickListener { undoLastBatch() }
            noteCancel.text = activity.getString(R.string.common_dismiss)
            noteCancel.visibility = View.VISIBLE
            noteCancel.setOnClickListener {
                lastUndo = null
                showNote()
            }
            return
        }
        val needed = !StorageAccess.granted(activity) && needsAccessHere()
        note.visibility = if (needed) View.VISIBLE else View.GONE
        if (!needed) return
        noteText.text = activity.getString(R.string.exp_note_access_off)
        noteAction.text = activity.getString(R.string.exp_allow)
        noteAction.setOnClickListener { askAccess() }
    }

    /** True when the folder showing is on the phone's storage and is not one of the app's own folders. */
    private fun needsAccessHere(): Boolean =
        ExplorerPaths.isInside(path, sharedRoot) && appFolders.none { ExplorerPaths.isInside(path, it) }

    /** Applies the Trash limits of the explorer's Safety page, away from the screen's thread. */
    private fun purgeTrash() {
        val tweaks = TweakSettings(activity)
        val days = tweaks[Tweaks.TRASH_DAYS]
        val megabytes = tweaks[Tweaks.TRASH_MB]
        if (days == 0 && megabytes == 0) return
        val roots = TrashRoots.all(activity)
        Thread {
            try {
                ExplorerTrash.purge(roots, days, megabytes)
            } catch (e: Exception) {
                ErrorLog.log(activity, "Trash clean-up", e)
            }
        }.start()
    }

    /** Call when the screen comes back: picks up a grant made in the settings, and reads the folder again. */
    fun onResume() {
        val target = waiting
        waiting = null
        if (target != null && StorageAccess.granted(activity)) {
            // What was asked for may have been a file (a tap, or a Find file result): open it, don't show it as a folder.
            if (File(target).isFile) host.openFile(File(target)) else goTo(target)
        } else {
            load()
        }
    }

    /** The folder picked in Android's picker, if it is on the phone's own storage; false when it is not. */
    fun openPicked(treeId: String): Boolean {
        val folder = ExplorerPaths.fromTreeId(treeId, sharedRoot) ?: return false
        goTo(folder)
        return true
    }

    init {
        purgeTrash()
        build()
        options.applyFolderSort(path)
        options.onChange = {
            options.recordFolderSort(path)
            if (ready) render()
        }
        load()
    }

    companion object {
        /** Where the explorer was, so it is still there when the screen is built again (a change of theme). */
        private var remembered: String? = null

        /** Whether the access to all files was asked about since the app started; it is not asked about again. */
        private var askedOnce = false

        /** What was copied or moved on the phone and waits to be pasted; it is kept in the app's one [FileClipboard]. */
        private var clip: Clip?
            get() = FileClipboard.held?.takeIf { it.place.kind == PlaceKind.PHONE }
                ?.let { held -> Clip(held.items.map { File(it.path) }, held.move) }
            set(value) {
                if (value != null) {
                    FileClipboard.held = Held(Place(PlaceKind.PHONE), value.files.map { PhoneStore.item(it) }, value.move)
                } else if (FileClipboard.held?.place?.kind == PlaceKind.PHONE) {
                    FileClipboard.held = null
                }
            }

        /** The id of Select all in the menu of the selection; the actions use their position in [RowMenu.Action] plus one. */
        private const val SELECT_ALL = 0
    }
}
