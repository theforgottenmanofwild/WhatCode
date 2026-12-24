package com.whatcode.settings

import android.content.Intent
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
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

    /** The search box. It is kept while what is under it changes, so typing is not interrupted. */
    private val search by lazy { searchField() }

    /** The groups of pages, or what the search found. */
    private val list by lazy { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }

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
        // The page takes the focus first, so that opening Settings does not bring up the keyboard.
        content.isFocusableInTouchMode = true
        content.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(8) })
        content.addView(list)
        renderList()
    }

    private fun searchField() = EditText(this).apply {
        hint = "Search settings"
        textSize = 15f
        setTextColor(palette.text)
        setHintTextColor(palette.muted)
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        background = AppTheme.rounded(this@SettingsActivity, palette.surface, 14f, palette.outline)
        setPadding(dp(16), 0, dp(16), 0)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = renderList()
        })
    }

    private fun renderList() {
        list.removeAllViews()
        val query = search.text.toString()
        if (query.isBlank()) showGroups() else showFound(SettingsIndex.search(query), SettingsIndex.searchSettings(query))
    }

    private fun showFound(pages: List<SettingsIndex.Entry>, settings: List<SettingsIndex.Found>) {
        if (pages.isEmpty() && settings.isEmpty()) {
            list.addView(muted("No setting or page matches.").apply { setPadding(dp(4), dp(22), dp(4), 0) })
            return
        }
        if (pages.isNotEmpty()) {
            list.addView(groupTitle(if (pages.size == 1) "1 PAGE" else "${pages.size} PAGES"))
            val rows = pages.map { entry ->
                settingRow(entry.glyph, entry.title, "${entry.where} · ${entry.summary}") { open(entry) }
            }
            list.addView(group(*rows.toTypedArray()))
        }
        if (settings.isNotEmpty()) {
            list.addView(groupTitle(if (settings.size == 1) "1 SETTING" else "${settings.size} SETTINGS"))
            val rows = settings.take(MOST_SETTINGS).map { found ->
                val under = "${found.page.title} · ${found.row.description}"
                settingRow(found.page.glyph, found.row.title, under) { open(found.page, found.row.part) }
            }
            list.addView(group(*rows.toTypedArray()))
            if (settings.size > MOST_SETTINGS) {
                list.addView(muted("Type more to narrow the list.").apply { setPadding(dp(4), dp(10), dp(4), 0) })
            }
        }
    }

    private fun open(entry: SettingsIndex.Entry, part: LspActivity.Part? = null) {
        val intent = Intent(this, entry.page)
        if (entry.page == ReleaseActivity::class.java) intent.putExtra(ReleaseActivity.EXTRA_MODE, ReleaseActivity.MODE_ABOUT)
        if (part != null) intent.putExtra(LspActivity.EXTRA_PART, part.name)
        startActivity(intent)
    }

    private fun showGroups() {
        list.addView(groupTitle("LOOK"))
        list.addView(group(
            settingRow(SettingsGlyph.APPEARANCE, "Appearance", "Theme, accent, font, line numbers and syntax colors") {
                startActivity(Intent(this, AppearanceActivity::class.java))
            },
        ))

        list.addView(groupTitle("TOOLS"))
        list.addView(group(
            settingRow(SettingsGlyph.CODE_EDITOR, "Code editor", "Keys, typing, tabs, navigation, snippets, autosave and large files") {
                startActivity(Intent(this, CodeEditorSettingsActivity::class.java))
            },
            settingRow(SettingsGlyph.EXPLORER, "File explorer", "View, sorting, start folder and what taps do") {
                startActivity(Intent(this, com.whatcode.settings.explorer.ExplorerSettingsActivity::class.java))
            },
            settingRow(SettingsGlyph.LSP, "Language servers", "Errors, suggestions, hover, go to definition, format and rename from a server") {
                startActivity(Intent(this, LspActivity::class.java))
            },
            settingRow(SettingsGlyph.GIT, "Git", "Pull, diffs and change bars") {
                startActivity(Intent(this, GitSettingsActivity::class.java))
            },
            settingRow(SettingsGlyph.HOSTING, "GitHub and GitLab", "Pull requests, merge requests and CI, with your token") {
                startActivity(Intent(this, GitHostingActivity::class.java))
            },
            settingRow(SettingsGlyph.ASSISTANT, "Assistant", "Explain code, help with problems and write commit messages, with your own key") {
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
        ))

        list.addView(groupTitle("RUNTIME AND TOOLS"))
        list.addView(group(
            settingRow(SettingsGlyph.DEBUGGER, "Debuggers", "Install or remove the Python and Node.js debuggers") {
                startActivity(Intent(this, DebuggersActivity::class.java))
            },
            settingRow(SettingsGlyph.ENV_CHECK, "Environment check", "Check what the terminal can use") {
                startActivity(Intent(this, EnvCheckActivity::class.java))
            },
            settingRow(SettingsGlyph.PROCESSES, "Processes", "See and stop everything the app is running") {
                startActivity(Intent(this, ProcessesActivity::class.java))
            },
        ))

        list.addView(groupTitle("BACKUP"))
        list.addView(group(
            settingRow(SettingsGlyph.BACKUP, "Import and export", "Save or restore your settings as JSON") {
                startActivity(Intent(this, BackupActivity::class.java))
            },
            settingRow(SettingsGlyph.SYNC, "Settings sync", "Keep settings and snippets in step through a folder or file") {
                startActivity(Intent(this, SettingsSyncActivity::class.java))
            },
        ))

        list.addView(groupTitle("ABOUT APP"))
        val updateRow = settingRow(SettingsGlyph.UPDATE, "Update App", "Check for updates and manage downloads", keepTitle = true) {
            startActivity(Intent(this, UpdateAppActivity::class.java))
        }
        updateTitle = updateRow.tag as TextView
        list.addView(group(
            updateRow,
            settingRow(SettingsGlyph.DIAGNOSTICS, "Share diagnostics", "The error log and environment check in one file, with secrets taken out") {
                startActivity(Intent(this, DiagnosticsActivity::class.java))
            },
            settingRow(SettingsGlyph.ABOUT, "About", "Version, what's new and community") {
                startActivity(Intent(this, ReleaseActivity::class.java).putExtra(ReleaseActivity.EXTRA_MODE, ReleaseActivity.MODE_ABOUT))
            },
        ))
        renderUpdateButton(updates.needsAttention())
    }

    private companion object {
        /** The most settings listed at once, so that one typed letter does not build hundreds of rows. */
        const val MOST_SETTINGS = 30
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
