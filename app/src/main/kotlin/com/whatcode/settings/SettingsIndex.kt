package com.whatcode.settings

import com.whatcode.tools.Tools
import android.app.Activity
import com.whatcode.keys.KeyEditorActivity
import com.whatcode.settings.explorer.ExplorerArchivesActivity
import com.whatcode.settings.explorer.ExplorerRowMenuActivity
import com.whatcode.settings.explorer.ExplorerSafetyActivity
import com.whatcode.settings.explorer.ExplorerSettingsActivity
import com.whatcode.settings.explorer.ExplorerSortActivity
import com.whatcode.settings.explorer.ExplorerStartActivity
import com.whatcode.settings.explorer.ExplorerTapsActivity
import com.whatcode.settings.explorer.ExplorerViewActivity
import com.whatcode.update.ReleaseActivity
import com.whatcode.update.UpdateAppActivity

/**
 * Every settings page that can be opened on its own, for the search box of the Settings screen. [where] is the way
 * there from Settings, and [words] are things on the page that its title and summary do not say.
 */
object SettingsIndex {
    class Entry(
        val page: Class<out Activity>,
        val glyph: SettingsGlyph,
        val title: String,
        val summary: String,
        val where: String,
        val words: String = "",
    )

    private const val LOOK = "Look"
    private const val TOOLS = "Tools"
    private const val EDITOR = "Code editor"
    private const val EXPLORER = "File explorer"
    private const val RUNTIME = "Runtime and tools"
    private const val BACKUP = "Backup"
    private const val ABOUT = "About app"

