package com.whatcode.palette

/**
 * The settings pages the palette can open: activity (as the manifest names it) to the page's title. A test holds this
 * against the manifest, so a new page cannot be left out.
 */
object SettingsPages {

    /** Listed by the ⋮ menu already, or only opened with something to show (one server's page, one theme's editor). */
    val NOT_LISTED = setOf(".settings.SettingsActivity", ".settings.LspServerActivity", ".settings.ThemeEditActivity")

    val ALL = listOf(
        ".settings.AppearanceActivity" to "Appearance",
        ".settings.ThemesActivity" to "Your themes",
        ".settings.SyntaxColorsActivity" to "Syntax colors",
        ".settings.CodeEditorSettingsActivity" to "Code editor",
        ".keys.KeyEditorActivity" to "Key Editor",
        ".settings.TypingActivity" to "Typing",
        ".settings.NavigationActivity" to "Navigation",
        ".settings.BarsActivity" to "Bars and chrome",
        ".settings.GitSettingsActivity" to "Git",
        ".settings.TabsActivity" to "Tabs",
        ".settings.LayoutActivity" to "Layout and sidebar",
        ".settings.FilesRecoveryActivity" to "Files and recovery",
        ".settings.WebViewSettingsActivity" to "Preview and web view",
        ".settings.CompletionActivity" to "Completion",
        ".settings.MultiCursorActivity" to "Multiple cursors",
        ".settings.TextToolsActivity" to "Text tools",
        ".settings.SnippetsActivity" to "Snippets",
        ".settings.AutosaveActivity" to "Autosave",
        ".settings.LargeFileActivity" to "Large files",
        ".settings.AdvancedEditorActivity" to "Editor advanced",
        ".settings.explorer.ExplorerSettingsActivity" to "File explorer",
        ".settings.explorer.ExplorerViewActivity" to "Explorer view",
        ".settings.explorer.ExplorerSortActivity" to "Explorer sorting",
        ".settings.explorer.ExplorerStartActivity" to "Explorer start and navigation",
        ".settings.explorer.ExplorerTapsActivity" to "Explorer taps",
        ".settings.explorer.ExplorerSafetyActivity" to "Explorer safety",
        ".settings.explorer.ExplorerRowMenuActivity" to "Explorer row menu",
        ".settings.explorer.ExplorerArchivesActivity" to "Explorer archives and APKs",
        ".settings.LspActivity" to "Language servers",
        ".settings.DebuggersActivity" to "Debuggers",
        ".settings.GitHostingActivity" to "GitHub and GitLab",
        ".settings.AssistantActivity" to "Assistant",
        ".settings.RemoteActivity" to "Remote connections",
        ".settings.RemoteServersActivity" to "Language servers on a server",
        ".settings.PluginsActivity" to "Plugins",
        ".settings.TerminalActivity" to "Terminal",
        ".settings.EnvCheckActivity" to "Environment check",
        ".settings.ProcessesActivity" to "Processes",
        ".settings.BackupActivity" to "Import and export",
        ".settings.SettingsSyncActivity" to "Settings sync",
        ".settings.DiagnosticsActivity" to "Share diagnostics",
        ".update.UpdateAppActivity" to "Update App",
    )
}
