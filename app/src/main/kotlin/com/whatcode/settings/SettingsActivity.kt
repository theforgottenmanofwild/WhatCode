package com.whatcode.settings

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Badges
import com.whatcode.ui.ThemeMode
import com.whatcode.update.ReleaseActivity
import com.whatcode.update.UpdateAppActivity
import com.whatcode.update.UpdateController

/** The app's settings hub: appearance, the pages of the tools (code editor, file explorer, terminal), backup, updates and project information. */
class SettingsActivity : SettingsHubPage("Settings") {

    private lateinit var updateTitle: TextView
    private lateinit var updates: UpdateController
    private var themeAtCreate: ThemeMode = ThemeMode.SYSTEM

    override fun onPrepare() {
        themeAtCreate = AppTheme.mode(this)
        updates = UpdateController(this) { renderUpdateButton(updates.needsAttention()) }
    }

    override fun onResume() {
        super.onResume()
        if (themeAtCreate != AppTheme.mode(this)) {
            recreate()
            return
        }
        AppTheme.applyWindow(this)
        if (::updateTitle.isInitialized) {
            updates.refresh()
            renderUpdateButton(updates.needsAttention())
        }
    }

    override fun render() {
        content.removeAllViews()

        content.addView(groupTitle("LOOK"))
        content.addView(group(
            settingRow(SettingsGlyph.APPEARANCE, "Appearance", "Theme, accent, font, line numbers and syntax colors") {
                startActivity(Intent(this, AppearanceActivity::class.java))
            },
        ))

        content.addView(groupTitle("TOOLS"))
        content.addView(group(
            settingRow(SettingsGlyph.CODE_EDITOR, "Code editor", "Keys, typing, tabs, navigation, snippets, autosave and large files") {
                startActivity(Intent(this, CodeEditorSettingsActivity::class.java))
            },
            settingRow(SettingsGlyph.EXPLORER, "File explorer", "View, sorting, start folder and what taps do") {
                startActivity(Intent(this, com.whatcode.settings.explorer.ExplorerSettingsActivity::class.java))
            },
            settingRow(SettingsGlyph.LSP, "Language servers", "Errors, suggestions, hover, go to definition, format and rename from a server") {
                startActivity(Intent(this, LspActivity::class.java))
            },
            settingRow(SettingsGlyph.PROCESSES, "Debuggers", "Install or remove the Python and Node.js debuggers") {
                startActivity(Intent(this, DebuggersActivity::class.java))
            },
            settingRow(SettingsGlyph.REMOTE, "GitHub and GitLab", "Pull requests, merge requests and CI, with your token") {
                startActivity(Intent(this, GitHostingActivity::class.java))
            },
            settingRow(SettingsGlyph.CODE_EDITOR, "Assistant", "Explain code, help with problems and write commit messages, with your own key") {
                startActivity(Intent(this, AssistantActivity::class.java))
            },
            settingRow(SettingsGlyph.REMOTE, "Remote connections", "FTP, FTPS, SFTP and SSH servers, and your SSH keys") {
                startActivity(Intent(this, RemoteActivity::class.java))
            },
            settingRow(SettingsGlyph.TERMINAL, "Terminal", "Termux, the server, sessions, look and keys") {
                startActivity(Intent(this, TerminalActivity::class.java))
            },
            settingRow(SettingsGlyph.PLUGINS, "Plugins", "JavaScript plugins, and what each one may do") {
                startActivity(Intent(this, PluginsActivity::class.java))
            },
            settingRow(SettingsGlyph.PROCESSES, "Processes", "See and stop everything the app is running") {
                startActivity(Intent(this, ProcessesActivity::class.java))
            },
        ))

        content.addView(groupTitle("BACKUP"))
        content.addView(group(
            settingRow(SettingsGlyph.BACKUP, "Import and export", "Save or restore your settings as JSON") {
                startActivity(Intent(this, BackupActivity::class.java))
            },
            settingRow(SettingsGlyph.BACKUP, "Settings sync", "Keep settings and snippets in step through a folder or file") {
                startActivity(Intent(this, SettingsSyncActivity::class.java))
            },
        ))

        content.addView(groupTitle("ABOUT APP"))
        val updateRow = settingRow(SettingsGlyph.UPDATE, "Update App", "Check for updates and manage downloads", keepTitle = true) {
            startActivity(Intent(this, UpdateAppActivity::class.java))
        }
        updateTitle = updateRow.tag as TextView
        content.addView(group(
            updateRow,
            settingRow(SettingsGlyph.ABOUT, "Share diagnostics", "The error log and environment check in one file, with secrets taken out") {
                startActivity(Intent(this, DiagnosticsActivity::class.java))
            },
            settingRow(SettingsGlyph.ABOUT, "About", "Version, what's new and community") {
                startActivity(Intent(this, ReleaseActivity::class.java).putExtra(ReleaseActivity.EXTRA_MODE, ReleaseActivity.MODE_ABOUT))
            },
        ))
        renderUpdateButton(updates.needsAttention())
    }

    private fun renderUpdateButton(needsAttention: Boolean) {
        if (!::updateTitle.isInitialized) return
        updateTitle.text = if (needsAttention) {
            Badges.dot("Update App", palette.accent, resources.displayMetrics.density, "update available")
        } else {
            "Update App"
        }
    }
}