    val entries: List<Entry> = listOf(
        Entry(ToolsActivity::class.java, SettingsGlyph.LAYOUT, "Tools", "Keep only what you use, and arrange it", LOOK, "remove hide side bar order buttons"),
        Entry(AppearanceActivity::class.java, SettingsGlyph.APPEARANCE, "Appearance", "Theme, accent, font, line numbers and syntax colors", LOOK, "dark light color mode text size spacing pinch zoom"),
        Entry(LanguageActivity::class.java, SettingsGlyph.APPEARANCE, "Language", "Choose the language for the app", LOOK, "locale translation english french français"),
        Entry(ThemesActivity::class.java, SettingsGlyph.APPEARANCE, "Your themes", "Add, edit and share themes", "Appearance", "custom theme json colors"),
        Entry(SyntaxColorsActivity::class.java, SettingsGlyph.APPEARANCE, "Syntax colors", "The colors of code", "Appearance", "highlighting theme"),
        Entry(CodeEditorSettingsActivity::class.java, SettingsGlyph.CODE_EDITOR, EDITOR, "Keys, typing, tabs, bars, layout, navigation, snippets, autosave and large files", TOOLS),
        Entry(KeyEditorActivity::class.java, SettingsGlyph.KEYS, "Key Editor", "Choose the extra keys above the keyboard", EDITOR, "key row"),
        Entry(TypingActivity::class.java, SettingsGlyph.TYPING, "Typing", "Brackets, tags, indentation, clipboard, dictation and keyboard", EDITOR, "quotes wrap long lines save shortcuts html xml voice speech microphone"),
        Entry(TabsActivity::class.java, SettingsGlyph.TABS, "Tabs", "Open files, and reopening them on start", EDITOR),
        Entry(LayoutActivity::class.java, SettingsGlyph.LAYOUT, "Layout and sidebar", "Split view, the docked sidebar and what it lists", EDITOR, "wide screens tablet bookmarks recent files storage volumes sd card usb"),
        Entry(FilesRecoveryActivity::class.java, SettingsGlyph.RECOVERY, "Files and recovery", "Crash recovery and changes made on disk", EDITOR, "journal restore unsaved external reload"),
        Entry(WebViewSettingsActivity::class.java, SettingsGlyph.PREVIEW, "Preview and web view", "JavaScript in the preview and console history", EDITOR, "html remember lines"),
        Entry(NavigationActivity::class.java, SettingsGlyph.NAVIGATION, "Navigation", "Code folding, bookmarks and going back", EDITOR, "inline helpers"),
        Entry(BarsActivity::class.java, SettingsGlyph.BARS, "Bars and chrome", "The extra keys, the status bar and the current scope", EDITOR, "rows hardware keyboard hide"),
        Entry(TextToolsActivity::class.java, SettingsGlyph.TEXT_TOOLS, "Text tools", "Lines, case, indentation and line endings", EDITOR, "sort duplicate json"),
        Entry(SnippetsActivity::class.java, SettingsGlyph.SNIPPETS, "Snippets", "Short words that Tab turns into code", EDITOR, "emmet abbreviation"),
        Entry(CompletionActivity::class.java, SettingsGlyph.COMPLETION, "Completion", "Suggested words while you type", EDITOR, "autocomplete suggestions"),
        Entry(MultiCursorActivity::class.java, SettingsGlyph.MULTI_CURSOR, "Multiple cursors", "Type in several places at once", EDITOR, "paste selection"),
        Entry(AutosaveActivity::class.java, SettingsGlyph.AUTOSAVE, "Autosave", "Choose when changes are saved", EDITOR, "delay leaving"),
        Entry(LargeFileActivity::class.java, SettingsGlyph.LARGE_FILES, "Large files", "What a big file turns off, very long lines and colors", EDITOR, "viewer performance"),
        Entry(AdvancedEditorActivity::class.java, SettingsGlyph.ADVANCED, "Editor advanced", "Undo, pairs, find, suggestions and drawing", EDITOR, "power user tweaks find replace completion snippets"),
        Entry(ExplorerSettingsActivity::class.java, SettingsGlyph.EXPLORER, EXPLORER, "View, sorting, start folder and what taps do", TOOLS),
        Entry(ExplorerViewActivity::class.java, SettingsGlyph.VIEW, "View", "Layout, row height, tile size, sizes, dates and icons", EXPLORER, "grid compact tree classic list style"),
        Entry(ExplorerSortActivity::class.java, SettingsGlyph.SORT, "Sorting", "Order, folders first, numbers, capitals and hidden files", EXPLORER),
        Entry(ExplorerStartActivity::class.java, SettingsGlyph.START, "Start and navigation", "Start folder, typing a path, pull to refresh and Back", EXPLORER),
        Entry(ExplorerTapsActivity::class.java, SettingsGlyph.TAPS, "Taps", "The ⋮ button, pressing and holding, and what tapping a file does", EXPLORER, "long press open with"),
        Entry(ExplorerSafetyActivity::class.java, SettingsGlyph.SAFETY, "Safety", "Asking before deleting, and what a paste does when a name is taken", EXPLORER, "confirm delete replace"),
        Entry(ExplorerRowMenuActivity::class.java, SettingsGlyph.ROW_MENU, "Row menu", "Which actions the menu of a row shows, and in what order", EXPLORER),
        Entry(ExplorerArchivesActivity::class.java, SettingsGlyph.APK, "Archives and APKs", "Extracting archives, what tapping an APK does, install prompts and hashes", EXPLORER, "zip extract folder limit icon cache"),
        Entry(LspActivity::class.java, SettingsGlyph.LSP, "Language servers", "Errors, suggestions, hover, go to definition, format and rename from a server", TOOLS, "lsp diagnostics"),
        Entry(RemoteServersActivity::class.java, SettingsGlyph.LSP, "Language servers on a server", "Run language servers over a remote connection", "Remote connections", "ssh lsp"),
        Entry(DebuggersActivity::class.java, SettingsGlyph.DEBUGGER, "Debuggers", "Install or remove the Python and Node.js debuggers", RUNTIME, "debug breakpoints"),
        Entry(GitSettingsActivity::class.java, SettingsGlyph.GIT, "Git", "Pull, diffs and change bars", TOOLS, "merge rebase fast forward context whitespace side by side"),
        Entry(GitHostingActivity::class.java, SettingsGlyph.HOSTING, "GitHub and GitLab", "Pull requests, merge requests and CI, with your token", TOOLS, "git"),
        Entry(AgentSettingsActivity::class.java, SettingsGlyph.ASSISTANT, "Agent", "The coding agent, code suggestions and commit messages, with their own service and key", TOOLS, "model ollama llama"),
        Entry(AssistantActivity::class.java, SettingsGlyph.ASSISTANT, "Assistant", "The Assistant explains and does things in the app, with your own key or a model on this phone", TOOLS, "service local ollama llama"),
        Entry(ScreenControlActivity::class.java, SettingsGlyph.ASSISTANT, "Screen control", "Let your actions tap and read the screen, and turn it off again", TOOLS, "wireless debugging shizuku adb pairing"),
        Entry(RemoteActivity::class.java, SettingsGlyph.REMOTE, "Remote connections", "FTP, FTPS, SFTP and SSH servers, and your SSH keys", TOOLS),
        Entry(TerminalActivity::class.java, SettingsGlyph.TERMINAL, "Terminal", "Termux, the server, sessions, look and keys", TOOLS, "shell folder input quick panel run environment alpine"),
        Entry(EnvCheckActivity::class.java, SettingsGlyph.ENV_CHECK, "Environment check", "Check what the terminal can use", RUNTIME, "termux"),
        Entry(PluginsActivity::class.java, SettingsGlyph.PLUGINS, "Plugins", "JavaScript plugins, and what each one may do", TOOLS, "extensions permissions"),
        Entry(ProcessesActivity::class.java, SettingsGlyph.PROCESSES, "Processes", "See and stop everything the app is running", RUNTIME),
        Entry(BackupActivity::class.java, SettingsGlyph.BACKUP, "Import and export", "Save or restore your settings as JSON", BACKUP),
        Entry(SettingsSyncActivity::class.java, SettingsGlyph.SYNC, "Settings sync", "Keep settings and snippets in step through a folder or file", BACKUP),
        Entry(UpdateAppActivity::class.java, SettingsGlyph.UPDATE, "Update App", "Check for updates and manage downloads", ABOUT, "version release"),
        Entry(DiagnosticsActivity::class.java, SettingsGlyph.DIAGNOSTICS, "Share diagnostics", "The error log and environment check in one file, with secrets taken out", ABOUT, "crash report"),
        Entry(ReleaseActivity::class.java, SettingsGlyph.ABOUT, "About", "Version, what's new and community", ABOUT, "discord changelog"),
    )

