package com.whatcode.settings

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.ErrorLog
import com.whatcode.git.GitUi
import com.whatcode.settings.sync.Force
import com.whatcode.settings.sync.Outcome
import com.whatcode.settings.sync.Place
import com.whatcode.settings.sync.SafTarget
import com.whatcode.settings.sync.SettingsSync
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage
import java.text.DateFormat
import java.util.Date

/**
 * Settings > Settings sync: the switch, the folder or file where the settings are kept in step, how
 * the last pass ended, and the buttons for a pass at once and for settling a conflict. The rules are in
 * [com.whatcode.settings.sync.SyncPlan] and [com.whatcode.settings.sync.SyncEngine].
 */
class SettingsSyncActivity : SettingsPage("Settings sync") {

    private val sync by lazy { SettingsSync.settings(this) }

    override fun onResume() {
        super.onResume()
        SettingsSync.onResult = { if (built) render() }
    }

    override fun onPause() {
        SettingsSync.onResult = null
        super.onPause()
    }

    override fun render() {
        content.removeAllViews()
        content.addView(
            muted(
                "Keeps your settings and your snippets the same on your devices, through a file that you choose. " +
                    "It holds what a settings backup holds (see Import and export), and never your keys or tokens, " +
                    "your files, your folder or your open tabs. The commands of language servers on a server and the " +
                    "initialization options stay as they are on each device."
            )
        )
        switchRow(
            "Keep settings in step", sync.enabled,
            "Off until you turn it on. When the app comes to the front it looks at the file, and when you leave a screen " +
                "whose settings changed it saves them. If only one side changed, the other follows. If both changed, " +
                "nothing is overwritten and you are asked. WhatCode sends nothing anywhere itself: the file stays where " +
                "you put it, and whatever copies it between devices is up to you.",
        ) {
            sync.enabled = it
            if (it && sync.place != null) SettingsSync.syncNow(this)
            render()
        }

        content.addView(sectionTitle("PLACE"))
        val place = sync.place
        content.addView(
            muted(
                if (place == null) "No place is chosen. Choose a folder (the file is made in it), or a file."
                else (if (place.kind == Place.Kind.FOLDER) "Folder: " else "File: ") + place.label +
                    if (place.kind == Place.Kind.FOLDER) "\nThe file is called ${SafTarget.FILE_NAME}." else ""
            )
        )
        action("Choose a folder") { pickFolder() }
        action("Create a file") { pickNewFile() }
        action("Choose an existing file") { pickExistingFile() }
        if (place != null) action("Stop using this place") { forget(place) }

        if (place != null) statusSection(place)

        defaultsSection(
            question = "Turn settings sync off and stop using the chosen place? The file is not changed or deleted.",
            done = "Settings sync returned to default",
        ) {
            sync.place?.let { release(it) }
            sync.reset()
        }
    }

    private fun statusSection(place: Place) {
        content.addView(sectionTitle("STATUS"))
        content.addView(muted(status()))
        action("Sync now") { SettingsSync.syncNow(this) }
        when (sync.lastOutcome) {
            Outcome.CONFLICT -> {
                action("Use the settings of this device") {
                    confirm("Replace the file?", "The settings in the file are replaced with the ones on this device.", "Replace the file") {
                        SettingsSync.syncNow(this, Force.SEND)
                    }
                }
                action("Use the settings in the file") {
                    confirm("Replace the settings here?", "Your settings are replaced with the ones in the file.", "Replace my settings") {
                        SettingsSync.syncNow(this, Force.RECEIVE)
                    }
                }
            }
            Outcome.BLOCKED -> action("Replace the file with my settings") {
                confirm(
                    "Overwrite the file?",
                    "The file is not a WhatCode settings file, or it was damaged. This writes your settings over what is in it.",
                    "Overwrite",
                ) { SettingsSync.syncNow(this, Force.SEND) }
            }
            else -> {}
        }
    }

    private fun status(): String {
        val words = sync.lastWords
        if (words.isEmpty()) return "Nothing has been synced yet."
        val at = sync.lastAt
        val when_ = if (at > 0) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at)) + "\n" else ""
        return when_ + words
    }

    // ------------------------------------------------------------------ choosing a place

    private fun grant(i: Intent) = i.addFlags(
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
    )

    private fun start(i: Intent, request: Int) {
        try {
            startActivityForResult(grant(i), request)
        } catch (e: Exception) {
            GitUi.toast(this, "No app can pick that here.")
        }
    }

    private fun pickFolder() = start(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_FOLDER)

    private fun pickNewFile() = start(
        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = SafTarget.MIME
            putExtra(Intent.EXTRA_TITLE, SafTarget.FILE_NAME)
        },
        REQ_NEW,
    )

    private fun pickExistingFile() = start(
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        },
        REQ_EXISTING,
    )

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        val kind = if (requestCode == REQ_FOLDER) Place.Kind.FOLDER else Place.Kind.FILE
        // The place has to stay usable after the app is closed, until the person stops using it.
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (e: Exception) {
            ErrorLog.log(applicationContext, "Keeping access to the sync place", e)
            return GitUi.toast(this, "That place cannot be kept for later. Choose another.")
        }
        val chosen = Place.of(kind, uri.toString(), labelOf(kind, uri))
        if (chosen == null) return GitUi.toast(this, "That place cannot be used.")
        sync.place?.let { release(it) }
        sync.place = chosen
        if (sync.enabled) SettingsSync.syncNow(this)
        render()
    }

    private fun labelOf(kind: Place.Kind, uri: Uri): String {
        if (kind == Place.Kind.FOLDER) {
            return try {
                DocumentsContract.getTreeDocumentId(uri)
            } catch (e: Exception) {
                uri.lastPathSegment ?: ""
            }
        }
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { return it }
            }
        } catch (e: Exception) {
            // The name is only for show.
        }
        return uri.lastPathSegment ?: ""
    }

    private fun forget(place: Place) {
        release(place)
        sync.place = null
        render()
    }

    private fun release(place: Place) {
        try {
            contentResolver.releasePersistableUriPermission(
                Uri.parse(place.uri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (e: Exception) {
            // It may already be gone.
        }
    }

    // ------------------------------------------------------------------ small helpers

    private fun action(label: String, run: () -> Unit) = content.addView(
        wide(label, run).apply { isAllCaps = false },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
    )

    private fun confirm(title: String, message: String, yes: String, run: () -> Unit) {
        AppTheme.dialogBuilder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(yes) { _, _ -> run() }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private companion object {
        const val REQ_FOLDER = 1
        const val REQ_NEW = 2
        const val REQ_EXISTING = 3
    }
}
