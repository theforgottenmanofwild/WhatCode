package com.whatcode.remote

import com.whatcode.ui.Icon
import com.whatcode.explorer.logic.SearchKind
import com.whatcode.explorer.logic.ExplorerSort
import com.whatcode.explorer.PlacesPopup
import com.whatcode.explorer.otherPlaces
import com.whatcode.explorer.ExplorerTopBar
import com.whatcode.explorer.ExplorerSheet
import com.whatcode.explorer.ExplorerRows
import com.whatcode.explorer.ExplorerOptions
import java.io.OutputStream
import java.io.FilterOutputStream
import com.whatcode.files.JobProgress
import com.whatcode.tools.Tool
import com.whatcode.tools.ToolFrame
import com.whatcode.ui.ui
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.view.MotionEvent
import com.whatcode.explorer.ExplorerSettings
import com.whatcode.explorer.PullToRefresh
import com.whatcode.files.transfer.FileClipboard
import com.whatcode.files.transfer.Held
import com.whatcode.files.transfer.Place
import com.whatcode.files.transfer.PlaceKind
import com.whatcode.files.transfer.ServerStore
import com.whatcode.files.transfer.TransferPaste
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.settings.RemoteActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.BusyDialog
import com.whatcode.ui.SettingsPage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The Remote files screen: the saved connections, and after a tap the folders and files of the server. A tap on a file
 * opens it in a tab of the editor, which saves back to the server; the menu of a row renames, deletes or downloads it,
 * and the buttons make a file or folder, upload, open an SSH shell and hang up. Every network job runs off the main
 * thread, with a Cancel for the long ones. Passwords typed here are only kept in memory.
 */
class RemoteFilesActivity : SettingsPage("Remote files") {

    override val tool get() = Tool.REMOTE

    /** 0 is the connections, 1 the files of the one that is open. */
    private var shownPage = 0

    override fun makeFrame() = ToolFrame(this, Tool.REMOTE, listOf(R.string.schema_page_connections, R.string.remote_page_files), { shownPage }, {
        shownPage = it
        render()
    })

    override val emptyExperimental: Boolean get() = false

    private val ui = Handler(Looper.getMainLooper())
    private val store by lazy { remoteStore(this) }
    private val link by lazy { remoteLink(this) }

    /** Reads the folder of the server again when it is pulled down; null until the page is built. */
    private var pull: PullToRefresh? = null

    private var conn: RemoteConnection? = null
    private var path = "/"
    private var entries: List<RemoteEntry> = emptyList()
    private var note: String? = null
    private var loading = false
    private var generation = 0
    private var pendingUpload: ((android.net.Uri, String) -> Unit)? = null
    private var pendingDownload: ((android.net.Uri) -> Unit)? = null

