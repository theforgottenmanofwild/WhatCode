package com.whatcode.settings

import com.whatcode.ui.SettingsPage

/** Settings > Tools > Code editor > Files and recovery: crash recovery and watching for changes on disk. */
class FilesRecoveryActivity : SettingsPage("Files and recovery") {

    private val settings by lazy { EditorSettings(this) }

    override fun render() {
        content.removeAllViews()
        switchRow(
            "Crash recovery journal", settings.crashRecovery,
            note = "Keeps unsaved edits in app storage so a sudden close offers to restore them next launch.",
        ) { settings.crashRecovery = it }
        switchRow(
            "Detect external file changes", settings.watchExternalChanges,
            note = "Checks if an open file changed on disk and offers to reload or compare it.",
        ) { settings.watchExternalChanges = it }

        defaultsSection("Turn crash recovery and external change checks back on?", "Files and recovery returned to default") {
            settings.resetFilesRecovery()
        }
    }
}
