package com.whatcode.remote

import android.app.Activity
import android.content.Intent
import android.graphics.Color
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

    private val ui = Handler(Looper.getMainLooper())
    private val store by lazy { remoteStore(this) }
    private val link by lazy { remoteLink(this) }

    private var conn: RemoteConnection? = null
    private var path = "/"
    private var entries: List<RemoteEntry> = emptyList()
    private var note: String? = null
    private var loading = false
    private var generation = 0
    private var pendingUpload: ((android.net.Uri, String) -> Unit)? = null
    private var pendingDownload: ((android.net.Uri) -> Unit)? = null

    override fun render() {
        content.removeAllViews()
        val c = conn
        if (c == null) renderConnections() else renderFolder(c)
    }

    // ---------------------------------------------------------------- the list of connections

    private fun renderConnections() {
        val all = store.connections()
        content.addView(muted("Browse and edit files on your servers. Connections are made and edited under Settings > Remote connections."))
        content.addView(sectionTitle("CONNECTIONS"))
        if (all.isEmpty()) content.addView(muted("No connections yet."))
        for (c in all) {
            content.addView(row(c.name, RemoteConnection.summary(c) + if (link.isOpen(c.id)) "  \u2022 connected" else "") { open(c) })
        }
        content.addView(
            button("Manage connections", true) { startActivity(Intent(this, RemoteActivity::class.java)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(12) },
        )
    }

    private fun open(c: RemoteConnection) {
        conn = c
        path = c.startFolder
        entries = emptyList()
        note = null
        load()
    }

    // ---------------------------------------------------------------- a folder

    private fun renderFolder(c: RemoteConnection) {
        content.addView(TextView(this).apply {
            text = "${c.name}  $path"
            setTextColor(colorText)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.MIDDLE
            setPadding(0, dp(4), 0, dp(8))
        })
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun add(label: String, onClick: () -> Unit) =
            bar.addView(button(label) { onClick() }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        add("New file") { askNew(false) }
        add("New folder") { askNew(true) }
        add("Upload") { pickUpload() }
        add("Refresh") { load() }
        content.addView(bar)
        val bar2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bar2.addView(button("Open folder") { openFolder(c, path) }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), dp(4), dp(2), 0) })
        if (c.protocol.usesSsh) {
            bar2.addView(button("SSH shell") { startShell(c) }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), dp(4), dp(2), 0) })
        }
        bar2.addView(button("Disconnect") { disconnect(c) }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), dp(4), dp(2), 0) })
        content.addView(bar2)
        RemoteConnection.plainWarning(c)?.let { content.addView(TextView(this).apply { text = "Not encrypted"; setTextColor(colorAccent); textSize = 12f; setPadding(0, dp(6), 0, 0) }) }
        note?.let { content.addView(TextView(this).apply { text = it; setTextColor(colorAccent); textSize = 13f; setPadding(0, dp(8), 0, dp(4)) }) }
        if (loading) content.addView(muted("Loading\u2026"))
        RemotePaths.parent(path)?.let { up -> content.addView(row("..", "Up one folder", folder = true) { path = up; load() }) }
        val sorted = entries.sortedWith(compareBy({ !it.isFolder }, { it.name.lowercase() }))
        for (e in sorted) {
            val meta = (if (e.isFolder) "Folder" else com.whatcode.explorer.logic.ExplorerSort.sizeLabel(e.size)) + (if (e.isLink) "  \u2022 link" else "")
            content.addView(row(e.name, meta, folder = e.isFolder, onLong = { menu(c, e) }) {
                if (e.isFolder) { path = e.path; load() } else openFile(c, e)
            })
        }
        if (!loading && entries.isEmpty() && note == null) content.addView(muted("This folder is empty."))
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
        if (!e.isFolder) items.add("Open in editor" to { openFile(c, e) })
        if (e.isFolder) items.add("Open in code editor" to { openFolder(c, e.path) })
        items.add("Rename" to { askRename(e) })
        if (!e.isFolder) items.add("Download" to { pickDownload(e) })
        items.add("Delete" to { askDelete(e) })
        val d = AppTheme.dialogBuilder(this).setTitle(e.name)
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .setNegativeButton("Cancel", null).show()
        AppTheme.styleDialog(d, this)
    }

    // ---------------------------------------------------------------- jobs

    /** Runs [job] on the connection off the main thread; [done] runs on the main thread. A failure is explained by [failed]. */
    private fun <T> work(c: RemoteConnection, title: String?, again: () -> Unit, job: (RemoteClient, Transfer) -> T, done: (T) -> Unit) {
        val cancel = AtomicBoolean(false)
        val box = title?.let { BusyDialog(this, ui, it, onCancel = { cancel.set(true) }).also { b -> b.start() } }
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

    private fun failed(c: RemoteConnection, e: Throwable, again: () -> Unit) {
        loading = false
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
            entries = list
            render()
        }
    }

    /** Hands the folder [folderPath] of the server to the editor as its folder, and closes this screen. */
    private fun openFolder(c: RemoteConnection, folderPath: String) {
        RemoteHandoff.folder = com.whatcode.files.FolderSource.Remote(c.id, c.name, folderPath)
        setResult(Activity.RESULT_OK)
        finish()
    }

    private fun openFile(c: RemoteConnection, e: RemoteEntry) {
        RemoteDocument.tooBig(e.size)?.let { return toast(it) }
        work(c, "Opening ${e.name}", { openFile(c, e) }, { client, t ->
            val out = ByteArrayOutputStream()
            client.download(e.path, out, t)
            out.toByteArray() to client.stat(e.path)
        }) { (bytes, now) ->
            when (val o = RemoteDocument.open(bytes, bytes.size.toLong())) {
                is com.whatcode.termuxfiles.TermuxDocument.Opened.Editable -> {
                    val ref = RemoteDocument.Ref(e.path, now?.modified ?: e.modified, c.id, bytes.size.toLong())
                    RemoteHandoff.file = RemoteHandoff.OpenFile(ref, o.text, o.spec)
                    setResult(Activity.RESULT_OK)
                    finish()
                }
                is com.whatcode.termuxfiles.TermuxDocument.Opened.ReadOnly -> toast("${e.name} cannot be edited here without changing it. Download it instead.")
                else -> toast("${e.name} is not a text file. Download it instead.")
            }
        }
    }

    private fun askNew(folder: Boolean) {
        val c = conn ?: return
        ask(if (folder) "New folder" else "New file", "") { name ->
            RemotePaths.nameProblem(name)?.let { return@ask toast(it) }
            val target = RemotePaths.child(path, name)
            work(c, "Creating $name", { askNew(folder) }, { client, _ ->
                if (client.stat(target) != null) throw RemoteException(FailureKind.EXISTS, "$name already exists here.")
                if (folder) client.makeFolder(target) else client.upload(target, ByteArrayInputStream(ByteArray(0)))
            }) { load() }
        }
    }

    private fun askRename(e: RemoteEntry) {
        val c = conn ?: return
        ask("Rename", e.name) { name ->
            RemotePaths.nameProblem(name)?.let { return@ask toast(it) }
            val target = RemotePaths.child(RemotePaths.parent(e.path) ?: "/", name)
            work(c, "Renaming", { askRename(e) }, { client, _ ->
                if (client.stat(target) != null) throw RemoteException(FailureKind.EXISTS, "$name already exists here.")
                client.rename(e.path, target)
            }) { load() }
        }
    }

    private fun askDelete(e: RemoteEntry) {
        val c = conn ?: return
        val d = AppTheme.dialogBuilder(this).setTitle("Delete ${e.name}?")
            .setMessage(if (e.isFolder) "The folder and everything in it are deleted from the server. This cannot be undone." else "The file is deleted from the server. This cannot be undone.")
            .setPositiveButton("Delete") { _, _ ->
                val cancel = AtomicBoolean(false)
                work(c, "Deleting ${e.name}", { askDelete(e) }, { client, _ -> RemoteJobs.deleteTree(client, e) { cancel.get() } }) { load() }
            }
            .setNegativeButton("Cancel", null).show()
        AppTheme.styleDialog(d, this)
    }

    private fun pickUpload() {
        pendingUpload = { uri, name ->
            val c = conn
            if (c != null) {
                val target = RemotePaths.child(path, name)
                work(c, "Uploading $name", { pickUpload() }, { client, t ->
                    val input = contentResolver.openInputStream(uri) ?: throw RemoteException(FailureKind.FAILED, "That file could not be read.")
                    input.use { client.upload(target, it, t) }
                }) { load() }
            }
        }
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_UPLOAD)
    }

    private fun pickDownload(e: RemoteEntry) {
        val c = conn ?: return
        pendingDownload = { uri ->
            work(c, "Downloading ${e.name}", { pickDownload(e) }, { client, t ->
                val out = contentResolver.openOutputStream(uri, "wt") ?: throw RemoteException(FailureKind.FAILED, "That place could not be written.")
                out.use { client.download(e.path, it, t) }
            }) { toast("Downloaded ${e.name}") }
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
        setResult(Activity.RESULT_OK)
        finish()
    }

    private fun disconnect(c: RemoteConnection) {
        link.forget(c.id)
        conn = null
        render()
    }

    // ---------------------------------------------------------------- questions

    private fun askTrust(c: RemoteConnection, u: UntrustedServer, again: () -> Unit) {
        val what = if (c.protocol.usesSsh) "host key" else "certificate"
        val d = AppTheme.dialogBuilder(this).setTitle(if (c.protocol.usesSsh) "Trust this server?" else "Trust this certificate?")
            .setMessage("This is the first time you connect to ${c.host}:${c.port}. Its $what is:\n\n${u.identity.details}\n\nTrust it only if you know it is your server.")
            .setPositiveButton("Trust") { _, _ -> store.trust(c.id, u.identity.fingerprint); again() }
            .setNegativeButton("Do not trust") { _, _ -> note = "Not trusted, so nothing was sent to the server."; render() }
            .show()
        AppTheme.styleDialog(d, this)
    }

    private fun askPassword(c: RemoteConnection, again: () -> Unit) {
        val input = EditText(this).apply {
            hint = "Password for ${c.user.ifBlank { "this server" }}"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val d = AppTheme.dialogBuilder(this).setTitle("Password").setView(frame(input))
            .setPositiveButton("Connect") { _, _ ->
                val typed = input.text.toString()
                if (typed.isNotEmpty()) { link.typePassword(c, typed); again() }
            }
            .setNegativeButton("Cancel") { _, _ -> note = "Cancelled."; render() }
            .show()
        AppTheme.styleDialog(d, this)
    }

    private fun warnChanged(c: RemoteConnection, f: RemoteFailure, again: () -> Unit) {
        val d = AppTheme.dialogBuilder(this).setTitle("Warning: the server has changed")
            .setMessage(f.message + "\n\nSomeone may be pretending to be your server. Do not go on unless you know it was reinstalled or got a new key. Nothing was sent to it.")
            .setPositiveButton("Keep refusing", null)
            .setNeutralButton("Forget the old one") { _, _ -> store.trust(c.id, null); link.forget(c.id); again() }
            .show()
        AppTheme.styleDialog(d, this)
    }

    private fun ask(title: String, initial: String, ok: (String) -> Unit) {
        val input = EditText(this).apply { setSingleLine(); setText(initial); setSelection(initial.length) }
        val d = AppTheme.dialogBuilder(this).setTitle(title).setView(frame(input))
            .setPositiveButton("OK") { _, _ -> ok(input.text.toString().trim()) }
            .setNegativeButton("Cancel", null).show()
        AppTheme.styleDialog(d, this)
    }

    private fun frame(v: android.view.View) = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(v) }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val c = conn
        if (c == null) return super.onBackPressed()
        val up = RemotePaths.parent(path)
        if (up != null) { path = up; load() } else { conn = null; render() }
    }

    private companion object {
        const val REQ_UPLOAD = 11
        const val REQ_DOWNLOAD = 12
    }
}