    /** Puts the pull to refresh indicator over the page, once it has been laid out. */
    private fun addPull() {
        if (pull != null) return
        val parent = scroll.parent as? ViewGroup ?: return
        val made = PullToRefresh(this, palette) { load() }
        val at = parent.indexOfChild(scroll)
        val params = scroll.layoutParams
        parent.removeView(scroll)
        val over = FrameLayout(this)
        over.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        over.addView(made.view, made.layoutParams())
        parent.addView(over, at, params)
        pull = made
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val p = pull
        if (p != null && shownPage == 1 && conn != null && ExplorerSettings(this).pullToRefresh) {
            val box = Rect()
            val inside = scroll.getGlobalVisibleRect(box) && box.contains(event.rawX.toInt(), event.rawY.toInt())
            // A touch that starts outside the list (the top bar, the side bar) is not a pull.
            if (event.actionMasked == MotionEvent.ACTION_DOWN) pullTouch = inside
            if (pullTouch && p.onTouch(scroll, event) && event.actionMasked == MotionEvent.ACTION_UP) {
                val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
                return true
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private var pullTouch = false

    override fun render() {
        content.post { addPull() }
        content.removeAllViews()
        val c = conn
        when {
            shownPage == 0 -> renderConnections()
            c == null -> content.addView(muted(getString(R.string.remote_pick_connection)))
            else -> renderFolder(c)
        }
    }

    // ---------------------------------------------------------------- the list of connections

    private fun renderConnections() {
        val all = store.connections()
        content.addView(muted(getString(R.string.remote_files_intro)))
        content.addView(sectionTitle(getString(R.string.remote_connections_header)))
        if (all.isEmpty()) content.addView(muted(getString(R.string.remote_no_connections)))
        for (c in all) {
            content.addView(row(c.name, RemoteConnection.summary(c) + if (link.isOpen(c.id)) getString(R.string.remote_connected_suffix) else "") { open(c) })
        }
        content.addView(
            button(getString(R.string.remote_manage_connections), true) { startActivity(Intent(this, RemoteActivity::class.java)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(12) },
        )
    }

    private fun open(c: RemoteConnection) {
        conn = c
        shownPage = 1
        path = c.startFolder
        entries = emptyList()
        note = null
        load()
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        // Opened for one server, from the list of places on another screen.
        val wanted = intent.getStringExtra(EXTRA_SERVER) ?: return
        if (!com.whatcode.tools.Tools.on(Tool.REMOTE)) return
        store.connections().firstOrNull { it.id == wanted }?.let(::open)
    }

    /** This server's top folders, then the phone, Termux and the other servers. */
    private fun placesMenu(c: RemoteConnection, anchor: android.view.View) {
        val here = listOf(PlacesPopup.Place(c.name, c.startFolder), PlacesPopup.Place("/", "/"))
        val others = otherPlaces(
            this,
            phone = { leaveFor(com.whatcode.MainActivity.PLACE_PHONE, it) },
            termux = { leaveFor(com.whatcode.MainActivity.PLACE_TERMUX, null) },
            server = ::open,
            current = c.id,
        )
        PlacesPopup(this, palette).show(anchor, here + others, null, {}) { to -> path = to; load() }
    }

    /** Back to the main window, on its phone or Termux files. What was copied stays on hold. */
    private fun leaveFor(place: String, folder: String?) {
        startActivity(
            android.content.Intent(this, com.whatcode.MainActivity::class.java)
                .putExtra(com.whatcode.MainActivity.EXTRA_PLACE, place)
                .putExtra(com.whatcode.MainActivity.EXTRA_PLACE_FOLDER, folder)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }

    // ---------------------------------------------------------------- a folder

    private fun renderFolder(c: RemoteConnection) {
        val up = RemotePaths.parent(path)
        val top = ExplorerTopBar(
            this, palette,
            onTitle = { placesMenu(c, it) },
            onView = { viewMenu(it) },
            onMore = { folderSheet(c) },
            onSearch = { query, kind -> listRows(c, query, kind) },
            onSearchClosed = { listRows(c, "", null) },
        )
        top.set(if (up == null) c.name else path.trimEnd('/').substringAfterLast('/'), up ?: path, false) {
            if (up == null) innerBack() else { path = up; load() }
        }
        content.addView(top.view)
        RemoteConnection.plainWarning(c)?.let { content.addView(TextView(this).apply { text = getString(R.string.remote_not_encrypted); setTextColor(colorAccent); textSize = 12f; setPadding(0, dp(6), 0, 0) }) }
        FileClipboard.held?.let { held -> addPaste(c, held) }
        note?.let { content.addView(TextView(this).apply { text = it; setTextColor(colorAccent); textSize = 13f; setPadding(0, dp(8), 0, dp(4)) }) }
        if (loading) content.addView(muted(getString(R.string.remote_loading)))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        remoteRows = list
        content.addView(list)
        listRows(c, "", null)
        if (!loading && entries.isEmpty() && note == null) content.addView(muted(getString(R.string.remote_folder_empty)))
    }

    private var remoteRows: LinearLayout? = null
    private var newestFirst = false
    private var sortKey = ExplorerSort.Key.NAME

    /** Draws the rows of the folder that fit the search, without redrawing the bar above them. */
    private fun listRows(c: RemoteConnection, query: String, kind: SearchKind?) {
        val list = remoteRows ?: return
        list.removeAllViews()
        val options = ExplorerOptions(this)
        val painter = ExplorerRows(this, palette, Typeface.DEFAULT)
        val look = painter.remoteLook(options, emptySet(), selectable = false)
        fun add(entry: ExplorerSort.Entry?, onClick: () -> Unit, onLong: (() -> Unit)?) {
            val line = painter.row(entry, look, null, {}, { _, _ -> })
            line.setOnClickListener { onClick() }
            if (onLong != null) line.setOnLongClickListener { onLong(); true }
            list.addView(line)
        }
        val searched = query.isNotBlank() || kind != null
        val up = RemotePaths.parent(path)
        if (up != null && !searched) add(null, { path = up; load() }, null)
        val byPath = entries.associateBy { it.path }
        val shown = entries
            .filter { it.name.contains(query.trim(), ignoreCase = true) && (kind == null || kind.matches(it.name, it.isFolder)) }
            .map { ExplorerSort.Entry(it.name, it.path, it.isFolder, it.size, it.modified) }
        for (entry in ExplorerSort.arrange(shown, sortKey, newestFirst, true)) {
            val e = byPath.getValue(entry.path)
            add(entry, { if (e.isFolder) { path = e.path; load() } else openFile(c, e) }, { menu(c, e) })
        }
    }

    private fun viewMenu(anchor: android.view.View) {
        val popup = AppTheme.popup(this, anchor, android.view.Gravity.END)
        val keys = listOf(ExplorerSort.Key.NAME, ExplorerSort.Key.SIZE, ExplorerSort.Key.DATE)
        val labels = listOf(R.string.termux_sort_name, R.string.termux_sort_size, R.string.termux_sort_date)
        labels.forEachIndexed { i, label -> popup.menu.add(0, i, i, getString(label)) }
        popup.menu.add(0, 3, 3, getString(R.string.termux_reverse_order))
        popup.setOnMenuItemClickListener { item ->
            if (item.itemId == 3) newestFirst = !newestFirst else sortKey = keys[item.itemId]
            render()
            true
        }
        popup.show()
    }

    private fun folderSheet(c: RemoteConnection) {
        val items = arrayListOf(
            ExplorerSheet.Item(Icon.FILE, getString(R.string.remote_new_file)) { askNew(false) },
            ExplorerSheet.Item(Icon.FOLDER, getString(R.string.remote_new_folder)) { askNew(true) },
            ExplorerSheet.Item(Icon.UP, getString(R.string.remote_upload)) { pickUpload() },
            ExplorerSheet.Item(Icon.REDO, getString(R.string.remote_refresh)) { load() },
            ExplorerSheet.Item(Icon.CODE, getString(R.string.remote_open_folder)) { openFolder(c, path) },
        )
        if (c.protocol.usesSsh) items.add(ExplorerSheet.Item(Icon.TERMINAL, getString(R.string.remote_ssh_shell)) { startShell(c) })
        items.add(ExplorerSheet.Item(Icon.CLOSE, getString(R.string.remote_disconnect)) { disconnect(c) })
        ExplorerSheet(this, palette).show(c.name, items)
    }

    /** The line that offers to paste what was copied or moved, here or on another screen. */
    private fun addPaste(c: RemoteConnection, held: Held) {
        content.addView(muted(TransferPaste.describe(this, held)))
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun add(label: String, onClick: () -> Unit) =
            bar.addView(button(label) { onClick() }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        add(getString(R.string.exp_paste_here)) {
            val folder = path
            TransferPaste.paste(this, held, Place(PlaceKind.SERVER, c.id, c.name), folder) { load() }
        }
        add(getString(R.string.common_cancel)) {
            FileClipboard.held = null
            render()
        }
        content.addView(bar)
    }

    private fun hold(c: RemoteConnection, e: RemoteEntry, move: Boolean) {
        FileClipboard.held = Held(Place(PlaceKind.SERVER, c.id, c.name), listOf(ServerStore.item(e)), move)
        render()
    }

    private fun row(title: String, meta: String, folder: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
            background = AppTheme.pressable(this@RemoteFilesActivity, Color.TRANSPARENT, palette.ripple, 0f)
            addView(TextView(this@RemoteFilesActivity).apply {
                text = if (folder && title != "..") "$title/" else title
                setTextColor(if (folder) colorAccent else colorText)
                textSize = 15f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
            })
            addView(muted(meta))
            setOnClickListener { onClick() }
            if (onLong != null) setOnLongClickListener { onLong(); true }
        }

    private fun menu(c: RemoteConnection, e: RemoteEntry) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (!e.isFolder) items.add(getString(R.string.remote_open_in_editor) to { openFile(c, e) })
        if (e.isFolder) items.add(getString(R.string.remote_open_in_code_editor) to { openFolder(c, e.path) })
        items.add(getString(R.string.common_rename) to { askRename(e) })
        items.add(getString(R.string.transfer_copy) to { hold(c, e, move = false) })
        items.add(getString(R.string.transfer_move) to { hold(c, e, move = true) })
        if (!e.isFolder) items.add(getString(R.string.remote_download) to { pickDownload(e) })
        items.add(getString(R.string.common_delete) to { askDelete(e) })
        val icons = items.map { (label, _) ->
            when (label) {
                getString(R.string.common_rename) -> Icon.RENAME
                getString(R.string.transfer_copy) -> Icon.COPY
                getString(R.string.transfer_move) -> Icon.CUT
                getString(R.string.common_delete) -> Icon.TRASH
                getString(R.string.remote_download) -> Icon.COMPRESS
                else -> Icon.CODE
            }
        }
        ExplorerSheet(this, palette).show(e.name, items.mapIndexed { n, item -> ExplorerSheet.Item(icons[n], item.first, item.second) })
    }

    // ---------------------------------------------------------------- jobs

    /** Runs [job] on the connection off the main thread; [done] runs on the main thread. A failure is explained by [failed]. */
    private fun <T> work(c: RemoteConnection, title: String?, again: () -> Unit, job: (RemoteClient, Transfer) -> T, progress: JobProgress? = null, done: (T) -> Unit) {
        val cancel = AtomicBoolean(false)
        val box = title?.let { BusyDialog(this, ui, it, onCancel = { cancel.set(true) }).also { b ->
            progress?.let(b::watch)
            b.start()
        } }
        val transfer = object : Transfer { override val cancelled: Boolean get() = cancel.get() }
        Thread {
            try {
                val r = link.session(c).run(retry = true) { job(it, transfer) }
                ui.post { box?.end(); if (!isFinishing && !cancel.get()) done(r) }
            } catch (e: Throwable) {
                ui.post { box?.end(); if (!isFinishing && !cancel.get()) failed(c, e, again) }
            }
        }.start()
    }

    private fun counting(to: OutputStream, progress: JobProgress): OutputStream = object : FilterOutputStream(to) {
        override fun write(b: Int) {
            out.write(b)
            progress.add(1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            progress.add(len.toLong())
        }
    }

    private fun failed(c: RemoteConnection, e: Throwable, again: () -> Unit) {
        loading = false
        pull?.done()
        if (e is UntrustedServer) return askTrust(c, e, again)
        val f = (e as? RemoteException)?.failure ?: RemoteErrors.map(e, c.host)
        when (f.kind) {
            FailureKind.NEEDS_PASSWORD -> return askPassword(c, again)
            FailureKind.HOST_KEY_CHANGED, FailureKind.CERT_CHANGED -> warnChanged(c, f, again)
            FailureKind.CANCELLED -> {}
            else -> {}
        }
        note = f.message
        render()
    }

    private fun load() {
        val c = conn ?: return
        val mine = ++generation
        loading = true
        note = null
        render()
        work(c, null, { load() }, { client, _ -> client.list(path) }) { list ->
            if (mine != generation) return@work
            loading = false
            pull?.done()
            entries = list
            render()
        }
    }

    /** Hands the folder [folderPath] of the server to the editor as its folder, and closes this screen. */
    private fun openFolder(c: RemoteConnection, folderPath: String) {
        RemoteHandoff.folder = com.whatcode.files.FolderSource.Remote(c.id, c.name, folderPath)
        handBack()
    }

    private fun openFile(c: RemoteConnection, e: RemoteEntry) {
        RemoteDocument.tooBig(e.size)?.let { return toast(it) }
        val progress = JobProgress()
        progress.current = e.name
        work(c, getString(R.string.remote_opening_file, e.name), { openFile(c, e) }, { client, t ->
            val out = ByteArrayOutputStream()
            progress.begin(JobProgress.Unit.BYTES, e.size)
            client.download(e.path, counting(out, progress), t)
            out.toByteArray() to client.stat(e.path)
        }, progress) { (bytes, now) ->
            when (val o = RemoteDocument.open(bytes, bytes.size.toLong())) {
                is com.whatcode.termuxfiles.TermuxDocument.Opened.Editable -> {
                    val ref = RemoteDocument.Ref(e.path, now?.modified ?: e.modified, c.id, bytes.size.toLong())
                    RemoteHandoff.file = RemoteHandoff.OpenFile(ref, o.text, o.spec)
                    handBack()
                }
                is com.whatcode.termuxfiles.TermuxDocument.Opened.ReadOnly -> toast(getString(R.string.remote_cannot_edit_file, e.name))
                else -> toast(getString(R.string.remote_not_text_file, e.name))
            }
        }
    }

    private fun askNew(folder: Boolean) {
        val c = conn ?: return
        ask(if (folder) getString(R.string.remote_new_folder) else getString(R.string.remote_new_file), "") { name ->
            RemotePaths.nameProblem(name)?.let { return@ask toast(it) }
            val target = RemotePaths.child(path, name)
            work(c, getString(R.string.remote_creating, name), { askNew(folder) }, { client, _ ->
                if (client.stat(target) != null) throw RemoteException(FailureKind.EXISTS, getString(R.string.remote_already_exists, name))
                if (folder) client.makeFolder(target) else client.upload(target, ByteArrayInputStream(ByteArray(0)))
            }) { load() }
        }
    }

    private fun askRename(e: RemoteEntry) {
        val c = conn ?: return
        ask(getString(R.string.common_rename), e.name) { name ->
            RemotePaths.nameProblem(name)?.let { return@ask toast(it) }
            val target = RemotePaths.child(RemotePaths.parent(e.path) ?: "/", name)
            work(c, getString(R.string.remote_renaming), { askRename(e) }, { client, _ ->
                if (client.stat(target) != null) throw RemoteException(FailureKind.EXISTS, getString(R.string.remote_already_exists, name))
                client.rename(e.path, target)
            }) { load() }
        }
    }

    private fun askDelete(e: RemoteEntry) {
        val c = conn ?: return
        val d = AppTheme.dialogBuilder(this).setTitle(getString(R.string.remote_delete_item_title, e.name))
            .setMessage(if (e.isFolder) getString(R.string.remote_delete_folder_message) else getString(R.string.remote_delete_file_message))
            .setPositiveButton(getString(R.string.common_delete)) { _, _ ->
                val cancel = AtomicBoolean(false)
                work(c, getString(R.string.remote_deleting_item, e.name), { askDelete(e) }, { client, _ -> RemoteJobs.deleteTree(client, e) { cancel.get() } }) { load() }
            }
            .setNegativeButton(getString(R.string.common_cancel), null).show()
        AppTheme.styleDialog(d, this)
    }

    private fun pickUpload() {
        pendingUpload = { uri, name ->
            val c = conn
            if (c != null) {
                val target = RemotePaths.child(path, name)
                work(c, getString(R.string.remote_uploading, name), { pickUpload() }, { client, t ->
                    val input = contentResolver.openInputStream(uri) ?: throw RemoteException(FailureKind.FAILED, getString(R.string.remote_read_failed))
                    input.use { client.upload(target, it, t) }
                }) { load() }
            }
        }
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_UPLOAD)
    }

    private fun pickDownload(e: RemoteEntry) {
        val c = conn ?: return
        pendingDownload = { uri ->
            val progress = JobProgress()
            progress.current = e.name
            work(c, getString(R.string.remote_downloading, e.name), { pickDownload(e) }, { client, t ->
                val out = contentResolver.openOutputStream(uri, "wt") ?: throw RemoteException(FailureKind.FAILED, getString(R.string.remote_write_failed))
                progress.begin(JobProgress.Unit.BYTES, e.size)
                counting(out, progress).use { client.download(e.path, it, t) }
            }, progress) { toast(getString(R.string.remote_downloaded, e.name)) }
        }
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_TITLE, e.name), REQ_DOWNLOAD)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            REQ_UPLOAD -> {
                var name = "upload"
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) ?: name }
                pendingUpload?.invoke(uri, name)
            }
            REQ_DOWNLOAD -> pendingDownload?.invoke(uri)
        }
    }