    /** One setting that was found, with the page it is on. */
    class Found(val row: SettingsRows.Row, val page: Entry)

    private val pages by lazy { entries.associateBy { it.page } }

    /**
     * The settings that have every word of [query] in their title, description or page title, and at least one of
     * them in the setting itself, so that a page's name alone does not list all of it. Title matches come first.
     */
    fun searchSettings(query: String, tr: (String) -> String = { it }): List<Found> {
        fun both(text: String) = tr(text).let { if (it == text) text else "$text $it" }
        val wanted = words(query)
        if (wanted.isEmpty()) return emptyList()
        return SettingsRows.all
            .mapNotNull { row -> pages[row.page]?.takeIf { Tools.pageShown(row.page.name) }?.let { Found(row, it) } }
            .filter { found ->
                val own = "${both(found.row.title)} ${both(found.row.description)}".lowercase()
                val all = "$own ${both(found.page.title).lowercase()}"
                wanted.all { it in all } && wanted.any { it in own }
            }
            .sortedBy { found -> if (wanted.all { it in both(found.row.title).lowercase() }) 0 else 1 }
    }

    private fun words(query: String) = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** The pages that have every word of [query] somewhere, those with all of them in the title first. */
    fun search(query: String, tr: (String) -> String = { it }): List<Entry> {
        fun both(text: String) = tr(text).let { if (it == text) text else "$text $it" }
        val wanted = words(query)
        if (wanted.isEmpty()) return emptyList()
        return entries
            .filter { Tools.pageShown(it.page.name) }
            .filter { entry ->
                val text = "${both(entry.title)} ${both(entry.summary)} ${both(entry.where)} ${entry.words}".lowercase()
                wanted.all { it in text }
            }
            .sortedBy { entry -> if (wanted.all { it in both(entry.title).lowercase() }) 0 else 1 }
    }
}
