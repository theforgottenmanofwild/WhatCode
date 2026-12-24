package com.whatcode.settings

import android.content.Intent
import com.whatcode.keys.KeyEditorActivity

/**
 * Settings > Tools > Code editor: the list of the editor's own pages. Each page saves its choices at once, and the
 * editor picks them up when it is shown again.
 */
class CodeEditorSettingsActivity : SettingsHubPage("Code editor") {

    override fun render() {
        content.removeAllViews()
        content.addView(group(
            settingRow(SettingsGlyph.KEYS, "Key Editor", "Choose the extra keys above the keyboard") {
                startActivity(Intent(this, KeyEditorActivity::class.java))
            },
            settingRow(SettingsGlyph.TYPING, "Typing", "Brackets, tags, indentation, clipboard and keyboard") {
                startActivity(Intent(this, TypingActivity::class.java))
            },
            settingRow(SettingsGlyph.TABS, "Tabs", "Open files, and reopening them on start") {
                startActivity(Intent(this, TabsActivity::class.java))
            },
            settingRow(SettingsGlyph.BARS, "Bars and chrome", "The extra keys, the status bar and the current scope") {
                startActivity(Intent(this, BarsActivity::class.java))
            },
            settingRow(SettingsGlyph.LAYOUT, "Layout and sidebar", "Split view, the docked sidebar and what it lists") {
                startActivity(Intent(this, LayoutActivity::class.java))
            },
            settingRow(SettingsGlyph.RECOVERY, "Files and recovery", "Crash recovery and changes made on disk") {
                startActivity(Intent(this, FilesRecoveryActivity::class.java))
            },
            settingRow(SettingsGlyph.PREVIEW, "Preview and web view", "JavaScript in the preview and console history") {
                startActivity(Intent(this, WebViewSettingsActivity::class.java))
            },
            settingRow(SettingsGlyph.NAVIGATION, "Navigation", "Code folding, bookmarks and going back") {
                startActivity(Intent(this, NavigationActivity::class.java))
            },
            settingRow(SettingsGlyph.TEXT_TOOLS, "Text tools", "Lines, case, indentation and line endings") {
                startActivity(Intent(this, TextToolsActivity::class.java))
            },
            settingRow(SettingsGlyph.SNIPPETS, "Snippets", "Short words that Tab turns into code") {
                startActivity(Intent(this, SnippetsActivity::class.java))
            },
            settingRow(SettingsGlyph.COMPLETION, "Completion", "Suggested words while you type") {
                startActivity(Intent(this, CompletionActivity::class.java))
            },
            settingRow(SettingsGlyph.MULTI_CURSOR, "Multiple cursors", "Type in several places at once") {
                startActivity(Intent(this, MultiCursorActivity::class.java))
            },
            settingRow(SettingsGlyph.AUTOSAVE, "Autosave", "Choose when changes are saved") {
                startActivity(Intent(this, AutosaveActivity::class.java))
            },
            settingRow(SettingsGlyph.LARGE_FILES, "Large files", "What a big file turns off, very long lines and colors") {
                startActivity(Intent(this, LargeFileActivity::class.java))
            },
            settingRow(SettingsGlyph.ADVANCED, "Editor advanced", "Undo, pairs, find, suggestions and drawing") {
                startActivity(Intent(this, AdvancedEditorActivity::class.java))
            },
        ))
    }
}