    private fun startShell(c: RemoteConnection) {
        RemoteHandoff.shellFor = c.id
        handBack()
    }

    private fun disconnect(c: RemoteConnection) {
        link.forget(c.id)
        conn = null
        shownPage = 0
        render()
    }

    // ---------------------------------------------------------------- questions

    private fun askTrust(c: RemoteConnection, u: UntrustedServer, again: () -> Unit) {
        val what = if (c.protocol.usesSsh) getString(R.string.remote_host_key) else getString(R.string.remote_certificate)
        val d = AppTheme.dialogBuilder(this).setTitle(if (c.protocol.usesSsh) getString(R.string.remote_trust_server_title) else getString(R.string.remote_trust_cert_title))
            .setMessage(getString(R.string.remote_trust_message, c.host, c.port, what, u.identity.details))
            .setPositiveButton(getString(R.string.remote_trust)) { _, _ -> store.trust(c.id, u.identity.fingerprint); again() }
            .setNegativeButton(getString(R.string.remote_do_not_trust)) { _, _ -> note = getString(R.string.remote_not_trusted); render() }
            .show()
        AppTheme.styleDialog(d, this)
    }

    private fun askPassword(c: RemoteConnection, again: () -> Unit) {
        val input = EditText(this).apply {
            hint = getString(R.string.remote_password_for, c.user.ifBlank { getString(R.string.remote_this_server) })
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val d = AppTheme.dialogBuilder(this).setTitle(getString(R.string.remote_password)).setView(frame(input))
            .setPositiveButton(getString(R.string.remote_connect)) { _, _ ->
                val typed = input.text.toString()
                if (typed.isNotEmpty()) { link.typePassword(c, typed); again() }
            }
            .setNegativeButton(getString(R.string.common_cancel)) { _, _ -> note = getString(R.string.remote_cancelled); render() }
            .show()
        AppTheme.styleDialog(d, this)
    }

    private fun warnChanged(c: RemoteConnection, f: RemoteFailure, again: () -> Unit) {
        val d = AppTheme.dialogBuilder(this).setTitle(getString(R.string.remote_server_changed_title))
            .setMessage(getString(R.string.remote_server_changed_message, f.message))
            .setPositiveButton(getString(R.string.remote_keep_refusing), null)
            .setNeutralButton(getString(R.string.remote_forget_old)) { _, _ -> store.trust(c.id, null); link.forget(c.id); again() }
            .show()
        AppTheme.styleDialog(d, this)
    }

    private fun ask(title: String, initial: String, ok: (String) -> Unit) {
        val input = EditText(this).apply { setSingleLine(); setText(initial); setSelection(initial.length) }
        val d = AppTheme.dialogBuilder(this).setTitle(title).setView(frame(input))
            .setPositiveButton(getString(R.string.remote_ok)) { _, _ -> ok(input.text.toString().trim()) }
            .setNegativeButton(getString(R.string.common_cancel), null).show()
        AppTheme.styleDialog(d, this)
    }

    private fun frame(v: android.view.View) = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(v) }
    private fun toast(s: String) = Toast.makeText(this, this.ui(s), Toast.LENGTH_LONG).show()

    override fun innerBack(): Boolean {
        if (shownPage == 0) return false
        val up = if (conn == null) null else RemotePaths.parent(path)
        if (up != null) {
            path = up
            load()
        } else {
            conn = null
            shownPage = 0
            render()
        }
        return true
    }

    /** Back to the main window, which takes what was put in [RemoteHandoff]. */
    private fun handBack() {
        startActivity(
            android.content.Intent(this, com.whatcode.MainActivity::class.java)
                .putExtra(com.whatcode.tools.Tools.EXTRA_REMOTE, true)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    companion object {
        /** The id of the server to show at once. */
        const val EXTRA_SERVER = "remote_server"
        private const val REQ_UPLOAD = 11
        private const val REQ_DOWNLOAD = 12
    }
}
