package com.whatcode

import com.whatcode.tools.SingleToolMenu
import com.whatcode.tools.Tools
import com.whatcode.tools.ToolFolders
import com.whatcode.assistant.AgentRun
import com.whatcode.tools.Tool
import com.whatcode.ui.ui
import com.whatcode.R
import com.whatcode.api.ApiTesterActivity
import com.whatcode.schema.SchemaActivity
import com.whatcode.settings.TweakSettings
import com.whatcode.lsp.LspTuning
import com.whatcode.adaptive.savedWidths
import com.whatcode.adaptive.HardwareShortcuts
import com.whatcode.palette.MenuGroups
import com.whatcode.run.HttpController
import com.whatcode.run.RunController
import com.whatcode.run.Task
import com.whatcode.run.WebViewActivity
import com.whatcode.remote.FailureKind
import com.whatcode.remote.RemoteDocument
import com.whatcode.remote.RemoteErrors
import com.whatcode.remote.RemoteException
import com.whatcode.remote.RemoteFilesActivity
import com.whatcode.remote.RemoteHandoff
import com.whatcode.remote.RemoteLaunch
import com.whatcode.remote.RemoteLsp
import com.whatcode.remote.SshShellLink
import com.whatcode.remote.Transfer
import com.whatcode.remote.remoteLink
import com.whatcode.remote.remoteStore
import com.whatcode.terminal.FsFailure
import com.whatcode.terminal.FsResult
import com.whatcode.terminal.QuickPanel
import com.whatcode.terminal.TerminalFolders
import com.whatcode.terminal.TerminalHub
import com.whatcode.terminal.TerminalSession
import com.whatcode.terminal.TerminalPane
import com.whatcode.terminal.TerminalSetup
import com.whatcode.tasks.TaskController
import com.whatcode.debug.DebugController
import com.whatcode.termuxfiles.TermuxDocument
import com.whatcode.termuxfiles.TermuxFilesScreen
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.editor.QuickJumpPopup
import com.whatcode.editor.EditorContextMenu
import com.whatcode.editor.BackgroundEdit
import com.whatcode.editor.CodeEditText
import com.whatcode.editor.EditorColouring
import com.whatcode.editor.EditorTuning
import com.whatcode.editor.FindBar
import com.whatcode.editor.Highlighter
import com.whatcode.editor.LineDiff
import com.whatcode.editor.TextEdit
import com.whatcode.git.GitEditorMarks
import com.whatcode.git.GitHub
import com.whatcode.git.GitMark
import com.whatcode.editor.PreviewActivity
import com.whatcode.editor.PreviewLogic
import com.whatcode.editor.SyntaxScheme
import com.whatcode.editor.TrimWhitespace
import com.whatcode.editor.applyAppearance
import com.whatcode.editor.Lang
import com.whatcode.explorer.ExplorerAction
import com.whatcode.explorer.ExplorerOptions
import com.whatcode.explorer.ExplorerSettings
import com.whatcode.explorer.FileExplorer
import com.whatcode.explorer.Sidebar
import com.whatcode.explorer.SidebarHost
import com.whatcode.settings.PluginsActivity
import com.whatcode.settings.TuningSettings
import com.whatcode.explorer.logic.ExplorerBookmarks
import com.whatcode.explorer.logic.ExplorerPaths
import com.whatcode.files.CrashRecovery
import com.whatcode.files.FolderAddress
import com.whatcode.files.FolderEntry
import com.whatcode.files.FolderLister
import com.whatcode.files.FolderSource
import com.whatcode.files.PhoneLister
import com.whatcode.files.DocumentIo
import com.whatcode.files.PinnedTabs
import com.whatcode.files.SessionPlan
import com.whatcode.files.SessionStore
import com.whatcode.files.IoPlan
import com.whatcode.files.NotTextException
import com.whatcode.files.ReadCancelled
import com.whatcode.files.TextEncoding
import com.whatcode.files.TextFile
import com.whatcode.files.Workspace
import com.whatcode.files.reason
import com.whatcode.keys.KeyActions
import com.whatcode.palette.AppCommands
import com.whatcode.palette.Command
import com.whatcode.palette.CommandPalette
import com.whatcode.palette.CommandRegistry
import com.whatcode.plugins.PluginHub
import com.whatcode.plugins.PluginWordsUi
import com.whatcode.plugins.api.NavigateCalls
import com.whatcode.plugins.api.NavigateSurface
import com.whatcode.plugins.PluginScreenBridge
import com.whatcode.plugins.ContributesFile
import com.whatcode.plugins.PluginApprovals
import com.whatcode.plugins.PluginContributions
import com.whatcode.plugins.PluginScreens
import com.whatcode.plugins.PluginSettingsActivity
import com.whatcode.plugins.PluginShell
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.EditorCalls
import com.whatcode.plugins.runtime.Hook
import com.whatcode.plugins.runtime.HookOutcome
import com.whatcode.plugins.runtime.HookSubject
import com.whatcode.plugins.api.EditorEvent
import com.whatcode.plugins.api.EditorSurface
import com.whatcode.plugins.dev.PluginDevHost
import com.whatcode.plugins.api.PluginFile
import com.whatcode.plugins.api.TextSpan
import com.whatcode.editor.TextTool
import com.whatcode.editor.snippets.Abbreviations
import com.whatcode.editor.snippets.SnippetSource
import com.whatcode.editor.snippets.UserSnippets
import com.whatcode.editor.TextToolRunner
import com.whatcode.adaptive.AdaptiveLayout
import com.whatcode.adaptive.HardwareKeys
import com.whatcode.adaptive.WindowSize
import com.whatcode.assistant.InlineSuggest
import com.whatcode.assistant.ContextCollector
import com.whatcode.assistant.Dictation
import com.whatcode.assistant.ReviewController
import com.whatcode.assistant.AssistantApp
import com.whatcode.assistant.EditorAssistant
import com.whatcode.bigfile.LargeFileConfig
import com.whatcode.bigfile.LargeFileText
import com.whatcode.bigfile.LargeFileViewerActivity
import com.whatcode.bigfile.Plan
import com.whatcode.bigfile.ViewerOpen
import com.whatcode.keys.KeyBar
import com.whatcode.lsp.Lsp
import com.whatcode.lsp.LspEditor
import com.whatcode.lsp.RangeEdit
import com.whatcode.settings.AutosaveSettings
import com.whatcode.settings.AppearanceSettings
import com.whatcode.settings.EditorSettings
import com.whatcode.settings.LargeFileActivity
import com.whatcode.settings.LargeFileSettings
import com.whatcode.settings.sync.SettingsSync
import com.whatcode.settings.SettingsActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.BusyDialog
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import com.whatcode.ui.LayoutMotion
import com.whatcode.ui.ThemeMode
import com.whatcode.update.UpdateController
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity(), AssistantApp {

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.whatcode.ui.AppLocale.wrap(newBase))
    }

    companion object {
        private const val EXTRA_ASSISTANT = "open_assistant"
        const val EXTRA_PLACE = "place"
        const val EXTRA_PLACE_FOLDER = "place_folder"
        const val PLACE_PHONE = "phone"
        const val PLACE_TERMUX = "termux"

        /** Brings WhatCode to the front on the Assistant section. */
        fun assistantIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_ASSISTANT, true)

        const val REQ_OPEN = 1
        const val REQ_SAVE_AS = 2
        const val REQ_FOLDER = 3
        private const val REQ_AGENT_FOLDER = 72

        /** The first number of the ⋮ menu entries that come from a language server. */
        private const val LSP_MENU = 100
        private var pendingThemeSnapshot: Pair<List<Tab>, Int>? = null

        private var pendingHistory: List<String>? = null

        /** Which screen was showing when the screen is built again after a change of theme; see [explorerShowing]. */
        private var pendingExplorerShowing: Boolean? = null

        /** Whether the terminal screen, and before it the explorer, were showing when the screen is built again. */
        private var pendingAgent = false
        private var pendingAssistant = false
        private var pendingTerminal: Pair<Boolean, Boolean>? = null

        /** The same for the Termux files screen. */
        private var pendingTermux: Pair<Boolean, Boolean>? = null
    }

    private val palette by lazy { AppTheme.palette(this) }
    private val colorBg: Int get() = palette.background
    private val colorBar: Int get() = palette.surface
    private val colorKey: Int get() = palette.key
    private val colorText: Int get() = palette.text
    private val colorMuted: Int get() = palette.muted
    private val colorAccent: Int get() = palette.accent

    private val appearance by lazy { AppearanceSettings(this) }

    /** The syntax colours for the theme that is showing: the defaults plus the ones chosen in Settings > Appearance. */
    private val syntaxScheme by lazy { SyntaxScheme.of(palette.isLight, palette.editor, appearance.syntaxOverrides(palette.isLight)) }

    private lateinit var inline: InlineSuggest
    private lateinit var editor: CodeEditText

    /** The language servers of the editor; see [LspEditor]. */
    private var lsp: LspEditor? = null
    private lateinit var colouring: EditorColouring
    private lateinit var titleView: TextView
    private lateinit var status: EditorStatus
    private lateinit var menuButton: ImageView
    private val commands = CommandRegistry()
    private val plugins by lazy { PluginHub.runner(this) }
    private val pluginBridge by lazy { PluginScreenBridge(this, ::pluginActiveFile, { if (::editor.isInitialized) pluginSurface else null }, ::pluginFolder, { if (::editor.isInitialized) pluginNavigate else null }) }

    /** Set once the plugins have started, so that what they are told begins with the files open then. */
    private var pluginsUp = false

    /** The plugin whose edit is being made, so that the change can name it. */
    private var pluginEditing: String? = null
    private lateinit var adaptive: AdaptiveLayout
    private val hardwareKeys = HardwareKeys(object : HardwareKeys.Host {
        override fun enabled() = editorSettings.hardwareShortcuts
        override fun editorShowing() = !explorerShowing && !terminalShowing && !termuxShowing && !agentShowing && !assistantShowing
        override fun terminalFocused() = ::terminalPane.isInitialized && terminalPane.terminal.hasFocus()
        override fun tabCount() = tabs.size
        override fun showTab(index: Int) = switchTo(index)
        override fun showEditor() = showEditorScreen()
        override fun command(id: String) = commands.commands { owner, e -> ErrorLog.log(this@MainActivity, "Listing the $owner commands", e) }.firstOrNull { it.id == id }
        override fun failed(what: String, e: Exception) {
            ErrorLog.log(this@MainActivity, what, e)
            toast(getString(R.string.main_action_failed))
        }
    })
    private val commandPalette by lazy { CommandPalette(this, commands, ::showEditorScreen) }
    private lateinit var updates: UpdateController
    private lateinit var workspace: Workspace
    private lateinit var sidebar: Sidebar
    private lateinit var explorer: FileExplorer
    private lateinit var editorScreen: LinearLayout
    private lateinit var findBar: FindBar
    private lateinit var keyBar: KeyBar
    private lateinit var autosave: AutosaveSettings
    private lateinit var largeFiles: LargeFileSettings
    private lateinit var editorSettings: EditorSettings
    private lateinit var sessionStore: SessionStore
    private lateinit var tabStrip: TabStrip
    private val documents by lazy { DocumentIo(this) }

    private val tabs = ArrayList<Tab>()
    private var activeTab = 0

    /**
     * True while the file explorer shows, false while the editor does. Both live in this one screen, so the open
     * tabs and their unsaved text stay as they are when the person goes from one to the other.
     */
    private var explorerShowing = true


    private var terminalShowing = false
    private var agentShowing = false
    private var assistantShowing = false
    private var assistantFromExplorer = false
    private var restoreAssistant = false
    private lateinit var assistantSection: com.whatcode.assistant.AssistantSection
    private var agentFromExplorer = false
    private var restoreAgent = false
    private lateinit var agentScreen: com.whatcode.assistant.AgentScreen

    /** The screen Back returns to from the terminal: the explorer, else the editor. */
    private var terminalFromExplorer = false
    private lateinit var terminalPane: TerminalPane
    private lateinit var terminalSetup: TerminalSetup
    private lateinit var terminalScreen: LinearLayout
    private lateinit var terminalHolder: FrameLayout

    /** The Termux files screen: a read-only look at Termux's files. It shares this one screen like the terminal does. */
    private var termuxShowing = false

    /** The screen Back returns to from the Termux files: the explorer, else the editor. */
    private var termuxFromExplorer = false
    private lateinit var termuxFiles: TermuxFilesScreen
    private lateinit var quickPanel: QuickPanel
    private lateinit var panelButton: View
    private lateinit var runButton: View

    /** The Run button: preview, web view or a command in the terminal. */
    private val runner by lazy { RunController(this, runHost) }
    private val tasks by lazy {
        TaskController(this, workspace, runner, open = { openUri(it) { showEditorScreen() } }, showProblemList = { lsp?.showAllProblems() },
            allowPluginTask = { id, then -> PluginApprovals.ask(this, pluginBridge, id, ContributesFile.TASKS, then) })
    }

    /** Breakpoints and debugging sessions. */
    private val debug by lazy {
        DebugController(this, object : DebugController.Host {
            override fun editor() = this@MainActivity.editor
            override fun path(): String? = pathOf(fileUri)
            override fun folder(): String? = workspace.localPath
            override fun whenReady(then: () -> Unit) = runner.whenReady(then)
            override fun show(path: String, line: Int) = showLine(path, line)
        })
    }

    /** The assistant's actions in the editor; off until the person turns it on in Settings. */
    private val assistant by lazy {
        EditorAssistant(this, object : EditorAssistant.Host {
            override fun editor() = this@MainActivity.editor
            override fun fileName(): String = this@MainActivity.fileName
            override fun pickProblem() {
                lsp?.showProblemsForAssistant()
            }

            override fun reviewChanges() = assistantReview()
        })
    }

    override fun assistantCommands(): List<Command> =
        commands.commands { owner, e -> ErrorLog.log(this, "Listing the $owner commands", e) }.map { commands.guarded(it) }

    override fun assistantFolder(): String? = pluginFolder()

    override fun assistantFileName(): String = fileName

    override fun assistantEditor(): CodeEditText = editor

    override fun assistantShowEditor() = showEditorScreen()

    override fun assistantOpenFolder(path: String) = openFolderInEditor(FolderSource.Phone(path))

    override fun assistantFilesChanged() = sidebar.filesChanged()

    override fun assistantOpenFile(path: String, line: Int): Boolean {
        if (openGitPath(path, line)) return true
        // A file of the agent's folder that is outside the editor's.
        val file = File(path)
        if (!file.isFile) return false
        showEditorScreen()
        openUri(Uri.fromFile(file))
        return true
    }

    override fun assistantCheckCode(path: String, text: String): Boolean =
        lsp?.agentCheck(Lsp.fileUri(path), Highlighter.languageFor(File(path).name).name, text) == true

    override fun assistantProblems(path: String) = lsp?.agentProblems(Lsp.fileUri(path))

    override fun assistantBuffer(path: String): String? {
        val t = tabAt(path) ?: return null
        return if (isActive(t)) editor.text.toString() else t.text
    }

    override fun assistantUnsaved(path: String): Boolean = tabAt(path)?.let(::isModified) == true

    override fun assistantCodeContext(max: Int, tree: com.whatcode.lsp.HierarchyTree?): String {
        if (explorerShowing || terminalShowing || termuxShowing || agentShowing || assistantShowing) return ""
        val source = ContextCollector.Source(
            fileName, editor.text, lang, editor.selectionStart.coerceAtLeast(0), editor.problemMarks,
            lsp?.scopeNames(editor.selectionStart.coerceAtLeast(0)), tree, pluginFolder(),
        )
        return ContextCollector.collect(source, max)
    }

    override fun assistantPickFolder() = startActivityForResult(ToolFolders.chooser(), REQ_AGENT_FOLDER)

    override fun assistantNewProject() = com.whatcode.explorer.newProject(this) { openAgentFolder(it.absolutePath) }

    override fun assistantShowAgent(task: String) {
        openAgentScreen()
        agentScreen.offer(task)
    }

    override fun assistantReview() {
        showEditorScreen()
        review.open()
    }

    private fun tabAt(path: String): Tab? = tabs.firstOrNull { t -> uriOf(t)?.let { pathOf(it) } == path }

    private val dictation by lazy {
        Dictation(this, object : Dictation.Host {
            override fun editor() = this@MainActivity.editor
            override fun target(): Any? = if (explorerShowing || terminalShowing || termuxShowing || agentShowing || assistantShowing) null else tabs.getOrNull(activeTab)
        })
    }

    /** Proposed changes in the editor, decided one hunk at a time. */
    private val http by lazy {
        HttpController(this, editor, handler, { syntaxScheme }, { fileName }, { pathOf(fileUri) }, { workspace.localPath })
    }

    private val review by lazy {
        ReviewController(this, object : ReviewController.Host {
            override fun editor() = this@MainActivity.editor
            override fun shownPath(): String? = pathOf(fileUri)
            override fun openText(path: String): String? = assistantBuffer(path)
            override fun show(path: String) {
                openGitPath(path, 0)
            }

            override fun edit(path: String, span: TextSpan): Boolean {
                val open = tabAt(path)
                if (open != null && isActive(open)) {
                    if (readOnly) return false
                    editor.applyJoined(listOf(Triple(span.start, span.end, span.text)), span.start)
                    return true
                }
                if (open != null) {
                    if (open.readOnly) return false
                    pluginEditBackground(open, listOf(span), span.start, span.start, "")
                    return true
                }
                // Not open: it gets a tab behind the one showing, so the change is unsaved there and undo takes it back.
                val uri = workspaceUri(path) ?: return false
                val disk = ReviewController.onDisk(path) ?: return false
                val tab = Tab(uri, File(path).name).apply {
                    text = disk.first
                    encoding = disk.second
                    val stamp = stampFor(uri)
                    diskModified = stamp.first
                    diskSize = stamp.second
                }
                tabs.add(tab)
                pluginEditBackground(tab, listOf(span), span.start, span.start, "")
                return true
            }

            override fun close(path: String) {
                tabAt(path)?.let { removeTabs(listOf(it)) }
            }
        })
    }

    private var fileUri: Uri? = null
    private var fileName = "untitled.txt"
    private var modified = false
    private var readOnly = false
    private var activeEncoding: TextEncoding.Spec = TextEncoding.Spec.UTF_8
    private var diskModified: Long = -1L

    /** The Termux file the showing text came from, when it has no [fileUri]; a save writes back to it. */
    private var termuxRef: TermuxDocument.Ref? = null
    private var diskSize: Long = -1L
    private var loading = false

    private var splitPane: LinearLayout? = null
    private var splitEditor: CodeEditText? = null
    private var splitTitle: TextView? = null
    private var splitTabIndex: Int = -1
    private var diskPromptShowing = false

    private val recoveryDir: File get() = File(filesDir, "recovery")
    private val recoveryTask = Runnable { saveRecoveryJournal() }

    /** The box shown while a big file is read or written in the background; at most one job at a time. */
    private var busy: BusyDialog? = null

    /** True while an autosave of a big text is being written on another thread. */
    private var writing = false

    /** Goes up with every change to the text, so a save that took a while can tell whether the text changed meanwhile. */
    private var editSerial = 0
    private var jobCancelled: java.util.concurrent.atomic.AtomicBoolean? = null

    /** Set when the person chose Discard while leaving, so [onPause] must not autosave what they just threw away. */
    private var discardingOnExit = false

    /** True from the start until the remembered files have been tried; [saveSession] must not run before that. */
    private var restorePending = false

    /** True while a remembered session has not been brought back, so a blank screen must not replace it. */
    private var sessionKept = false

    /** Remembered tabs of files in Termux or on a server that are still to be read back. */
    private val pendingFolderFiles = ArrayList<SessionStore.Entry>()

    private var lang: Lang = Highlighter.languageFor(fileName)
        set(v) {
            field = v
            if (::editor.isInitialized) {
                editor.lang = v
                editor.jsxFile = Abbreviations.isJsxFile(fileName)
            }
            if (::keyBar.isInitialized) keyBar.setLanguage(v)
        }

    private val handler = Handler(Looper.getMainLooper())
    // The pair of brackets at the cursor is looked for again once the colours are on, as it skips strings and comments.
    private val highlightTask = Runnable {
        colouring.configure(largeFiles.longLineLimit, largeFiles.highlightMargin)
        if (appearance.syntaxHighlighting) {
            colouring.apply(lang, syntaxScheme) {
                editor.refreshBracketMatch()
                editor.refreshFoldRegions()
            }
        } else {
            colouring.remove()
            editor.refreshBracketMatch()
            editor.refreshFoldRegions()
        }
    }
    private val autosaveTask = Runnable { timedAutosave() }

    /** The files whose save is waiting for the plugins that step into saves. */
    private val savesAsked = HashSet<Long>()

    /** Plugging in or removing a physical keyboard shows or hides the key rows (if that is turned on). */
    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = applyKeyBarVisibility()
        override fun onInputDeviceRemoved(deviceId: Int) = applyKeyBarVisibility()
        override fun onInputDeviceChanged(deviceId: Int) = applyKeyBarVisibility()
    }

    // ---------------------------------------------------------------- lifecycle

    private var themeAtCreate: ThemeMode = ThemeMode.SYSTEM
    private var systemLightAtCreate = false

    /** What the saved appearance looked like when this screen was built; see [AppearanceSettings.signature]. */
    private var appearanceAtCreate = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        AppTheme.applyActivityTheme(this)
        super.onCreate(savedInstanceState)
        themeAtCreate = AppTheme.mode(this)
        // Read before the first screen is set up, which would replace it.
        val lastUsed = Tools.lastUsed(this)
        loadTunings()
        systemLightAtCreate = AppTheme.resolvedLight(this, ThemeMode.SYSTEM)
        appearanceAtCreate = AppearanceSettings.signature(this)
        AppTheme.applyWindow(this)
        workspace = Workspace(this, REQ_FOLDER) { uri -> openUri(uri) }
        workspace.listerFor = ::folderLister
        workspace.sourceFiles = SourceAccess(this) { termuxFiles }
        autosave = AutosaveSettings(this)
        largeFiles = LargeFileSettings(this)
        largeConfig = largeFiles.config()
        editorSettings = EditorSettings(this)
        sessionStore = SessionStore(this)
        updates = UpdateController(this) {
            // The menu button turns blue while an update needs attention.
            menuButton.setColorFilter(if (updates.needsAttention()) colorAccent else colorText)
        }
        val snapshot = pendingThemeSnapshot
        pendingThemeSnapshot = null
        val screenSnapshot = pendingExplorerShowing
        pendingExplorerShowing = null
        val terminalSnapshot = pendingTerminal
        pendingTerminal = null
        restoreAgent = pendingAgent
        restoreAssistant = pendingAssistant
        pendingAssistant = false
        pendingAgent = false
        val termuxSnapshot = pendingTermux
        pendingTermux = null
        TerminalHub.init(this)
        terminalSetup = TerminalSetup(this)
        if (snapshot == null) {
            tabs.add(Tab(null, fileName))
        } else {
            tabs.addAll(snapshot.first.map { source ->
                Tab(source.uri, source.name).apply {
                    text = source.text
                    modified = source.modified
                    pinned = source.pinned
                    readOnly = source.readOnly
                    encoding = source.encoding
                    diskModified = source.diskModified
                    diskSize = source.diskSize
                    termux = source.termux
                    selStart = source.selStart
                    selEnd = source.selEnd
                    scrollY = source.scrollY
                    history = source.history
                    navigation = source.navigation
                }
            })
            activeTab = snapshot.second.coerceIn(tabs.indices)
            val current = tabs[activeTab]
            fileUri = current.uri
            fileName = current.name
            modified = current.modified
            readOnly = current.readOnly
            activeEncoding = current.encoding
            diskModified = current.diskModified
            diskSize = current.diskSize
            termuxRef = current.termux
        }
        buildUi()
        if (snapshot != null) {
            val current = tabs[activeTab]
            loading = true
            try {
                editor.setTextNoHistory(current.text)
                editor.loadHistory(current.history)
                editor.loadNavigation(current.navigation)
            } finally {
                loading = false
            }
            editor.readOnly = readOnly
            status.readOnly = readOnly
            status.encodingLabel = activeEncoding.shortLabel
            current.text = ""
            current.history = null
            current.navigation = null
            lang = Highlighter.languageFor(fileName)
            editor.post {
                val length = editor.text.length
                editor.setSelection(current.selStart.coerceIn(0, length), current.selEnd.coerceIn(0, length))
                editor.scrollTo(0, current.scrollY)
            }
            refreshAll()
        }
        applySettings()
        (getSystemService(Context.INPUT_SERVICE) as? InputManager)?.registerInputDeviceListener(deviceListener, handler)
        val incoming = intent?.data
        if (snapshot == null) {
            // The app opens on the chosen start screen. A file it was opened with (Open with, Share) goes to the
            // editor whatever that is. Files that were open the last time are brought back below, in the editor's
            // tabs.
            // A tool with a screen of its own can ask for one of these screens after this one was closed by Android.
            val wanted = intent?.getStringExtra(Tools.EXTRA_SCREEN)?.let { key -> Tool.values().firstOrNull { it.key == key } }
            val exitAsked = intent?.getBooleanExtra(Tools.EXTRA_EXIT, false) == true
            val visited = Tools.history.all()
            if (wanted == null || visited.isEmpty()) Tools.launch = Tools.choices.opening(lastUsed, Tools.pluginScreens(this).keys.toList())
            val assistantAsked = intent?.getBooleanExtra(EXTRA_ASSISTANT, false) == true
            setScreen(explorerOn = incoming == null && (wanted?.key ?: Tools.launch) == Tool.EXPLORER.key)
            // A new start forgets the screens visited before; a switch from a tool keeps them.
            Tools.history.restore(if (wanted == null && !exitAsked) emptyList() else visited)
            // Bring the files back once the screen is up, not in the middle of onCreate, when the editor, the tab
            // bar and the key rows have not been laid out yet. Until then the saved list must be left alone.
            restorePending = true
            editor.post {
                val restored = restoreSession()
                if (incoming != null) {
                    openUri(incoming) { showEditorScreen() }
                } else {
                    if (!restored) refreshAll()
                    if (assistantAsked) openAssistantSection() else showKey(wanted?.key ?: Tools.launch)
                }
                checkCrashRecovery()
                com.whatcode.background.BackgroundRecovery.offer(this)
                restoreQuickPanel()
                if (intent?.getBooleanExtra(Tools.EXTRA_REMOTE, false) == true) takeRemote()
                if (exitAsked) confirmExit()
                // Asked once the explorer is up, and never over a file the app was opened with.
                val setup = incoming == null && wanted == null && !exitAsked && com.whatcode.setup.SetupActivity.pending(this)
                if (setup) startActivity(Intent(this, com.whatcode.setup.SetupActivity::class.java))
                if (!setup && incoming == null && Tools.on(Tool.TERMINAL) && TerminalHub.settings.shouldAsk) terminalSetup.askWanted { openTerminalScreen() }
            }
        } else {
            if (terminalSnapshot?.first == true) {
                terminalFromExplorer = terminalSnapshot.second
                setScreen(explorerOn = false, terminalOn = true)
            } else if (termuxSnapshot?.first == true) {
                termuxFromExplorer = termuxSnapshot.second
                setScreen(explorerOn = false, termuxOn = true)
            } else {
                setScreen(explorerOn = screenSnapshot ?: false)
                when (pendingHistory?.lastOrNull()) {
                    Tool.AGENT.key -> openAgentScreen()
                    Tool.ASSISTANT.key -> openAssistantSection()
                    else -> {}
                }
                editor.post { restoreQuickPanel() }
            }
            pendingHistory?.let { Tools.history.restore(it) }
            pendingHistory = null
        }
        updates.autoCheck()
        GitHub.openFile = gitOpener
        PluginHub.screen = pluginBridge
        // After the screen is up: plugins that start with the app must not slow its first drawing.
        editor.post {
            guard("plugins") {
                plugins.appStarted()
                registerPluginCommands()
                pluginsUp = true
                pluginShell.start()
                pluginFilesChanged()
                pluginFileShown()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // An update found while another dialog was in front is shown once this screen has the focus again.
        if (hasFocus && ::updates.isInitialized) updates.showIfDue()
    }

    override fun onResume() {
        super.onResume()
        // A plugin with settings.write may change a setting while this screen is in front.
        PluginHub.settingsChanged = ::pluginChangedSettings
        com.whatcode.plugins.web.PluginUpdates.maybeCheck(this)
        // Light / Dark / System, the accent, fonts, spacing and syntax colours are all read when the screen is built.
        if (themeAtCreate != AppTheme.mode(this) || appearanceAtCreate != AppearanceSettings.signature(this)) {
            preserveTabsForThemeRecreation()
            recreate()
            return
        }
        if (themeAtCreate == ThemeMode.SYSTEM) AppTheme.applyWindow(this)
        discardingOnExit = false
        applyTools()
        // Back from a tool with a screen of its own: this screen is the current one again.
        if (!restorePending) Tools.history.show(currentTool().key)
        // A plugin may have been installed, removed or switched on the settings screens.
        PluginHub.screen = pluginBridge
        PluginScreens.front(this)
        guard("plugins") {
            plugins.sync()
            registerPluginCommands()
        }
        updates.refresh()
        updates.autoCheckIfAway()
        SettingsSync.onAppShown(this)
        // Typing, keys and tabs may have been changed in Settings > Tools > Code editor.
        if (::keyBar.isInitialized) applySettings()
        // The servers may have been switched on or off, or given another address, in Settings > Tools > Language servers.
        lsp?.refresh(force = true)
        if (::terminalPane.isInitialized) resumeTerminal()
        // A commit or a checkout may have happened on a git screen or in the terminal.
        if (::editor.isInitialized) gitMarks.refresh()
        // A project may have been chosen for the agent on the projects screen.
        if (agentShowing) agentScreen.show()
        // Files may have changed while the app was away, and the access to all files may have been given.
        if (explorerShowing) explorer.onResume() else if (!terminalShowing && !termuxShowing && !agentShowing && !assistantShowing) checkDiskChanged()
    }

    /** After tools were removed or brought back in Settings. */
    private fun applyTools() {
        if (!::sidebar.isInitialized) return
        sidebar.applyTools()
        runButton.visibility = if (Tools.on(Tool.TERMINAL)) View.VISIBLE else View.GONE
        if (!Tools.on(Tool.TERMINAL)) debug.stop()
        if (!Tools.available(this, Tools.launch)) Tools.launch = Tools.choices.opening(null, emptyList())
        // Not while the app is still starting, which opens its screen itself.
        if (!restorePending && !isFinishing && !Tools.on(currentTool())) goHome()
        gitMarks.refresh()
    }

    /** The part of [onResume] that reads the settings again, for a change made while this screen is in front. */
    private fun pluginChangedSettings() {
        if (themeAtCreate != AppTheme.mode(this) || appearanceAtCreate != AppearanceSettings.signature(this)) {
            preserveTabsForThemeRecreation()
            recreate()
            return
        }
        if (::keyBar.isInitialized) applySettings()
        lsp?.refresh(force = true)
    }

    private fun preserveTabsForThemeRecreation() {
        if (!::editor.isInitialized || tabs.isEmpty()) return
        storeActive()
        pendingExplorerShowing = explorerShowing
        pendingHistory = Tools.history.all()
        pendingTerminal = terminalShowing to terminalFromExplorer
        pendingAgent = agentShowing
        pendingAssistant = assistantShowing
        pendingTermux = termuxShowing to termuxFromExplorer
        val snapshot = tabs.map { source ->
            Tab(source.uri, source.name).apply {
                docId = source.docId
                version = source.version
                text = if (source === tabs.getOrNull(activeTab)) editor.text.toString() else source.text
                modified = if (source === tabs.getOrNull(activeTab)) this@MainActivity.modified else source.modified
                readOnly = if (source === tabs.getOrNull(activeTab)) this@MainActivity.readOnly else source.readOnly
                encoding = if (source === tabs.getOrNull(activeTab)) this@MainActivity.activeEncoding else source.encoding
                diskModified = if (source === tabs.getOrNull(activeTab)) this@MainActivity.diskModified else source.diskModified
                diskSize = if (source === tabs.getOrNull(activeTab)) this@MainActivity.diskSize else source.diskSize
                termux = if (source === tabs.getOrNull(activeTab)) this@MainActivity.termuxRef else source.termux
                selStart = if (source === tabs.getOrNull(activeTab)) editor.selectionStart else source.selStart
                selEnd = if (source === tabs.getOrNull(activeTab)) editor.selectionEnd else source.selEnd
                scrollY = if (source === tabs.getOrNull(activeTab)) editor.scrollY else source.scrollY
                history = if (source === tabs.getOrNull(activeTab)) editor.saveHistory() else source.history
                navigation = source.navigation
            }
        }
        pendingThemeSnapshot = snapshot to activeTab
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::adaptive.isInitialized) adaptive.apply()
        if (AppTheme.mode(this) == ThemeMode.SYSTEM) {
            val systemLightNow = AppTheme.resolvedLight(this, ThemeMode.SYSTEM)
            if (systemLightNow != systemLightAtCreate) {
                preserveTabsForThemeRecreation()
                recreate()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        com.whatcode.background.BackgroundKeeper.unwatch()
        if (::workspace.isInitialized) Tools.keepFolder(this, workspace.localPath)
        // A plugin's screen opens over the editor's screen or another of its own, never over some other page.
        PluginScreens.gone(this)
        PluginHub.settingsChanged = null
        lsp?.dismissPopups()
        if (::editor.isInitialized) dictation.stop()
        SettingsSync.onScreenLeft(this)
        // Leaving the app (or opening another screen of it): save now if autosave is set to. Not after the person
        // chose Discard in the "Unsaved changes" question, or the changes they threw away would be written anyway.
        if (autosave.enabled && autosave.saveOnLeave && !discardingOnExit) autosaveAll()
        // Getting here means the app did start; see SessionStore.markStarting.
        sessionStore.markStarted()
        saveSession()
        if (discardingOnExit) CrashRecovery.clearAll(recoveryDir) else saveRecoveryJournal()
    }

    /** Remembers the open files (and the cursor in each) so the next start can bring them back. */
    private fun saveSession() {
        if (!::editor.isInitialized || tabs.isEmpty()) return
        // The remembered files have not been tried yet: what is on screen is only the blank start-up file.
        if (restorePending) return
        val entries = ArrayList<SessionStore.Entry>()
        var active = 0
        tabs.forEachIndexed { i, tab ->
            val showing = i == activeTab
            // A file in Termux or on a server is remembered by its address there.
            val address = (if (showing) fileUri else tab.uri)?.toString()
                ?: (if (showing) termuxRef else tab.termux)?.let { addressOfRef(it) }
                ?: return@forEachIndexed
            if (showing) active = entries.size
            entries.add(
                if (showing) SessionStore.Entry(address, editor.selectionStart, editor.selectionEnd, editor.scrollY, tab.pinned)
                else SessionStore.Entry(address, tab.selStart, tab.selEnd, tab.scrollY, tab.pinned)
            )
        }
        // Tabs still being read from Termux or a server are not lost if the app is left before they are back.
        val saved = SessionPlan.toSave(entries, pendingFolderFiles)
        // The last reopen failed and the person has not opened anything since: keep the remembered files instead of
        // replacing them with an empty list, so the next start can try again.
        if (saved.isEmpty() && sessionKept) return
        sessionStore.save(saved, active)
    }

    /** A file read back from the remembered session, before it gets a tab. */
    private class SavedFile(val uri: Uri, val name: String, val text: String, val entry: SessionStore.Entry)

    private fun toTab(f: SavedFile): Tab = Tab(f.uri, f.name).apply {
        text = f.text
        selStart = f.entry.selStart
        selEnd = f.entry.selEnd
        scrollY = f.entry.scrollY
        pinned = f.entry.pinned
    }

    /** Runs a step that only redraws something. If it fails, the failure is logged and the rest carries on. */
    private inline fun guard(what: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            ErrorLog.log(this, what, t)
        }
    }

    /**
     * Reopens the files that were open when the app was last left. Files that can no longer be read are skipped,
     * with a message naming them. Returns true when at least one file is showing again.
     */
    private fun restoreSession(): Boolean {
        try {
            return restoreSessionNow()
        } finally {
            restorePending = false
        }
    }

    private fun restoreSessionNow(): Boolean {
        if (!editorSettings.reopenLastFiles) return false
        // The last start died while reopening the files: don't try again, or the app would crash on every launch.
        if (sessionStore.startFailed()) {
            sessionStore.clear()
            sessionStore.markStarted()
            toast(getString(R.string.main_restore_crashed))
            return false
        }
        val session = sessionStore.load() ?: return false
        sessionStore.markStarting()
        // If the app is still running a few seconds later, the start worked.
        handler.postDelayed({ sessionStore.markStarted() }, 4000)
        // Until the files are showing again, the saved list must not be replaced by an empty one.
        sessionKept = true

        // Files in Termux or on a server are read afterwards, one at a time; the rest are reopened now.
        val plan = SessionPlan.split(session.entries, session.active)
        val files = ArrayList<SavedFile>()
        val failures = ArrayList<String>()
        val errors = ArrayList<Throwable>()
        var active = -1
        plan.direct.forEachIndexed { i, entry ->
            var shortName = getString(R.string.main_a_file)
            try {
                val uri = Uri.parse(entry.uri)
                shortName = uri.lastPathSegment ?: shortName
                val text = documents.read(uri)
                if (i == plan.directActive) active = files.size
                files.add(SavedFile(uri, documents.displayName(uri) ?: shortName, text, entry))
            } catch (t: Throwable) {
                // One file that can't be read (access lost, too large) must not stop the others.
                ErrorLog.log(this, "read $shortName", t)
                failures.add("$shortName (${ErrorLog.describe(t)})")
                errors.add(t)
            }
        }
        if (files.isEmpty()) {
            // Files whose access is gone would fail on every start, so they are forgotten.
            if (plan.later.isEmpty() && SessionPlan.accessLost(errors)) sessionKept = false
            if (failures.isNotEmpty()) toast(getString(R.string.main_restore_failed_list, failures.joinToString(", ")))
            restoreFolderFiles(plan.later, plan.laterActive)
            return false
        }
        return try {
            tabs.clear()
            tabs.addAll(files.map { toTab(it) })
            showTab(if (active >= 0) active else 0)
            sessionKept = false
            if (failures.isNotEmpty()) toast(getString(R.string.main_restore_some_failed, failures.joinToString(", ")))
            restoreFolderFiles(plan.later, plan.laterActive)
            true
        } catch (t: Throwable) {
            // Start with a blank file. The saved files are kept (see sessionKept), so the next start can try again;
            // a real crash loop is stopped by the mark set in markStarting.
            ErrorLog.log(this, "reopen", t)
            toast(getString(R.string.main_restore_failed_list, ErrorLog.describe(t)))
            loading = false
            tabs.clear()
            tabs.add(Tab(null, "untitled.txt"))
            activeTab = 0
            runCatching { showTab(0) }
            false
        }
    }

    /** How the git screens open a file here. */
    private val gitOpener: (String, Int) -> Boolean = { path, line -> !isFinishing && !isDestroyed && openGitPath(path, line) }

    override fun onDestroy() {
        if (GitHub.openFile === gitOpener) GitHub.openFile = null
        if (PluginHub.screen === pluginBridge) PluginHub.screen = null
        pluginBridge.close()
        if (::status.isInitialized) pluginShell.stop()
        PluginScreens.gone(this)
        gitMarks.stop()
        if (::editor.isInitialized) debug.stop()
        // Nothing queued (highlighting, autosave) may run against a screen that is gone.
        handler.removeCallbacksAndMessages(null)
        jobCancelled?.set(true)
        busy?.end()
        lsp?.shutdown()
        http.shutdown()
        if (::terminalPane.isInitialized && TerminalHub.ui === terminalPane) TerminalHub.ui = null
        if (::agentScreen.isInitialized) agentScreen.close()
        super.onDestroy()
        (getSystemService(Context.INPUT_SERVICE) as? InputManager)?.unregisterInputDeviceListener(deviceListener)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            sidebar.goBack() -> Unit
            sidebar.isOpen -> sidebar.close()
            // Inner pages first: folders in Termux and in the explorer (when that is on in its settings), and the
            // find bar. Then the screen before this one, and out of the app from the start screen.
            termuxShowing && termuxFiles.back() -> Unit
            explorerShowing && explorer.back() -> Unit
            assistantShowing && assistantSection.back() -> Unit
            currentTool() == Tool.EDITOR && findBar.isShown -> findBar.hide()
            else -> Tools.history.back(Tools.launch) { Tools.available(this, it) }?.let(::showKey) ?: confirmExit()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val u = data?.data
        if (resultCode != RESULT_OK || u == null) return
        when (requestCode) {
            REQ_OPEN -> {
                keepAccess(u)
                openUri(u) { showEditorScreen() }
            }
            REQ_SAVE_AS -> {
                // A file created with Save as must stay reachable after a restart, or it can't be reopened.
                keepAccess(u)
                saveByHand(u)
            }
            REQ_AGENT_FOLDER -> {
                val path = ToolFolders.path(u)
                if (path == null) toast(getString(R.string.main_folder_not_local)) else openAgentFolder(path)
            }
            REQ_FOLDER -> {
                workspace.onFolderPicked(u)
                // In the explorer, a folder on the phone's own storage is also where the explorer goes.
                if (explorerShowing) {
                    val id = try {
                        DocumentsContract.getTreeDocumentId(u)
                    } catch (_: Exception) {
                        null
                    }
                    if (id == null || !explorer.openPicked(id)) {
                        toast(getString(R.string.main_folder_not_local))
                    }
                    askOpenEditor()
                }
            }
        }
    }

    /**
     * A folder was opened for the code editor while the explorer shows: asks whether to go to the editor now.
     * "Not now" leaves the explorer showing; the folder stays open in the editor's sidebar for when it is visited.
     */
    private fun askOpenEditor() {
        if (isFinishing || isDestroyed) return
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.main_open_editor_title))
            .setMessage(getString(R.string.main_open_editor_message, workspace.folderName))
            .setPositiveButton(getString(R.string.main_open_editor_action)) { _, _ -> showEditorScreen() }
            .setNegativeButton(getString(R.string.main_not_now), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    /** Asks Android to keep access to [u] across restarts, so the file can be reopened next time. */
    private fun keepAccess(u: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: Exception) {
            // not all providers allow persistable grants; editing still works this session
        }
    }

    private var largeConfig = LargeFileConfig()
    private var largePlan = Plan.NONE

    /**
     * Works out what the size of the text turns off (Settings > Tools > Code editor > Large files) and tells the editor and the status bar
     * when that changes. It costs a comparison of numbers, so it runs after every edit.
     */
    private fun applyLargePlan() {
        if (!::status.isInitialized) return
        val plan = largeConfig.planFor(editor.text.length)
        if (plan == largePlan) return
        largePlan = plan
        editor.largeFile = plan
        status.largeMode = plan.active
    }

    /** Saves a change to the guides or the ruler made from a key, and shows it without building the screen again. */
    private fun changeGuides(change: () -> Unit) {
        change()
        editor.showIndentGuides = appearance.indentGuides
        editor.rulerColumn = if (appearance.ruler) appearance.rulerColumn else 0
        appearanceAtCreate = AppearanceSettings.signature(this)
    }

    /** Tells the person what large file mode has turned off for the text on the screen, and offers its settings. */
    private fun showLargeFileInfo() {
        val chars = editor.text.length
        AppTheme.dialogBuilder(this)
            .setTitle(LargeFileText.STATUS)
            .setMessage(LargeFileText.explain(largeConfig.planFor(chars), chars, largeConfig))
            .setPositiveButton(getString(R.string.main_ok), null)
            .setNeutralButton(getString(R.string.main_settings)) { _, _ -> startActivity(Intent(this, LargeFileActivity::class.java)) }
            .show().also { AppTheme.styleDialog(it, this) }
    }

    /** Hands the colouring the limit for a long line and the margin of lines it colours (Settings > Tools > Code editor > Large files). */
    private fun applyLargeFileSettings() {
        largeConfig = largeFiles.config()
        applyLargePlan()
        if (!::colouring.isInitialized) return
        if (colouring.configure(largeFiles.longLineLimit, largeFiles.highlightMargin)) {
            handler.removeCallbacks(highlightTask)
            handler.post(highlightTask)
        }
    }

    /** Reads the language server waits and the layout widths, which are needed before the screen is put together. */
    private fun loadTunings() {
        val saved = TweakSettings(this)
        LspTuning.current = LspTuning.read(saved)
        WindowSize.widths = savedWidths(saved)
    }

    /** Hands the typing options, tags, clipboard, shortcuts, word wrap and the key rows their current settings. */
    private fun applySettings() {
        EditorTuning.current = TuningSettings(this).read()
        loadTunings()
        applyLargeFileSettings()
        editor.autoClose = editorSettings.autoClose
        editor.smartIndent = editorSettings.smartIndent
        editor.indentDefault = editorSettings.indentDefault
        editor.closeTags = editorSettings.closeTags
        editor.splitTags = editorSettings.splitTags
        editor.renameTags = editorSettings.renameTags
        editor.quoteAttributes = editorSettings.quoteAttributes
        editor.matchHighlight = editorSettings.matchHighlight
        editor.wholeLineClipboard = editorSettings.wholeLineClipboard
        editor.plainPaste = editorSettings.plainPaste
        editor.hardwareShortcuts = editorSettings.hardwareShortcuts
        editor.wordWrap = editorSettings.wordWrap
        status.view.visibility = if (editorSettings.showStatusBar) View.VISIBLE else View.GONE
        status.showScope = editorSettings.showScope
        editor.snippetsOn = editorSettings.snippets
        editor.snippetsTab = editorSettings.snippetsTab
        editor.abbreviationsOn = editorSettings.abbreviations
        editor.abbreviationCursor = editorSettings.abbreviationCursor
        editor.snippetSource = SnippetSource(builtIn = editorSettings.snippetsBuiltIn, user = UserSnippets.load(this), plugin = PluginContributions.current.snippets)
        editor.completion.enabled = editorSettings.completion
        editor.completion.minLetters = editorSettings.completionMinLetters
        editor.completion.delayMs = editorSettings.completionDelay
        editor.completion.otherFiles = editorSettings.completionOtherFiles
        editor.completion.acceptWithEnter = editorSettings.completionEnter
        editor.completion.others = { tabs.filterIndexed { i, _ -> i != activeTab }.map { it.text } }
        editor.completion.plugins = pluginWords
        editor.pluginHooks = pluginWords
        editor.multi.enabled = editorSettings.multiCursor
        editor.multi.max = editorSettings.multiCursorMax
        editor.multi.matchCase = editorSettings.multiCursorMatchCase
        editor.multi.wholeWord = editorSettings.multiCursorWholeWord
        editor.multi.pasteLines = editorSettings.multiCursorPasteLines
        editor.multi.onMessage = { msg -> Toast.makeText(this, this.ui(msg), Toast.LENGTH_SHORT).show() }
        editor.bookmarksOn = editorSettings.bookmarks
        editor.jumpHistoryOn = editorSettings.jumpHistory
        editor.codeFolding = editorSettings.codeFolding
        editor.foldBy = editorSettings.foldBy
        editor.foldMinLines = editorSettings.foldMinLines
        editor.foldMarkers = editorSettings.foldMarkers
        editor.pinchZoom = editorSettings.pinchZoom
        editor.zoomMinSp = editorSettings.zoomMinSp
        editor.zoomMaxSp = editorSettings.zoomMaxSp
        editor.onZoomChanged = { sp ->
            appearance.fontSize = sp.coerceIn(AppearanceSettings.MIN_FONT_SIZE, AppearanceSettings.MAX_FONT_SIZE)
            appearanceAtCreate = AppearanceSettings.signature(this)
        }
        editor.colorSwatches = editorSettings.colorSwatches
        editor.clickableLinks = editorSettings.clickableLinks
        editor.linkColor = colorAccent
        editor.onOpenUrl = { url -> confirmOpenUrl(url) }
        if (!editorSettings.splitView) closeSplitView()
        if (::adaptive.isInitialized) adaptive.apply()
        keyBar.reload()
        applyKeyBarVisibility()
    }

    private fun hardwareKeyboardConnected(): Boolean {
        for (id in InputDevice.getDeviceIds()) {
            val d = InputDevice.getDevice(id) ?: continue
            if (!d.isVirtual && d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC &&
                (d.sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD
            ) return true
        }
        return false
    }

    private fun applyKeyBarVisibility() {
        if (!::keyBar.isInitialized) return
        // While the terminal in the quick panel is being typed in, the editor's keys make way for the terminal's.
        val inTerminal = ::terminalPane.isInitialized && terminalPane.terminal.hasFocus()
        val hide = inTerminal || !editorSettings.showKeyRows || (editorSettings.hideKeysWithKeyboard && hardwareKeyboardConnected())
        keyBar.view.visibility = if (hide) View.GONE else View.VISIBLE
    }

    // ---------------------------------------------------------------------- UI

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun button(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        setTextColor(colorText)
        AppTheme.button(this@MainActivity, this, palette)
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(12), 0, dp(12), 0)
        setOnClickListener { onClick() }
    }

    /** Edge-to-edge: keeps the content of [v] clear of the system bars and the keyboard. */
    private fun fitInsets(v: View) {
        v.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                view.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(
                    insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom
                )
            }
            insets
        }
    }

    private fun commandButton() = Icons.button(this, Icon.COMMANDS, getString(R.string.main_command_palette), colorText) { commandPalette.open() }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorBg)
        }

        fitInsets(root)

        // Top bar: the sidebar button and the file name on the left, the three-dot menu on the right.
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(colorBar)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        bar.addView(
            Icons.button(this, Icon.MENU, getString(R.string.main_sidebar), colorText) { sidebar.toggle() },
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        titleView = TextView(this).apply {
            setTextColor(colorAccent)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            setPadding(dp(6), 0, 0, 0)
        }
        bar.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(commandButton(), LinearLayout.LayoutParams(dp(48), dp(48)))
        panelButton = Icons.button(this, Icon.TERMINAL, getString(R.string.main_toggle_terminal), colorText) { toggleQuickPanel() }
        bar.addView(panelButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        runButton = Icons.button(this, Icon.RUN, getString(R.string.main_run_desc), colorAccent) { commands.guarded(Command("menu.run", getString(R.string.main_run)) { runner.run() }).run() }.apply {
            setOnLongClickListener {
                runner.run(change = true)
                true
            }
        }
        bar.addView(runButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        menuButton = Icons.button(this, Icon.MORE_VERT, getString(R.string.main_menu), colorText) { showMenu() }
        bar.addView(menuButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // A thin line under the bar, matching the cards on the Settings screens.
        root.addView(View(this).apply { setBackgroundColor(palette.outline) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))

        // The tab bar, under the top bar. It only shows while two or more files are open.
        tabStrip = TabStrip(
            this, palette,
            onSelect = { switchTo(it) },
            onClose = { closeTabs(listOf(tabs[it])) },
            onMenu = { i, anchor -> tabMenu(tabs[i], anchor) },
        )
        root.addView(tabStrip.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))

        status = EditorStatus(this, palette, handler, { editor }, { lang })

        editor = CodeEditText(this).apply {
            // Font, size, line height, margins, colours, cursor and selection; see Settings > Appearance.
            applyAppearance(appearance, palette)
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            wordWrap = editorSettings.wordWrap
            filters = arrayOf<InputFilter>(AutoIndentFilter)
            onCursorMoved = {
                refreshStatus()
                pluginCursorMoved()
            }
            onViewScrolled = { pluginScrolled() }
            onFocusMoved = { focused -> pluginTab()?.let { PluginHub.watch.focus(it.docId, focused) } }
            onFoldsChanged = { pluginFoldsChanged() }
            onBookmarksChanged = { pluginBookmarksChanged() }
            breakpoints.onChanged = { pluginBreakpointsChanged() }
            onChangeTap = { offset ->
                val line = text.subSequence(0, offset.coerceIn(0, text.length)).count { it == '\n' }
                gitMarks.peek(line)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                    status.beforeEdit(s, a, b)
                }

                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                    status.onEdit(s, a, c)
                    if (s != null) pluginTextChanged(s, a, b, c)
                }

                override fun afterTextChanged(s: Editable?) {
                    editSerial++
                    if (loading) lsp?.textReplaced() else lsp?.textChanged()
                    http.schedule()
                    if (!loading && !readOnly && !modified) {
                        modified = true
                        refreshTitle()
                    }
                    if (!loading && !readOnly) {
                        scheduleAutosave()
                        if (editorSettings.crashRecovery) {
                            handler.removeCallbacks(recoveryTask)
                            handler.postDelayed(recoveryTask, 2000L)
                        }
                    }
                    if (::inline.isInitialized) if (loading || readOnly) inline.dismiss() else inline.textChanged()
                    handler.removeCallbacks(highlightTask)
                    // Colouring a long text reads only the lines on the screen, so the wait is the same for any length.
                    handler.postDelayed(highlightTask, largeFiles.highlightDelayMs.toLong())
                    applyLargePlan()
                    status.afterEdit(loading)
                    gitMarks.textChanged()
                    // Posted: the review's marks are spans, which are not to be changed while the text is changing.
                    handler.post { this@MainActivity.review.refresh() }
                }
            })
        }
        colouring = EditorColouring(editor)
        lsp = LspEditor(this, editor, handler, lspHost).also {
            editor.completion.remote = it
            it.assist = assistant.problems
        }
        editor.onRightClick = { x, y -> EditorContextMenu.show(editor, lsp, x, y) }
        colouring.onLongLines = { long ->
            editor.longLines = long
            status.longLines = long
            handler.post { status.refresh() }
        }
        colouring.configure(largeFiles.longLineLimit, largeFiles.highlightMargin)
        status.onTap = { if (largePlan.active) showLargeFileInfo() }
        status.onPositionTap = { keyBar.shortcut('g', ctrl = true, alt = false, shift = false) }
        status.onServerTap = { lsp?.showStatus() }
        status.onLongPress = { quickJump() }
        status.serverScope = { offset -> lsp?.scopeNames(offset) }
        status.onScopeTap = { lsp?.showBreadcrumbs() == true }
        status.onLineEndingTap = {
            if (editorSettings.textTools) {
                TextToolRunner.menu(
                    this, editor, editorSettings.textToolOptions(), getString(R.string.main_line_endings), listOf(TextTool.TO_LF, TextTool.TO_CRLF),
                )
            }
            editorSettings.textTools
        }
        status.onEncodingTap = {
            showEncodingMenu()
            true
        }

        val splitRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        splitRow.addView(editor, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        splitPane = buildSplitPane()
        splitRow.addView(splitPane, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        root.addView(splitRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(review.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        inline = InlineSuggest(this, editor) { fileName }
        editor.acceptSuggestion = inline::accept
        editor.onSuggestionCursor = inline::cursorMoved
        root.addView(inline.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(dictation.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Find and replace bar, then the two scrollable rows of extra keys (symbols included).
        findBar = FindBar(this, editor, colorBar, colorBg, colorText, colorAccent)
        root.addView(findBar.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        keyBar = KeyBar(this, editor, colorBar, colorKey, colorText, colorAccent, object : KeyActions {
            override fun openCommandPalette() = commandPalette.open()
            override fun dictate() = dictation.open()
            override fun toggleIndentGuides() = changeGuides { appearance.indentGuides = !appearance.indentGuides }

            override fun toggleRuler() = changeGuides { appearance.ruler = !appearance.ruler }

            override fun save() = this@MainActivity.save()
            override fun openFind(replace: Boolean) = findBar.show(replace)
            override fun closeFind(): Boolean {
                if (!findBar.isShown) return false
                findBar.hide()
                return true
            }

            override fun commentSyntax(): Pair<String, String>? = lang.commentPair
            override fun closeTab() = closeTabs(listOf(tabs[activeTab]))
            override fun switchTab(step: Int) = this@MainActivity.switchTab(step)
            override fun previewFile() = this@MainActivity.previewFile()
            override fun runFile() = runner.run()
            override fun toggleReadOnly() = this@MainActivity.toggleReadOnly()
            override fun compareWithSaved() = this@MainActivity.compareWithSaved()
        })
        editor.onModifiedChar = { keyBar.onTypedChar(it) }
        editor.onShortcut = { c, ctrl, alt, shift -> keyBar.shortcut(c, ctrl, alt, shift) }
        editor.onHistoryChanged = { keyBar.refreshStates() }
        editor.editGate = pluginEditGate
        editor.lang = lang
        keyBar.setLanguage(lang)
        root.addView(http.panel.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(debug.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(keyBar.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(status.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // The explorer and the editor share the screen, and the sidebar slides over either, so all sit in one frame.
        editorScreen = root
        buildTerminal(root)
        explorer = FileExplorer(this, palette, appearance.font.typeface(), explorerHost)
        fitInsets(explorer.view)
        sidebar = Sidebar(this, workspace, sidebarHost, palette)
        registerCommands()
        fitInsets(terminalScreen)
        termuxFiles = TermuxFilesScreen(this, palette, appearance.font.typeface(), termuxHost)
        fitInsets(termuxFiles.view)
        workspace.onFolderChanged = {
            sidebar.onFolderChanged()
            if (agentShowing) agentScreen.show()
        }
        val frame = FrameLayout(this)
        frame.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(explorer.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(terminalScreen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        agentScreen = com.whatcode.assistant.AgentScreen(this) { sidebar.toggle() }
        agentScreen.view.visibility = View.GONE
        fitInsets(agentScreen.view)
        frame.addView(agentScreen.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        assistantSection = com.whatcode.assistant.AssistantSection(this) { sidebar.toggle() }
        assistantSection.view.visibility = View.GONE
        fitInsets(assistantSection.view)
        frame.addView(assistantSection.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(termuxFiles.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(sidebar.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(frame)
        adaptive = AdaptiveLayout(
            sidebar, listOf(root, explorer.view, terminalScreen, termuxFiles.view, agentScreen.view, assistantSection.view),
            { editorSettings.dockSidebar }, { resources.configuration.screenWidthDp }, { splitTabIndex >= 0 }, ::closeSplitView,
        )
        adaptive.apply()
        setScreen(explorerShowing, terminalShowing, termuxShowing)
        if (restoreAgent) openAgentScreen()
        if (restoreAssistant || intent?.getBooleanExtra(EXTRA_ASSISTANT, false) == true) openAssistantSection()
        intent?.removeExtra(EXTRA_ASSISTANT)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Back from the start screen of a tool with a screen of its own.
        if (intent.getBooleanExtra(Tools.EXTRA_EXIT, false)) return confirmExit()
        if (intent.getBooleanExtra(Tools.EXTRA_REMOTE, false)) takeRemote()
        // A file picked on a tool's own screen, inside the opened folder.
        intent.getStringExtra(Tools.EXTRA_OPEN)?.let {
            openGitPath(it, intent.getIntExtra(Tools.EXTRA_LINE, 0))
            return
        }
        // A place picked under a folder's name on a server's screen.
        when (intent.getStringExtra(EXTRA_PLACE)) {
            PLACE_PHONE -> intent.getStringExtra(EXTRA_PLACE_FOLDER)?.let(::openPhoneFolder)
            PLACE_TERMUX -> Tools.ask(this, Tool.TERMUX) { openTermuxFilesScreen() }
        }
        intent.getStringExtra(Tools.EXTRA_SCREEN)?.let { key -> Tool.values().firstOrNull { it.key == key }?.let(::showScreen) }
        if (intent.getBooleanExtra(EXTRA_ASSISTANT, false) && ::assistantSection.isInitialized) openAssistantSection()
    }

    /** What the sidebar asks of this screen: open a file, open it at a match, say which file is open. */
    private val sidebarHost = object : SidebarHost {
        override fun openFile(uri: Uri) {
            if (uri != fileUri) openUri(uri)
        }

        override fun openFileAt(uri: Uri, line: Int, col: Int, length: Int) {
            openUri(uri) { if (fileUri == uri) selectRange(line, col, length) }
        }

        override fun hasUnsavedChanges(file: Uri): Boolean = tabsOf(file).any { isModified(it) }

        override fun filesReplaced(files: List<Uri>) = files.forEach(::reloadReplaced)

        override fun currentFile(): Uri? = fileUri ?: termuxRef?.let { Uri.parse(addressOfRef(it)) }

        override fun explorerShowing(): Boolean = this@MainActivity.explorerShowing

        override fun showExplorer() = showExplorerScreen()

        override fun showEditor() = showEditorScreen()

        override fun terminalShowing(): Boolean = this@MainActivity.terminalShowing

        override fun terminalEnabled(): Boolean = terminalTool()

        override fun showTerminal() = openTerminalScreen()

        override fun termuxFilesShowing(): Boolean = this@MainActivity.termuxShowing

        override fun showTermuxFiles() = Tools.ask(this@MainActivity, Tool.TERMUX) { openTermuxFilesScreen() }

        override fun showTool(tool: Tool) = Tools.ask(this@MainActivity, tool) { showScreen(tool) }

        override fun showRemoteFiles() {
            Tools.ask(this@MainActivity, Tool.REMOTE) {
                showScreen(Tool.REMOTE)
            }
        }

        override fun showAgent() = openAgentScreen()

        override fun showAssistant() = openAssistantSection()

        override fun assistantShowing(): Boolean = this@MainActivity.assistantShowing

        override fun assistantPages(): List<Int> = if (::assistantSection.isInitialized) assistantSection.pages else emptyList()

        override fun assistantPage(): Int = if (::assistantSection.isInitialized) assistantSection.page else 0

        override fun showAssistantPage(index: Int) {
            assistantSection.showPage(index)
        }

        override fun pickAgentModel(small: Boolean) = agentScreen.pickModel(small)

        override fun agentShowing(): Boolean = this@MainActivity.agentShowing

        override fun showApiTester() {
            ApiTesterActivity.open(this@MainActivity, (workspace.folderSource as? FolderSource.Phone)?.path)
        }

        override fun showSchemaEditor() {
            SchemaActivity.open(this@MainActivity, (workspace.folderSource as? FolderSource.Phone)?.path)
        }

        override fun showPlugins() {
            startActivity(Intent(this@MainActivity, PluginsActivity::class.java))
        }

        override fun explorerAction(action: ExplorerAction) {
            when (action) {
                ExplorerAction.OPEN -> openPicker()
                ExplorerAction.OPEN_FOLDER -> workspace.pickFolder()
                ExplorerAction.FIND_FILE -> explorer.findFile()
                ExplorerAction.BOOKMARK_CURRENT -> explorer.toggleBookmarkCurrent()
                ExplorerAction.TRASH -> explorer.openTrash()
                ExplorerAction.SETTINGS -> startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
            }
        }

        override fun explorerOptions(): ExplorerOptions = explorer.options

        override fun settingsNeedAttention(): Boolean = updates.needsAttention()

        override fun openExplorerPath(path: String) = explorer.openPathFromSidebar(path)

        override fun browseArchive(file: File) {
            showExplorerScreen()
            explorer.browseFromSidebar(file)
        }

        override fun extractArchive(file: File) {
            showExplorerScreen()
            explorer.extractFromSidebar(file)
        }

        override fun currentExplorerPath(): String = explorer.path

        override fun runFile(change: Boolean) = runner.run(change)

        override fun runTools(done: (RunController.Tools) -> Unit) = runner.tools(done)

        override fun runTask(dir: String, task: Task) = runner.runTask(dir, task)

        override fun tasks(): TaskController = this@MainActivity.tasks

        override fun openTerminalPanel() {
            if (!quickPanel.isOpen) toggleQuickPanel()
        }

        override fun newTerminalTab() = this@MainActivity.newTerminalTabShown()

        override fun sidePanels(): com.whatcode.explorer.SidePanelHost = sidePanelHost

        override fun gitFolder(): String? = workspace.localPath

        override fun folderOpen(): Boolean = workspace.hasFolder

        override fun gitConnect(restart: Boolean, done: () -> Unit) {
            TerminalHub.settings.enabled = true
            val connected = {
                gitMarks.refresh()
                done()
            }
            if (restart && TerminalHub.bridge.installed() && TerminalHub.bridge.permissionGranted()) {
                TerminalHub.ensureServer(restart = true) { failed ->
                    if (!isFinishing && !isDestroyed) {
                        if (failed == null) connected() else terminalSetup.showHelp(failed)
                    }
                }
            } else {
                terminalSetup.run(connected)
            }
        }

        override fun openPath(path: String, line: Int): Boolean = openGitPath(path, line)

        override fun gitChanged() {
            if (explorerShowing) explorer.onResume() else if (!terminalShowing && !termuxShowing && !agentShowing && !assistantShowing) checkDiskChanged()
            gitMarks.refresh()
        }

        override fun appendToGitignore(pattern: String, done: (Boolean) -> Unit) {
            val rootId = workspace.rootId ?: return done(false)
            Thread {
                val ok = runCatching {
                    val cr = contentResolver
                    val existing = workspace.listChildren(rootId).firstOrNull { !it.isDir && it.name == ".gitignore" }
                    if (existing != null) {
                        val uri = workspace.uriFor(existing.id) ?: error("no address")
                        val old = cr.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                        val text = old + (if (old.isNotEmpty() && !old.endsWith("\n")) "\n" else "") + pattern + "\n"
                        (cr.openOutputStream(uri, "wt") ?: error("no stream")).use { it.write(text.toByteArray()) }
                    } else {
                        val tree = workspace.uriFor(rootId) ?: error("no address")
                        val doc = DocumentsContract.createDocument(cr, tree, "application/octet-stream", ".gitignore") ?: error("no document")
                        (cr.openOutputStream(doc, "wt") ?: error("no stream")).use { it.write((pattern + "\n").toByteArray()) }
                    }
                    true
                }.getOrDefault(false)
                runOnUiThread { done(ok) }
            }.start()
        }
    }

    /** The tabs that show [file], also when they know it by another address for the same path. */
    private fun tabsOf(file: Uri): List<Tab> {
        val path = pathOf(file)
        if (FolderAddress.parse(file.toString()) != null) {
            return tabs.filter { t -> termuxOf(t)?.let { addressOfRef(it) } == file.toString() }
        }
        return tabs.filter { t -> uriOf(t)?.let { it == file || (path != null && pathOf(it) == path) } == true }
    }

    /** Reads again the tabs of a file that a replace in files (or its undo) wrote, unless they have unsaved changes. */
    private fun reloadReplaced(file: Uri) {
        val source = FolderAddress.parse(file.toString())
        for (tab in tabsOf(file)) {
            if (isModified(tab)) continue
            if (source != null) {
                reloadFromSource(tab, source)
                continue
            }
            val uri = uriOf(tab) ?: continue
            val active = isActive(tab)
            if (active) storeActive()
            try {
                val (modifiedAt, size) = stampFor(uri)
                val before = tab.text
                tab.takeFromDisk(documents.readEncoded(uri, overrideEncoding = tab.encoding).text, modifiedAt, size)
                if (tab.text != before) pluginReloaded(tab)
            } catch (e: Exception) {
                ErrorLog.log(this, "reload", e)
            }
            if (active) showTab(activeTab)
        }
    }

    /** Reads again an unchanged tab of a file in Termux or on a server. */
    private fun reloadFromSource(tab: Tab, target: FolderAddress.Target) {
        readFolderFile(target, java.util.concurrent.atomic.AtomicBoolean()) { read ->
            if (read !is FolderRead.Editable || tab !in tabs || isModified(tab)) return@readFolderFile
            val active = isActive(tab)
            if (active) storeActive()
            val before = tab.text
            tab.takeFromDisk(read.text, 0L, 0L)
            tab.termux = read.ref
            if (tab.text != before) pluginReloaded(tab)
            if (active) showTab(activeTab)
        }
    }

    /** Opens a file of the opened folder by its path in Termux, at [line] (from 1; 0 leaves the cursor). */
    private fun openGitPath(path: String, line: Int): Boolean {
        val uri = workspaceUri(path) ?: return false
        val then = {
            showEditorScreen()
            if (line > 0) editor.post { editor.jumpTo(lineOffset(editor.text, line)) }
            Unit
        }
        // A file that is open already comes to the front as it is, with whatever was typed in it.
        val open = tabs.indices.firstOrNull { uriOf(tabs[it])?.let { u -> pathOf(u) } == path }
        if (open != null) {
            switchTo(open)
            then()
        } else {
            openUri(uri, then)
        }
        return true
    }

    /** The address of the file at [path] when it is inside the opened folder, else null. */
    private fun workspaceUri(path: String): Uri? {
        val id = workspace.rootId ?: return null
        workspace.folderSource?.let { source ->
            val inside = source.localPath?.trimEnd('/')?.takeIf { path.startsWith("$it/") }
            return if (inside != null) workspace.uriFor(path) else null
        }
        val root = workspace.localPath?.trimEnd('/') ?: return null
        if (!path.startsWith("$root/")) return null
        val rel = path.removePrefix(root)
        // A volume's own root id ends with its colon ("primary:"): the path inside it follows without a slash.
        val childId = if (id.endsWith(":")) id + rel.removePrefix("/") else id.trimEnd('/') + rel
        return workspace.uriFor(childId)
    }

    /** Where line [line] (from 1) of [text] begins, or the end of the text when it has fewer lines. */
    private fun lineOffset(text: CharSequence, line: Int): Int {
        var at = 0
        repeat(line - 1) {
            val next = text.indexOf('\n', at)
            if (next < 0) return text.length
            at = next + 1
        }
        return at
    }

    // ------------------------------------------------------------------ language servers

    /** The address a file in tab [t] has for a language server, or null for a text that has no file. */
    private fun lspUriOf(t: Tab): String? {
        val u = uriOf(t) ?: return null
        val path = pathOf(u)
        return if (path != null) Lsp.fileUri(path) else Lsp.documentUri(u.toString(), nameOf(t))
    }

    /** What [LspEditor] asks of this screen. */
    private val lspHost = object : LspEditor.Host {
        override fun showing(): LspEditor.Ident? {
            val t = tabs.getOrNull(activeTab) ?: return null
            RemoteLsp.placeOf(termuxOf(t))?.let { return LspEditor.Ident(it.uri, lang.name, it.connectionId) }
            val uri = lspUriOf(t) ?: return null
            return LspEditor.Ident(uri, lang.name)
        }

        override fun openFiles(): Set<String> = tabs.mapNotNull { RemoteLsp.placeOf(termuxOf(it))?.uri ?: lspUriOf(it) }.toSet()

        override fun open(uri: String, line: Int, character: Int): Boolean = openLspPlace(uri, line, character)

        override fun editTab(uri: String, edits: List<RangeEdit>): Boolean = editOtherTab(uri, edits)

        override fun readOnly(): Boolean = this@MainActivity.readOnly

        override fun workspacePath(): String? = workspace.localPath

        override fun remoteWorkspace(): String? = RemoteLsp.folderOf(workspace.folderSource)

        override fun indent(): Pair<Int, Boolean> {
            val unit = editor.indentUnitNow()
            return if (unit.startsWith("\t")) editorSettings.tabWidth to false else unit.length.coerceIn(1, 16) to true
        }

        override fun statusChanged() {
            status.server = lsp?.statusText().orEmpty()
        }

        override fun scopeChanged() {
            status.refresh()
        }
    }

    /** Shows the file [uri] a language server named, with the cursor at [line] and [character] (from 0). */
    private fun openLspPlace(uri: String, line: Int, character: Int): Boolean {
        val then = {
            showEditorScreen()
            editor.post { editor.jumpTo(Lsp.offset(editor.text, line, character)) }
            Unit
        }
        val open = tabs.indices.firstOrNull { (RemoteLsp.placeOf(termuxOf(tabs[it]))?.uri ?: lspUriOf(tabs[it])) == uri }
        if (open != null) {
            if (open != activeTab) switchTo(open)
            then()
            return true
        }
        // A place in another file of the server the file on screen is on.
        val server = RemoteLsp.placeOf(tabs.getOrNull(activeTab)?.let { termuxOf(it) })
        if (server != null) {
            val address = RemoteLsp.addressOf(server.connectionId, uri) ?: return false
            openUri(Uri.parse(address), then)
            return true
        }
        val path = Lsp.pathOf(uri) ?: return false
        val target = workspaceUri(path) ?: File(path).takeIf { it.isFile && it.canRead() }?.let { Uri.fromFile(it) } ?: return false
        openUri(target, then)
        return true
    }

    /** Makes [edits] in the open file [uri] when it is not the one on screen (a rename that reached it). */
    private fun editOtherTab(uri: String, edits: List<RangeEdit>): Boolean {
        val i = tabs.indices.firstOrNull { it != activeTab && (RemoteLsp.placeOf(termuxOf(tabs[it]))?.uri ?: lspUriOf(tabs[it])) == uri } ?: return false
        val t = tabs[i]
        if (t.readOnly) return false
        val spans = Lsp.resolve(t.text, edits)
        t.text = Lsp.applyEdits(t.text, edits)
        // The bookmarks and folds move with the text, from the end of the file back so the places stay right.
        t.navigation?.let { nav -> for ((from, to, with) in spans.asReversed()) nav.edited(from, to - from, with.length) }
        t.history = null // its steps describe the text as it was
        t.selStart = t.selStart.coerceIn(0, t.text.length)
        t.selEnd = t.selEnd.coerceIn(0, t.text.length)
        t.modified = true
        refreshTabs()
        pluginReloaded(t)
        return true
    }

    /** The change bars of the editor, and what stands behind them. */
    private val gitMarks by lazy {
        GitEditorMarks(this, object : GitEditorMarks.Host {
            override fun path(): String? = pathOf(fileUri)
            override fun text(): CharSequence = editor.text
            override fun comparable(): Boolean =
                !largePlan.active && activeEncoding.shortLabel.startsWith("UTF-8")
            override fun editable(): Boolean = !readOnly
            override fun show(marks: List<GitMark>) {
                editor.changeMarks = marks
            }
            override fun apply(edit: TextEdit) = editor.applyStep(edit)
            override fun openText(name: String, content: String) {
                showEditorScreen()
                openReadOnlyTab(name, content)
            }
        })
    }

    /** The file path the terminal can reach for [u]: a file, or a document on the phone's own storage. */
    private fun pathOf(u: Uri?): String? = when {
        u == null -> null
        u.scheme == "file" -> u.path
        u.authority == "com.android.externalstorage.documents" || u.authority == "com.termux.documents" ->
            runCatching { TerminalFolders.fromDocumentId(DocumentsContract.getDocumentId(u)) }.getOrNull()
        else -> null
    }

    /** Opens [path], in the tab that has it when one does, and puts the cursor on [line]. */
    private fun showLine(path: String, line: Int) {
        val uri = tabs.mapNotNull { it.uri }.firstOrNull { pathOf(it) == path }
            ?: if (pathOf(fileUri) == path) fileUri!! else Uri.fromFile(java.io.File(path))
        openUri(uri) {
            showEditorScreen()
            editor.post { com.whatcode.editor.BreakpointGutter.offsetOfLine(editor.text, line)?.let { editor.jumpTo(it) } }
        }
    }

    /** What Run needs from this screen. */
    private val runHost = object : RunController.Host {
        override fun fileName(): String = this@MainActivity.fileName
        override fun hasFile(): Boolean = fileUri != null
        override fun filePath(): String? = pathOf(fileUri)
        override fun workspacePath(): String? = workspace.localPath
        override fun text(): String = editor.text.toString()
        override fun previewJavascript(): Boolean = editorSettings.previewJavascript
        override fun terminalOn(): Boolean = TerminalHub.settings.enabled
        override fun openTerminalSettings() {
            startActivity(Intent(this@MainActivity, com.whatcode.settings.TerminalActivity::class.java))
        }

        override fun saveThen(then: () -> Unit) {
            if (!modified || readOnly) return then()
            if (fileUri == null) {
                val t = tabs.getOrNull(activeTab)
                return if (termuxRef != null && t != null) beforeSave(t, "manual") { saveTermux(t, then = then) } else then()
            }
            save()
            var waits = 0
            handler.post(object : Runnable {
                override fun run() {
                    if (isFinishing || isDestroyed) return
                    when {
                        !modified && !writing && busy == null && !formattingForSave && savesAsked.isEmpty() -> then()
                        (writing || busy != null || formattingForSave || savesAsked.isNotEmpty()) && waits++ < 600 -> handler.postDelayed(this, 100)
                        // The save failed or is waiting for an answer: Run is tapped again after that.
                    }
                }
            })
        }

        override fun runInTerminal(dir: String, command: String, after: String, started: (TerminalSession) -> Unit) {
            openTerminal {
                if (!terminalShowing && !explorerShowing && !termuxShowing && !agentShowing && !assistantShowing && !quickPanel.isOpen) showQuickPanel()
                started(TerminalHub.runIn(dir, command, after))
                terminalPane.tabsChanged()
            }
        }
    }

    /** What the file explorer asks of this screen: open a file in the editor, open the sidebar. */
    private val explorerHost = object : FileExplorer.Host {
        override fun prepareTermux(then: () -> Unit) {
            terminalSetup.run(then)
        }

        override fun openFolderInEditor(folder: File) = this@MainActivity.openFolderInEditor(FolderSource.Phone(folder.absolutePath))

        override fun openFile(file: File) {
            openUri(Uri.fromFile(file)) { showEditorScreen() }
        }

        override fun openReadOnlyText(name: String, content: String) {
            openReadOnlyTab(name, content)
            showEditorScreen()
        }

        override fun openMenu() = sidebar.toggle()

        override fun openCommands() = commandPalette.open()

        override fun openTermuxFiles() {
            Tools.ask(this@MainActivity, Tool.TERMUX) { openTermuxFilesScreen() }
        }

        override fun openServer(id: String) = openServerFiles(id)

        override fun pathMoved(from: String, to: String) = followPath(from, to)

        override fun pathDeleted(path: String) = forgetPath(path)
    }

    /** The address a file in an open tab has after [from] was renamed or moved to [to], or null if it did not change. */
    private fun movedUri(uri: Uri?, from: String, to: String): Uri? {
        if (uri?.scheme != "file") return null
        val moved = ExplorerPaths.rebase(uri.path ?: return null, from, to) ?: return null
        return Uri.fromFile(File(moved))
    }

    /** A file or folder was renamed or moved in the explorer: the tabs that were open in it keep their files. */
    private fun followPath(from: String, to: String) {
        var changed = false
        tabs.forEachIndexed { i, tab ->
            val showing = i == activeTab
            val moved = movedUri(if (showing) fileUri else tab.uri, from, to) ?: return@forEachIndexed
            val name = moved.lastPathSegment ?: return@forEachIndexed
            if (showing) {
                fileUri = moved
                fileName = name
                lang = Highlighter.languageFor(name)
            } else {
                tab.uri = moved
                tab.name = name
            }
            changed = true
        }
        if (changed) {
            refreshTitle()
            guard("session") { saveSession() }
        }
    }

    /**
     * A file or folder was deleted in the explorer. The tabs that were open in it stay, with their text, as changes
     * not saved yet and no file: Save asks where to put them, and closing asks first.
     */
    private fun forgetPath(path: String) {
        var changed = false
        tabs.forEachIndexed { i, tab ->
            val showing = i == activeTab
            val uri = if (showing) fileUri else tab.uri
            val where = if (uri?.scheme == "file") uri.path else null
            if (where == null || !ExplorerPaths.isInside(where, path)) return@forEachIndexed
            if (showing) {
                fileUri = null
                modified = true
            } else {
                tab.uri = null
                tab.modified = true
            }
            changed = true
        }
        if (changed) {
            handler.removeCallbacks(autosaveTask)
            refreshTitle()
            guard("session") { saveSession() }
        }
    }

    /** Shows the explorer, the editor or the terminal. Nothing is closed or saved: the tabs stay as they are. */
    private fun setScreen(explorerOn: Boolean, terminalOn: Boolean = false, termuxOn: Boolean = false, agentOn: Boolean = false, assistantOn: Boolean = false) {
        assistantShowing = assistantOn
        val wasAgent = agentShowing
        agentShowing = agentOn
        val wasTermux = termuxShowing
        explorerShowing = explorerOn
        terminalShowing = terminalOn
        termuxShowing = termuxOn
        if (::explorer.isInitialized) LayoutMotion.reveal(explorer.view, explorerOn)
        if (::editorScreen.isInitialized) LayoutMotion.reveal(editorScreen, !(explorerOn || terminalOn || termuxOn || agentOn || assistantOn))
        if (::terminalScreen.isInitialized) {
            LayoutMotion.reveal(terminalScreen, terminalOn)
            placeTerminal()
        }
        if (::termuxFiles.isInitialized) {
            LayoutMotion.reveal(termuxFiles.view, termuxOn)
            // The connection to the server is only held while the screen shows.
            if (termuxOn && !wasTermux) termuxFiles.show() else if (!termuxOn && wasTermux) termuxFiles.hide()
        }
        if ((explorerOn || terminalOn || termuxOn || agentOn || assistantOn) && ::editor.isInitialized) {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(editor.windowToken, 0)
        }
        if (::agentScreen.isInitialized) {
            LayoutMotion.reveal(agentScreen.view, agentOn)
            if (agentOn && !wasAgent) agentScreen.show() else if (!agentOn && wasAgent) agentScreen.hide()
        }
        if (::assistantSection.isInitialized) {
            LayoutMotion.reveal(assistantSection.view, assistantOn)
            if (assistantOn) assistantSection.show()
        }
        Tools.history.show(currentTool().key)
        Tools.used(this, currentTool().key)
        if (::sidebar.isInitialized) sidebar.syncScreen()
        com.whatcode.plugins.PluginScreenLayer.refresh()
    }

    private fun currentTool(): Tool = when {
        agentShowing -> Tool.AGENT
        assistantShowing -> Tool.ASSISTANT
        terminalShowing -> Tool.TERMINAL
        termuxShowing -> Tool.TERMUX
        explorerShowing -> Tool.EXPLORER
        else -> Tool.EDITOR
    }

    private fun showKey(key: String) {
        val tool = Tool.values().firstOrNull { it.key == key }
        if (tool != null) showScreen(tool) else Tools.go(this, key)
    }

    private fun showScreen(tool: Tool) {
        when (tool) {
            Tool.EDITOR -> showEditorScreen()
            Tool.EXPLORER -> showExplorerScreen()
            Tool.TERMINAL -> openTerminalScreen()
            Tool.TERMUX -> openTermuxFilesScreen()
            Tool.AGENT -> openAgentScreen()
            Tool.ASSISTANT -> openAssistantSection()
            Tool.API, Tool.SQL, Tool.PLUGINS, Tool.GIT, Tool.CI, Tool.REMOTE, Tool.DATABASE -> {
                if (::workspace.isInitialized) Tools.keepFolder(this, workspace.localPath)
                Tools.go(this, tool)
            }
        }
    }

    /** Leaves a screen that can no longer show: for the explorer or the editor, which need no setting up. */
    private fun goHome() {
        val start = Tools.choices.startScreen(null)
        showScreen(
            listOf(start, Tool.EXPLORER, Tool.EDITOR)
                .firstOrNull { (it == Tool.EXPLORER || it == Tool.EDITOR) && Tools.on(it) } ?: start,
        )
    }

    private fun openPhoneFolder(path: String) {
        showExplorerScreen()
        explorer.openPathFromSidebar(path)
    }

    private fun openServerFiles(id: String) {
        startActivity(Intent(this, RemoteFilesActivity::class.java).putExtra(RemoteFilesActivity.EXTRA_SERVER, id))
    }

    private fun showExplorerScreen() {
        if (!Tools.on(Tool.EXPLORER)) return Tools.ask(this, Tool.EXPLORER, ::showExplorerScreen)
        if (explorerShowing) return
        setScreen(true)
        explorer.refresh()
    }

    private fun showEditorScreen() {
        // A file opened while the editor is removed waits behind the question.
        if (!Tools.on(Tool.EDITOR)) return Tools.offer(this, Tool.EDITOR, ::showEditorScreen) { goHome() }
        if (!explorerShowing && !terminalShowing && !termuxShowing && !agentShowing && !assistantShowing) return
        setScreen(false)
    }

    /** Which of this activity's screens shows, as plugins name it. */
    fun screenName(): String = when {
        agentShowing -> "agent"
        assistantShowing -> "assistant"
        terminalShowing -> "terminal"
        termuxShowing -> "termux"
        explorerShowing -> "explorer"
        else -> "editor"
    }

    private fun openAssistantSection() {
        if (assistantShowing) return
        if (!Tools.on(Tool.ASSISTANT)) return Tools.ask(this, Tool.ASSISTANT, ::openAssistantSection)
        assistantFromExplorer = explorerShowing
        setScreen(explorerOn = false, assistantOn = true)
    }

    /** Makes [path] the agent's folder, leaving the editor's as it is. */
    private fun openAgentFolder(path: String) {
        ToolFolders.keep(this, ToolFolders.AGENT, path)
        AgentRun.open(applicationContext)
        if (agentShowing) agentScreen.show() else openAgentScreen()
    }

    private fun openAgentScreen() {
        if (agentShowing) return
        if (!Tools.on(Tool.AGENT)) return Tools.ask(this, Tool.AGENT, ::openAgentScreen)
        agentFromExplorer = explorerShowing
        setScreen(explorerOn = false, agentOn = true)
    }

    // ---------------------------------------------------------------- terminal

    private fun buildTerminal(editorRoot: LinearLayout) {
        terminalPane = TerminalPane(
            this, palette, onNewTab = { newTerminalTab() }, onOpenLink = { confirmOpenUrl(it) },
            onOpenLocal = { WebViewActivity.openUrl(this, it) },
        )
        TerminalHub.ui = terminalPane

        terminalScreen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorBg)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(colorBar)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        bar.addView(
            Icons.button(this, Icon.MENU, getString(R.string.main_sidebar), colorText) { sidebar.toggle() },
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        bar.addView(TextView(this).apply {
            text = getString(R.string.main_terminal)
            setTextColor(colorAccent)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(6), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(commandButton(), LinearLayout.LayoutParams(dp(48), dp(48)))
        bar.addView(SingleToolMenu(this, colorText), LinearLayout.LayoutParams(dp(40), dp(48)))
        terminalScreen.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        terminalHolder = FrameLayout(this)
        terminalScreen.addView(terminalHolder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        quickPanel = QuickPanel(this, palette, editorRoot)
        quickPanel.onResized = { TerminalHub.settings.panelLastHeight = it }
        editorRoot.addView(quickPanel.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
        terminalPane.terminal.setOnFocusChangeListener { _, _ -> applyKeyBarVisibility() }
        panelButton.visibility = if (terminalTool()) View.VISIBLE else View.GONE
    }

    /** Moves the one terminal to the screen that shows it, so the screen and the panel are always in step. */
    private fun placeTerminal() {
        val target = when {
            terminalShowing -> terminalHolder
            quickPanel.isOpen -> quickPanel.holder
            else -> return
        }
        val view = terminalPane.view
        if (view.parent === target) return
        (view.parent as? ViewGroup)?.removeView(view)
        target.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        terminalPane.tabsChanged()
    }

    /** The folder a new tab starts in, from the screen the person came from. */
    private fun terminalFolder(): String {
        val fromExplorer = explorerShowing || (terminalShowing && terminalFromExplorer)
        val open = fileUri
        val current = when {
            fromExplorer -> explorer.path
            open?.scheme == "file" -> open.path?.let { File(it).parent }
            open != null && open.authority == "com.android.externalstorage.documents" ->
                runCatching { TerminalFolders.fromDocumentId(DocumentsContract.getDocumentId(open)) }.getOrNull()
                    ?.let { File(it).parent }
            else -> null
        }
        val project = workspace.localPath
        return TerminalFolders.pick(TerminalHub.settings.newTab, current, project)
    }

    private fun newTerminalTab() {
        val folder = terminalFolder()
        terminalSetup.run {
            TerminalHub.newTab(folder)
            terminalPane.terminal.showKeyboard()
        }
    }

    /** The terminal is switched on and its tool is kept. */
    private fun terminalTool() = TerminalHub.settings.enabled && Tools.on(Tool.TERMINAL)

    /** A new tab in the current folder, shown under the editor (or on the terminal's screen when that shows). */
    private fun newTerminalTabShown() {
        if (!terminalTool()) return
        val folder = terminalFolder()
        // With no tab yet, opening the terminal makes the first one in this folder.
        val hadTabs = TerminalHub.sessions.isNotEmpty()
        openTerminal {
            if (!terminalShowing && !quickPanel.isOpen) showQuickPanel()
            if (hadTabs) TerminalHub.newTab(folder)
            terminalPane.tabsChanged()
            terminalPane.terminal.showKeyboard()
        }
    }

    /** Runs what is left of the setup, makes sure there is a tab, then [show]s the terminal. */
    private fun openTerminal(show: () -> Unit) {
        val folder = terminalFolder()
        if (TerminalHub.sessions.isNotEmpty()) {
            show()
            TerminalHub.ensureServer { failed -> if (failed != null && !isFinishing) terminalSetup.showHelp(failed) }
            return
        }
        terminalSetup.run {
            show()
            if (TerminalHub.sessions.isEmpty()) TerminalHub.newTab(folder)
        }
    }

    private fun openTerminalScreen() {
        if (terminalShowing) return
        if (!Tools.on(Tool.TERMINAL)) return Tools.ask(this, Tool.TERMINAL, ::openTerminalScreen)
        openTerminal {
            if (!terminalShowing) terminalFromExplorer = explorerShowing || (termuxShowing && termuxFromExplorer)
            setScreen(explorerOn = false, terminalOn = true)
            terminalPane.terminal.requestFocus()
        }
    }

    /** Shows the Termux files, after the Termux setup and the server are in order, as for the terminal. */
    private fun openTermuxFilesScreen() {
        if (termuxShowing || !TerminalHub.settings.enabled) return
        terminalSetup.run {
            if (!termuxShowing && !agentShowing && !assistantShowing) termuxFromExplorer = explorerShowing || (terminalShowing && terminalFromExplorer)
            setScreen(explorerOn = false, terminalOn = false, termuxOn = true)
        }
    }

    /** What the side bar's Terminal and Termux files panels ask of this screen. */
    private val sidePanelHost = object : com.whatcode.explorer.SidePanelHost {
        override fun showTerminalTab(index: Int) {
            TerminalHub.select(index)
            openTerminalScreen()
        }

        override fun newTerminalTab() = this@MainActivity.newTerminalTabShown()

        override fun typeInTerminal(command: String) {
            openTerminal {
                val tab = TerminalHub.current ?: TerminalHub.newTab(terminalFolder())
                tab.sendWhenConnected("$command\r".toByteArray())
                openTerminalScreen()
            }
        }

        override fun checkTerminalSetup() = terminalSetup.run { openTerminalScreen() }

        override fun openTermuxApp() = terminalSetup.openTermux()

        override fun termuxFolder(): String = termuxFiles.folder

        override fun termuxPins(): List<String> = termuxFiles.pins

        override fun setTermuxPin(path: String, pinned: Boolean) = termuxFiles.setPin(path, pinned)

        override fun termuxRecent(): List<String> = termuxFiles.recent

        override fun openTermuxFolder(path: String) = termuxFiles.goTo(path)

        override fun openTermuxRecent(path: String) = termuxFiles.openRecent(path)
    }

    /** What the Termux files screen asks of this screen. */
    private val termuxHost = object : TermuxFilesScreen.Host {
        override fun openMenu() = sidebar.toggle()

        override fun openText(name: String, content: String) {
            openReadOnlyTab(name, content)
            showEditorScreen()
        }

        override fun openFile(path: String, text: String, spec: TextEncoding.Spec, modified: Long) {
            openTermuxFile(path, text, spec, modified)
            showEditorScreen()
        }

        override fun openFolderInEditor(path: String) = this@MainActivity.openFolderInEditor(FolderSource.Termux(path))

        override fun terminalOn(): Boolean = terminalTool()

        override fun openTerminalHere(path: String) {
            terminalSetup.run {
                TerminalHub.newTab(path)
                openTerminalScreen()
            }
        }

        override fun reconnectServer(then: () -> Unit) = terminalSetup.run(then)

        override fun openPhoneFolder(path: String) = this@MainActivity.openPhoneFolder(path)

        override fun openServer(id: String) = openServerFiles(id)

        override fun updateServer(then: () -> Unit) {
            TerminalHub.ensureServer(restart = true) { failed ->
                if (isFinishing || isDestroyed) return@ensureServer
                if (failed != null) terminalSetup.showHelp(failed) else then()
            }
        }
    }

    private fun toggleQuickPanel() {
        if (!terminalTool() || explorerShowing || terminalShowing || termuxShowing || agentShowing || assistantShowing) return
        if (quickPanel.isOpen) {
            hideQuickPanel()
            TerminalHub.settings.panelLastOpen = false
        } else {
            openTerminal {
                showQuickPanel()
                terminalPane.terminal.showKeyboard()
            }
        }
    }

    private fun showQuickPanel(animate: Boolean = true) {
        quickPanel.open(TerminalHub.settings.openingPanelHeight, animate)
        TerminalHub.settings.panelLastOpen = true
        placeTerminal()
    }

    private fun hideQuickPanel() {
        val hadFocus = terminalPane.terminal.hasFocus()
        quickPanel.close()
        if (hadFocus) editor.requestFocus()
        applyKeyBarVisibility()
    }

    /** Opens the panel as it was left, when that is wanted and there is something to show. Never starts the setup. */
    private fun restoreQuickPanel() {
        val s = TerminalHub.settings
        if (!terminalTool() || !s.panelReopen || !s.panelLastOpen || TerminalHub.sessions.isEmpty()) return
        showQuickPanel(animate = false)
        TerminalHub.resume()
    }

    /** Back on this screen: settings may have changed, and Termux may have been installed. */
    private fun resumeTerminal() {
        TerminalHub.ui = terminalPane
        com.whatcode.background.BackgroundKeeper.watch(this)
        val on = terminalTool()
        panelButton.visibility = if (on) View.VISIBLE else View.GONE
        if (!on) {
            hideQuickPanel()
            if (terminalShowing) goHome()
        }
        // Termux's files use the terminal's server, not the Terminal tool.
        if (!TerminalHub.settings.enabled && termuxShowing) goHome()
        if (on && quickPanel.isOpen) {
            quickPanel.setPercent(TerminalHub.settings.openingPanelHeight)
        }
        terminalPane.apply()
        terminalSetup.onResume()
        if (on && TerminalHub.sessions.isNotEmpty() && (terminalShowing || quickPanel.isOpen)) {
            TerminalHub.resume()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        terminalSetup.onPermissionResult(requestCode)
        dictation.onPermissionResult(requestCode, grantResults)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (CommandPalette.isShortcut(event) && editorSettings.hardwareShortcuts) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) commandPalette.open()
            return true
        }
        if (hardwareKeys.dispatch(event)) return true
        // Ctrl+` shows or hides the terminal under the editor.
        if (event.keyCode == KeyEvent.KEYCODE_GRAVE && event.isCtrlPressed && !explorerShowing && !terminalShowing && !termuxShowing && !agentShowing && !assistantShowing &&
            !sidebar.isOpen && TerminalHub.settings.enabled
        ) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) toggleQuickPanel()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** Selects [length] characters at [col] (from 0) on [line] (from 1) and scrolls them into view. */
    private fun selectRange(line: Int, col: Int, length: Int) {
        val s = editor.text.toString()
        var offset = 0
        var l = 1
        while (l < line) {
            val nl = s.indexOf('\n', offset)
            if (nl < 0) break
            offset = nl + 1
            l++
        }
        val start = (offset + col).coerceIn(0, s.length)
        val end = (start + length).coerceIn(start, s.length)
        editor.post {
            editor.requestFocus()
            editor.reveal(start, end)
            editor.setSelection(start, end)
        }
    }

    /** What the ⋮ menu offers right now. The command palette lists the same, so an entry added here is in both. */
    private fun menuCommands(): List<Command> = buildList {
        fun item(id: String, title: String, shortcut: String? = null, onFile: Boolean = true, run: () -> Unit) =
            add(Command("menu.$id", title, shortcut, onFile, run = run))
        item("new", getString(R.string.main_menu_new)) { newFile() }
        item("quickjump", getString(R.string.main_menu_quick_jump)) { quickJump() }
        if (Tools.on(Tool.API) && http.applies()) item("httpsend", getString(R.string.main_menu_http_send)) { http.sendAtCursor() }
        item("open", getString(R.string.common_open)) { openPicker() }
        item("recent", getString(R.string.main_menu_recent)) { showRecentFiles() }
        item("folder", getString(R.string.main_menu_open_folder), onFile = false) { workspace.pickFolder() }
        item("files", getString(R.string.main_menu_files), onFile = false) { workspace.showFiles() }
        item("findfile", getString(R.string.main_menu_find_file), onFile = false) { workspace.showFind() }
        item("save", getString(R.string.common_save), "Ctrl+S") { save() }
        item("saveas", getString(R.string.main_menu_save_as)) { saveAs() }
        item("close", getString(R.string.main_menu_close_file), "Ctrl+W") { closeTabs(listOf(tabs[activeTab])) }
        if (Tools.on(Tool.TERMINAL)) {
            item("run", getString(R.string.main_run)) { runner.run() }
            item("runchange", getString(R.string.main_menu_run_change)) { runner.run(change = true) }
        }
        if (PreviewLogic.isPreviewable(fileName)) item("preview", getString(R.string.main_menu_preview), "Ctrl+Shift+Y") { previewFile() }
        if (fileUri != null) item("diffsaved", getString(R.string.main_menu_compare_saved)) { compareWithSaved() }
        if (Tools.on(Tool.GIT) && TerminalHub.settings.enabled && pathOf(fileUri) != null) item("diffhead", getString(R.string.main_menu_compare_head)) { gitMarks.compareWithHead() }
        if (editor.changeMarks.isNotEmpty()) {
            item("change", getString(R.string.main_menu_show_change)) {
                val at = editor.selectionStart.coerceIn(0, editor.text.length)
                if (!gitMarks.peek(editor.text.subSequence(0, at).count { it == '\n' })) toast(getString(R.string.main_line_unchanged))
            }
        }
        // What the language server of this file offers: go to definition, information, format, rename, problems.
        for (entry in lsp?.menuEntries().orEmpty()) item("lsp.${entry.title}", entry.title) { entry.run() }
        if (Tools.on(Tool.TERMINAL)) for (entry in debug.entries()) item(entry.id, entry.title) { entry.run() }
        item("readonly", getString(if (readOnly) R.string.main_menu_read_only_off else R.string.main_menu_read_only)) { toggleReadOnly() }
        if (editorSettings.splitView && tabs.size > 1 && WindowSize.canSplit(resources.configuration.screenWidthDp)) {
            item("split", getString(if (splitTabIndex >= 0) R.string.main_close_split_view else R.string.main_split_view)) {
                if (splitTabIndex >= 0) closeSplitView() else openSplitView(if (activeTab == 0) 1 else 0)
            }
        }
        item("viewer", getString(R.string.main_menu_large_viewer)) { openActiveInViewer() }
        item("keys", getString(R.string.main_menu_edit_keys)) { keyBar.showEditor() }
        item("settings", getString(if (updates.needsAttention()) R.string.main_settings_dot else R.string.main_settings), onFile = false) {
            startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
        }
    }

    private fun showMenu() {
        val popup = AppTheme.popup(this, menuButton, Gravity.END)
        val items = menuCommands()
        items.forEachIndexed { i, command ->
            popup.menu.add(MenuGroups.of(command.id), i, i, command.title)
            command.labelled(HardwareShortcuts::labelFor).shortcut?.let { popup.setShortcut(i, it) }
        }
        popup.groupDividers = true
        popup.setOnMenuItemClickListener { item ->
            items.getOrNull(item.itemId)?.let { commands.guarded(it).run() }
            true
        }
        popup.show()
    }

    /** Fills the command palette. A new area of the app registers its actions here. */
    private fun registerCommands() {
        commands.before = ::runGuarded
        commands.register("menu") { menuCommands() }
        commands.register("editor") { keyBar.commands() }
        commands.register("search") { sidebar.searchCommands() }
        commands.register("tasks") { tasks.commands() }
        commands.register("assistant") { assistant.commands() }
        commands.register("dictation") { dictation.commands() }
        commands.register("tabs") {
            buildList {
                if (tabs.size > 1) {
                    add(Command("tabs.closeothers", getString(R.string.main_cmd_close_others), needsEditor = true, category = getString(R.string.main_category_tabs)) { closeTabs(PinnedTabs.closable(tabs, { it.pinned }, keep = tabs[activeTab])) })
                }
                add(Command("tabs.closeall", getString(R.string.main_cmd_close_all), needsEditor = true, category = getString(R.string.main_category_tabs)) { closeTabs(PinnedTabs.closable(tabs, { it.pinned })) })
            }
        }
        commands.register("assistantcircle") {
            val settings = com.whatcode.assistant.assistantSettings(this)
            if (!settings.enabled) emptyList() else {
                val hidden = settings.orbHidden
                listOf(Command("assistant.circle", getString(if (hidden) R.string.asst_orb_show else R.string.asst_orb_hide), category = getString(R.string.asst_orb_category)) { com.whatcode.assistant.Assistant.hideOrb(!hidden) })
            }
        }
        commands.register("remote") { remoteCommands() }
        commands.register("app", AppCommands(this, sidebarHost, { sidebar.open(it) }, ::toggleQuickPanel, { sidebar.toggle() }) { workspace.localPath }::commands)
    }

    /** Draws what running plugins show and what the installed ones add, and passes taps back to them. */
    private val pluginShell by lazy {
        status.onPluginTap = { spot -> plugins.action(spot.plugin, "status", spot.item, spot.action, null, emptyMap()) }
        keyBar.onPluginKey = { s -> plugins.action(s.plugin.id, "key", s.item.id, s.item.action, null, emptyMap()) }
        PluginShell(
            plugins,
            draw = { surfaces ->
                status.pluginItems = surfaces.statusItems()
                keyBar.setPluginKeys(surfaces.keys())
                sidebar.setPluginPanels(surfaces.panels()) { s, action, item, values ->
                    plugins.action(s.plugin.id, "panel", s.item.id, action, item, values)
                }
            },
            contributed = {
                val now = editor.snippetSource
                editor.snippetSource = SnippetSource(now.builtIn, now.user, PluginContributions.current.snippets)
                lsp?.refresh(force = true)
                registerPluginCommands()
            },
            marked = ::pluginMarksShown,
        )
    }

    /** The language servers already asked about, so a question turned down is not asked again while the screen lives. */
    private val serversAsked = HashSet<String>()

    /** Asks about a plugin's language server the first time a file it is for is shown. */
    private fun askForPluginServers(language: String) {
        for (s in PluginContributions.current.pendingServersFor(language)) {
            if (serversAsked.add(s.key)) PluginApprovals.ask(this, pluginBridge, s.plugin, ContributesFile.SERVERS) {}
        }
    }

    /** One source of commands for each installed plugin; see [com.whatcode.plugins.runtime.PluginRunner.commands]. */
    private fun registerPluginCommands() {
        commands.unregister("plugin:")
        for (id in plugins.installedIds()) {
            commands.register("plugin:$id") {
                val own = plugins.commands(id).map { c ->
                    Command("plugin.$id.${c.command}", "${c.pluginName}: ${c.title}", needsEditor = true, category = getString(R.string.main_category_plugin)) { plugins.run(id, c.command) }
                }
                // Named "settings." so that, like the app's own settings, no plugin can step in front of it.
                val page = plugins.settingsPage(id)?.let { name ->
                    Command("settings.plugin.$id", getString(R.string.main_plugin_settings, name)) { startActivity(PluginSettingsActivity.intentFor(this, id)) }
                }
                own + listOfNotNull(page)
            }
        }
    }

    /** The open folder as plugins with fs permissions reach it: only one whose files are on this phone. */
    private fun pluginFolder(): String? {
        if (!::workspace.isInitialized) return null
        val source = workspace.folderSource
        return if (source == null || source is FolderSource.Phone) workspace.localPath else null
    }

    /** The file in the editor, as a plugin with editor.read is given it. */
    private fun pluginActiveFile(): ActiveFile? {
        if (!::editor.isInitialized) return null
        val t = tabs.getOrNull(activeTab) ?: return null
        val length = editor.text.length
        val text = if (length > ActiveFile.MAX_CHARS) null else editor.text.toString()
        return ActiveFile(fileName, pathOf(fileUri) ?: termuxOf(t)?.path, lang.name, text, modified, length, t.docId, t.version)
    }

    // ------------------------------------------------------------------ what plugins see and change

    /** The showing tab, when what happens to it may be told to plugins (not while a file is being put in the editor). */
    private fun pluginTab(): Tab? = if (!pluginsUp || loading) null else tabs.getOrNull(activeTab)

    private fun pluginFile(t: Tab): PluginFile {
        val name = nameOf(t)
        return PluginFile(
            t.docId, name, pathOf(uriOf(t)) ?: termuxOf(t)?.path, Highlighter.languageFor(name).name, isModified(t),
            if (isActive(t)) readOnly else t.readOnly,
        )
    }

    private fun pluginFilesChanged() {
        if (!pluginsUp) return
        val active = tabs.getOrNull(activeTab) ?: return
        PluginHub.watch.sync(tabs.map { pluginFile(it) }, active.docId)
        plugins.decorations.retain(tabs.mapTo(HashSet()) { it.docId })
        pluginMarksShown()
    }

    private fun pluginMarksShown() {
        if (!pluginsUp || !::editor.isInitialized) return
        val t = tabs.getOrNull(activeTab) ?: return
        editor.pluginMarks.set(plugins.decorations.of(t.docId))
    }

    private val pluginWords by lazy {
        PluginWordsUi({ plugins }, editor, handler, { pluginTab()?.let { pluginFile(it) } }, { pluginTab()?.version ?: -1L })
    }

    /** What `whatcode.editor.open`, `goToLine` and `save` do here. */
    private val pluginNavigate = object : NavigateSurface {
        override fun open(file: File, line: Int, column: Int): Boolean {
            if (busy != null) return false
            val then = {
                showEditorScreen()
                editor.post { editor.jumpTo(NavigateCalls.offsetOf(editor.text, line, column)) }
                Unit
            }
            val open = tabs.indices.firstOrNull { i -> pathOf(uriOf(tabs[i]))?.let { File(it).canonicalPath } == file.path }
            if (open != null) {
                switchTo(open)
                then()
                return true
            }
            // Without tabs the file would take the place of this one: a plugin does not get to ask for it to be discarded.
            if (!editorSettings.openInTabs && modified) return false
            openUri(workspaceUri(file.path) ?: Uri.fromFile(file), then)
            return true
        }

        override fun goTo(line: Int, column: Int): Boolean {
            if (tabs.getOrNull(activeTab) == null) return false
            editor.jumpTo(NavigateCalls.offsetOf(editor.text, line, column))
            return true
        }

        override fun save(): String? {
            if (tabs.getOrNull(activeTab) == null) return getString(R.string.main_nav_no_file)
            if (readOnly) return getString(R.string.main_nav_read_only)
            if (fileUri == null && termuxRef == null) return getString(R.string.main_nav_unnamed)
            if (busy != null) return getString(R.string.main_nav_busy)
            this@MainActivity.save()
            return null
        }
    }

    private fun pluginTextChanged(s: CharSequence, start: Int, removed: Int, added: Int) {
        if (loading) return
        val t = tabs.getOrNull(activeTab) ?: return
        t.version++
        if (pluginsUp) {
            plugins.decorations.edited(t.docId, start, removed, added)
            PluginHub.watch.changed(t.docId, start, removed, s.subSequence(start, start + added), t.version, pluginEditing)
        }
    }

    /** The whole text of [t] was replaced without being typed: read again, or changed while it was not showing. */
    private fun pluginReloaded(t: Tab) {
        t.version++
        if (pluginsUp) {
            plugins.decorations.clearFile(t.docId)
            PluginHub.watch.reloaded(t.docId, t.version)
        }
    }

    private fun pluginSaved(t: Tab) {
        if (!pluginsUp) return
        pluginFilesChanged()
        PluginHub.watch.saved(t.docId)
        // A file in the folder of a plugin that is loaded from a folder (developer mode): read the folder again.
        pluginFile(t).path?.let { PluginDevHost.saved(this, plugins, it) }
    }

    private fun pluginCursorMoved() {
        val t = pluginTab() ?: return
        if (!plugins.listens) return
        PluginHub.watch.selection(t.docId, editor.selectionStart, editor.selectionEnd, status::positionOf)
    }

    private fun pluginScrolled() {
        val t = pluginTab() ?: return
        if (!plugins.listens) return
        val layout = editor.layout ?: return
        val first = layout.getLineForVertical(editor.scrollY)
        val last = layout.getLineForVertical(editor.scrollY + editor.height)
        PluginHub.watch.scrolled(t.docId, status.positionOf(layout.getLineStart(first)).first, status.positionOf(layout.getLineStart(last)).first)
    }

    private fun pluginFoldsChanged() {
        val t = pluginTab() ?: return
        val folded = editor.foldCount
        PluginHub.watch.marks(EditorEvent.FOLDS, t.docId, if (folded == 0) emptyList() else listOf(folded), mapOf("folded" to folded))
    }

    private fun pluginBookmarksChanged() {
        val t = pluginTab() ?: return
        val lines = editor.bookmarkOffsets().map { status.positionOf(it).first }
        PluginHub.watch.marks(EditorEvent.BOOKMARKS, t.docId, lines, mapOf("lines" to lines))
    }

    private fun pluginBreakpointsChanged() {
        val t = pluginTab() ?: return
        val lines = editor.breakpoints.lines.toList()
        PluginHub.watch.marks(EditorEvent.BREAKPOINTS, t.docId, lines, mapOf("lines" to lines))
    }

    private fun pluginTabWith(id: Long): Tab? = tabs.firstOrNull { it.docId == id }

    /** The open files as `whatcode.editor` reaches them. */
    private val pluginSurface = object : EditorSurface {
        override fun files(): List<PluginFile> = tabs.map { pluginFile(it) }

        override fun activeId(): Long = tabs.getOrNull(activeTab)?.docId ?: -1L

        override fun text(id: Long): CharSequence? = pluginTabWith(id)?.let { if (isActive(it)) editor.text else it.text }

        override fun selection(id: Long): Pair<Int, Int>? = pluginTabWith(id)?.let {
            if (isActive(it)) editor.selectionStart to editor.selectionEnd else it.selStart to it.selEnd
        }

        override fun version(id: Long): Long = pluginTabWith(id)?.version ?: -1L

        override fun edit(id: Long, spans: List<TextSpan>, anchor: Int, head: Int, plugin: String): Boolean {
            val t = pluginTabWith(id) ?: return false
            if (isActive(t)) {
                if (editor.readOnly) return false
                pluginEditing = plugin
                try {
                    editor.applyJoined(spans.map { Triple(it.start, it.end, it.text) }, anchor, head)
                } finally {
                    pluginEditing = null
                }
            } else {
                if (t.readOnly) return false
                pluginEditBackground(t, spans, anchor, head, plugin)
            }
            return true
        }

        override fun select(id: Long, anchor: Int, head: Int): Boolean {
            val t = pluginTabWith(id) ?: return false
            if (isActive(t)) {
                editor.reveal(minOf(anchor, head), maxOf(anchor, head))
                editor.setSelection(anchor, head)
            } else {
                t.selStart = anchor
                t.selEnd = head
            }
            return true
        }
    }

    /** Lets the plugins that step into edits see a paste, a cut, a Replace all or a text tool before it is made. */
    private val pluginEditGate = object : CodeEditText.EditGate {
        override fun wanted() = pluginsUp && !loading && plugins.hooked(Hook.EDIT)

        override fun ask(kind: String, spans: List<Triple<Int, Int, String>>?, original: () -> Unit) {
            val t = tabs.getOrNull(activeTab) ?: return original()
            val version = t.version
            val start = editor.selectionStart
            val end = editor.selectionEnd
            val subject = HookSubject.Edit(t.docId, kind, spans?.map { TextSpan(it.first, it.second, it.third) })
            plugins.intercept(subject, pluginSurface) { outcome ->
                if (isFinishing || isDestroyed) return@intercept
                val other = outcome.spans
                when {
                    outcome.cancelledBy != null -> pluginStopped(outcome, getString(R.string.main_nothing_changed))
                    tabs.getOrNull(activeTab) !== t || t.version != version || editor.selectionStart != start || editor.selectionEnd != end ->
                        toast(getString(R.string.main_edit_moved_plugin))
                    other != null -> editor.applyJoined(other.map { Triple(it.start, it.end, it.text) }, EditorCalls.map(other.last().end, other))
                    else -> original()
                }
            }
        }
    }

    /** Runs a command, unless a plugin that steps into commands stops it or names another one for it. */
    private fun runGuarded(command: Command, run: () -> Unit) {
        if (!pluginsUp || !plugins.hooked(Hook.COMMAND)) return run()
        plugins.intercept(HookSubject.Run(command.id, command.title), pluginSurface) { outcome ->
            if (isFinishing || isDestroyed) return@intercept
            try {
                val other = outcome.command
                when {
                    outcome.cancelledBy != null -> pluginStopped(outcome, getString(R.string.main_command_did_not_run, command.title))
                    other == null || other == command.id -> run()
                    else -> {
                        // Run as it is, so that a command put in another's place is not asked about again.
                        var chosen: Command? = null
                        val asking = commands.before
                        commands.before = { _, direct -> direct() }
                        try {
                            chosen = commands.commands().firstOrNull { it.id == other }
                            chosen?.run?.invoke()
                        } finally {
                            commands.before = asking
                        }
                        if (chosen == null) toast(getString(R.string.main_plugin_unknown_command, other))
                    }
                }
            } catch (e: Exception) {
                ErrorLog.log(this, "Running the command ${command.id}", e)
                toast(getString(R.string.main_action_failed))
            }
        }
    }

    /** A plugin's edit of a file that is not showing: one undo step there too, with bookmarks and folds moving along. */
    private fun pluginEditBackground(t: Tab, spans: List<TextSpan>, anchor: Int, head: Int, plugin: String) {
        val edited = BackgroundEdit.apply(t.text, t.history, spans)
        t.text = edited.text
        t.history = edited.history
        t.navigation?.let { nav -> for (s in spans.asReversed()) nav.edited(s.start, s.end - s.start, s.text.length) }
        t.selStart = anchor.coerceIn(0, t.text.length)
        t.selEnd = head.coerceIn(0, t.text.length)
        t.modified = true
        refreshTabs()
        // From the end back, as they were made, so that the places in each change hold.
        for (s in spans.asReversed()) {
            t.version++
            plugins.decorations.edited(t.docId, s.start, s.end - s.start, s.text.length)
            PluginHub.watch.changed(t.docId, s.start, s.end - s.start, s.text, t.version, plugin)
        }
    }

    /** Starts the plugins that wait for a file like the one on screen. */
    private fun pluginFileShown() {
        val t = tabs.getOrNull(activeTab) ?: return
        val path = pathOf(fileUri) ?: termuxOf(t)?.path
        // The empty tab the app starts with is not a file that was opened.
        if (path == null && fileUri == null && !modified) return
        plugins.fileShown(path ?: fileName, lang.name)
        askForPluginServers(lang.name)
    }

    /** The commands for the server whose folder is open: a terminal there, when it speaks SSH. */
    private fun remoteCommands(): List<Command> {
        val source = workspace.folderSource as? FolderSource.Remote ?: return emptyList()
        val c = remoteStore(this).connection(source.connectionId)?.takeIf { it.protocol.usesSsh } ?: return emptyList()
        return listOf(Command("remote.terminal", getString(R.string.main_remote_terminal, c.name)) { openSshShell(c.id, source.path) })
    }

    private fun refreshTitle() {
        refreshTabs()
    }

    private fun refreshStatus() = status.refresh()

    private fun refreshAll() {
        refreshTitle()
        refreshStatus()
        handler.removeCallbacks(highlightTask)
        handler.postDelayed(highlightTask, 50)
        if (::editor.isInitialized) debug.fileShown()
        // The file on screen, or what is saved of it, is different: read what git has of it again.
        if (::editor.isInitialized) gitMarks.refresh()
        // The language server of the file on screen, and the files it has open.
        lsp?.refresh()
        if (::editor.isInitialized) guard("plugins") { pluginFileShown() }
    }

    private fun toast(msg: String) = Toast.makeText(this, this.ui(msg), Toast.LENGTH_SHORT).show()

    // --------------------------------------------------------------------- tabs

    private fun isActive(t: Tab): Boolean = tabs.getOrNull(activeTab) === t
    private fun isModified(t: Tab): Boolean = if (isActive(t)) modified else t.modified
    private fun nameOf(t: Tab): String = if (isActive(t)) fileName else t.name
    private fun uriOf(t: Tab): Uri? = if (isActive(t)) fileUri else t.uri
    private fun termuxOf(t: Tab): TermuxDocument.Ref? = if (uriOf(t) != null) null else if (isActive(t)) termuxRef else t.termux

    /** Draws the tab bar again from the open files; see [TabStrip]. */
    private fun refreshTabs() {
        if (!::tabStrip.isInitialized) return
        tabStrip.render(tabs.map { TabStrip.Label(nameOf(it), isModified(it), it.pinned) }, activeTab)
        // The tab already carries the unsaved dot, so the title has it only while the tab bar is hidden.
        val dot = modified && tabStrip.view.visibility != View.VISIBLE
        titleView.text = (if (dot) "\u25CF " else "") + fileName
        guard("plugins") { pluginFilesChanged() }
        if (::editor.isInitialized) http.schedule()
    }

    private fun quickJump() = QuickJumpPopup.show(
        this, status.view, editor, lang,
        tabs.map { (if (isModified(it)) "\u25CF " else "") + nameOf(it) }, activeTab,
    ) { switchTo(it) }

    private fun tabMenu(t: Tab, anchor: View) {
        val popup = AppTheme.popup(this, anchor)
        if (t.pinned || uriOf(t) != null || termuxOf(t) != null) {
            popup.menu.add(0, 5, 0, getString(if (t.pinned) R.string.main_tab_unpin else R.string.main_tab_pin))
        }
        popup.menu.add(0, 1, 0, getString(R.string.common_close))
        if (tabs.size > 1) popup.menu.add(0, 2, 1, getString(R.string.main_tab_close_others))
        popup.menu.add(0, 3, 2, getString(R.string.main_tab_close_all))
        val idx = tabs.indexOf(t)
        if (editorSettings.splitView && tabs.size > 1 && WindowSize.canSplit(resources.configuration.screenWidthDp) && idx >= 0 && !isActive(t)) {
            popup.menu.add(0, 4, 3, getString(R.string.main_tab_open_split))
        }
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> closeTabs(listOf(t))
                2 -> closeTabs(PinnedTabs.closable(tabs, { it.pinned }, keep = t))
                3 -> closeTabs(PinnedTabs.closable(tabs, { it.pinned }))
                5 -> togglePin(t)
                4 -> openSplitView(idx)
            }
            true
        }
        popup.show()
    }

    private fun togglePin(t: Tab) {
        t.pinned = !t.pinned
        orderPinned()
        guard("session") { saveSession() }
    }

    /** Moves pinned tabs to the front. The showing tab stays the showing one. */
    private fun orderPinned() {
        val current = tabs.getOrNull(activeTab) ?: return
        val ordered = PinnedTabs.ordered(tabs.toList()) { it.pinned }
        tabs.clear()
        tabs.addAll(ordered)
        activeTab = tabs.indexOf(current)
        refreshTabs()
    }

    /** Puts the showing file's state into its tab, so another tab can take the editor. */
    private fun storeActive() {
        val t = tabs.getOrNull(activeTab) ?: return
        t.uri = fileUri
        t.name = fileName
        t.modified = modified
        t.readOnly = readOnly
        t.encoding = activeEncoding
        t.diskModified = diskModified
        t.diskSize = diskSize
        t.termux = termuxRef
        t.text = editor.text.toString()
        t.selStart = editor.selectionStart
        t.selEnd = editor.selectionEnd
        t.scrollY = editor.scrollY
        t.history = editor.saveHistory()
        t.navigation = editor.saveNavigation()
    }

    /** Shows tab [i] in the editor. The tab that was showing must have been put away with [storeActive] first. */
    private fun showTab(i: Int) {
        handler.removeCallbacks(autosaveTask)
        activeTab = i
        val t = tabs[i]
        loading = true
        try {
            editor.setTextNoHistory(t.text)
            editor.loadHistory(t.history)
            editor.loadNavigation(t.navigation)
        } finally {
            // Left set, it would stop every later edit from counting as a change (and from being autosaved).
            loading = false
        }
        fileUri = t.uri
        fileName = t.name
        modified = t.modified
        readOnly = t.readOnly
        activeEncoding = t.encoding
        diskModified = t.diskModified
        diskSize = t.diskSize
        termuxRef = t.termux
        editor.readOnly = readOnly
        status.readOnly = readOnly
        status.encodingLabel = activeEncoding.shortLabel
        val selStart = t.selStart
        val selEnd = t.selEnd
        val scrollY = t.scrollY
        t.text = ""
        t.history = null
        t.navigation = null
        // Only redrawing is left. If one of these steps fails the file is still open, so go on and log it.
        guard("language") { lang = Highlighter.languageFor(fileName) }
        guard("refresh") { refreshAll() }
        editor.post {
            guard("cursor") {
                val n = editor.text.length
                editor.setSelection(selStart.coerceIn(0, n), selEnd.coerceIn(0, n))
                editor.scrollTo(0, scrollY)
            }
        }
        // Remember the new set of files now, not only when the app is left, so a crash can't lose it.
        guard("session") { saveSession() }
        if (!explorerShowing && !terminalShowing && !termuxShowing && !agentShowing && !assistantShowing) checkDiskChanged()
    }

    private fun switchTo(i: Int) {
        if (i == activeTab || i !in tabs.indices) return
        storeActive()
        showTab(i)
    }

    private fun switchTab(step: Int) {
        if (tabs.size < 2) return
        switchTo(((activeTab + step) % tabs.size + tabs.size) % tabs.size)
    }

    /** Closes these tabs, asking first if any has unsaved changes. The last tab to close leaves a blank file. */
    private fun closeTabs(victims: List<Tab>) {
        if (victims.isEmpty()) return
        val dirty = victims.filter { isModified(it) }
        if (dirty.isEmpty()) {
            removeTabs(victims)
            return
        }
        val dialog = AppTheme.dialogBuilder(this).setTitle(getString(R.string.main_unsaved_title))
        val only = victims.singleOrNull()
        if (only != null && (uriOf(only) != null || termuxOf(only) != null)) {
            dialog.setMessage(getString(R.string.main_unsaved_close_message, nameOf(only)))
                .setPositiveButton(getString(R.string.common_save)) { _, _ ->
                    beforeSave(only, "manual") {
                        if (termuxOf(only) != null) saveTermux(only) { removeTabs(victims) } else if (saveTab(only)) removeTabs(victims)
                    }
                }
                .setNegativeButton(getString(R.string.main_discard)) { _, _ -> removeTabs(victims) }
                .setNeutralButton(getString(R.string.common_cancel), null)
        } else {
            dialog.setMessage(getString(R.string.main_unsaved_discard_message, dirty.joinToString(", ") { nameOf(it) }))
                .setPositiveButton(getString(R.string.main_discard)) { _, _ -> removeTabs(victims) }
                .setNegativeButton(getString(R.string.common_cancel), null)
        }
        dialog.show().also { AppTheme.styleDialog(it, this) }
    }

    private fun removeTabs(victims: List<Tab>) {
        storeActive()
        val current = tabs[activeTab]
        tabs.removeAll(victims.toSet())
        if (tabs.isEmpty()) {
            tabs.add(Tab(null, "untitled.txt"))
            showTab(0)
            return
        }
        val kept = tabs.indexOf(current)
        if (kept >= 0) {
            // The showing tab stays; only the bar changes.
            activeTab = kept
            refreshTabs()
            lsp?.refresh()
            guard("session") { saveSession() }
        } else {
            showTab(minOf(activeTab, tabs.size - 1))
        }
    }

    private fun saveTab(t: Tab): Boolean {
        val u = uriOf(t) ?: return false
        return if (isActive(t)) writeTo(u, quiet = true, byHand = true) else writeTabText(t, u, byHand = true)
    }

    /** True if saving the file called [name] trims it first: only a save the person asked for, never autosave. */
    private fun trimsOnSave(name: String, byHand: Boolean): Boolean =
        byHand && editorSettings.trimOnSave && TrimWhitespace.appliesTo(Highlighter.languageFor(name))

    private fun writeTabText(t: Tab, u: Uri, byHand: Boolean = false): Boolean = try {
        val text = if (trimsOnSave(t.name, byHand)) TrimWhitespace.trim(t.text) else t.text
        TextFile.writeWithEncoding(documents.openForWrite(u), text, t.encoding)
        val trimmed = text != t.text
        if (trimmed) {
            t.text = text
            t.history = null // its steps describe the text as it was
        }
        t.modified = false
        val stamp = stampFor(u)
        t.diskModified = stamp.first
        t.diskSize = stamp.second
        lspUriOf(t)?.let { lsp?.savedOther(it, text, trimmed) }
        if (trimmed) pluginReloaded(t)
        pluginSaved(t)
        true
    } catch (e: Exception) {
        toast(getString(R.string.main_save_failed, reason(e)))
        false
    }

    // ------------------------------------------------------ folders of Termux and servers

    /** How the editor's sidebar reads the folders of [source]. */
    private fun folderLister(source: FolderSource): FolderLister? = when (source) {
        is FolderSource.Phone -> PhoneLister()
        is FolderSource.Termux -> object : FolderLister {
            override fun list(path: String): List<FolderEntry> = termuxFiles.listFolder(path)
        }
        is FolderSource.Remote -> object : FolderLister {
            override fun list(path: String): List<FolderEntry> {
                val c = remoteStore(this@MainActivity).connection(source.connectionId)
                    ?: throw java.io.IOException(getString(R.string.main_connection_missing, source.connectionName))
                try {
                    return remoteLink(this@MainActivity).session(c).run(retry = true) { it.list(path) }
                        .map { FolderEntry(it.path, it.name, it.isFolder, it.size) }
                } catch (e: Throwable) {
                    throw java.io.IOException((e as? RemoteException)?.failure?.message ?: RemoteErrors.map(e, c.host).message)
                }
            }
        }
    }

    /** Makes [source] the editor's folder and shows it in the sidebar's Files list. */
    private fun openFolderInEditor(source: FolderSource) {
        workspace.openSource(source)
        showEditorScreen()
        editor.post { sidebar.open(Sidebar.Panel.FILES) }
    }

    /** The address of the file a tab got from Termux or a server, the one the sidebar's tree uses for it. */
    private fun addressOfRef(ref: TermuxDocument.Ref): String =
        if (ref is RemoteDocument.Ref) FolderAddress.remote(ref.connectionId, ref.path) else FolderAddress.termux(ref.path)

    /** Opens a file of the editor's folder that is in Termux or on a server: its tab if it has one, else it is read first. */
    private fun openFolderFile(target: FolderAddress.Target, then: () -> Unit) {
        val probe = when (target) {
            is FolderAddress.Target.TermuxFile -> TermuxDocument.Ref(target.path, 0L)
            is FolderAddress.Target.RemoteFile -> RemoteDocument.Ref(target.path, 0L, target.connectionId, 0L)
        }
        val open = tabs.indices.firstOrNull { sameSource(termuxOf(tabs[it]), probe) }
        if (open != null) {
            if (open != activeTab) switchTo(open)
            then()
            return
        }
        when (target) {
            is FolderAddress.Target.TermuxFile -> readTermuxForEditor(target.path, then)
            is FolderAddress.Target.RemoteFile -> readRemoteForEditor(target.connectionId, target.path, then)
        }
    }

    /** What reading a file of Termux or of a server gave. */
    private sealed class FolderRead {
        class Editable(val name: String, val text: String, val spec: TextEncoding.Spec, val ref: TermuxDocument.Ref) : FolderRead()
        class ReadOnly(val name: String, val text: String, val why: String) : FolderRead()
        class Failed(val name: String, val why: String) : FolderRead()
    }

    /** Reads the file [target] points at, off the main thread, and calls [done] on the main thread unless [cancelled]. */
    private fun readFolderFile(target: FolderAddress.Target, cancelled: java.util.concurrent.atomic.AtomicBoolean, done: (FolderRead) -> Unit) {
        when (target) {
            is FolderAddress.Target.TermuxFile -> {
                val name = TermuxDocument.nameOf(target.path)
                termuxFiles.readFile(target.path, cancelled) { result ->
                    if (isFinishing || isDestroyed || cancelled.get()) return@readFile
                    done(
                        when (result) {
                            is FsResult.Failed -> FolderRead.Failed(name, result.failure.words())
                            is FsResult.Ok -> when (val opened = TermuxDocument.open(result.value)) {
                                is TermuxDocument.Opened.Binary -> FolderRead.Failed(name, getString(R.string.main_read_binary))
                                is TermuxDocument.Opened.ReadOnly -> FolderRead.ReadOnly(name, opened.text, getString(R.string.main_read_would_change))
                                is TermuxDocument.Opened.Editable ->
                                    FolderRead.Editable(name, opened.text, opened.spec, TermuxDocument.Ref(target.path, result.value.modified))
                            }
                        }
                    )
                }
            }
            is FolderAddress.Target.RemoteFile -> {
                val name = RemoteDocument.nameOf(target.path)
                val connection = remoteStore(this).connection(target.connectionId)
                if (connection == null) {
                    done(FolderRead.Failed(name, getString(R.string.main_read_connection_missing)))
                    return
                }
                Thread {
                    val read: FolderRead = try {
                        val (bytes, now) = remoteLink(this).session(connection).run(retry = true) { c ->
                            val entry = c.stat(target.path)
                            RemoteDocument.tooBig(entry?.size ?: 0L)?.let { throw RemoteException(FailureKind.TOO_BIG, it) }
                            val out = java.io.ByteArrayOutputStream()
                            c.download(target.path, out, object : Transfer { override val cancelled: Boolean get() = cancelled.get() })
                            out.toByteArray() to entry
                        }
                        when (val opened = RemoteDocument.open(bytes, bytes.size.toLong())) {
                            is TermuxDocument.Opened.Editable -> FolderRead.Editable(
                                name, opened.text, opened.spec,
                                RemoteDocument.Ref(target.path, now?.modified ?: 0L, target.connectionId, bytes.size.toLong()),
                            )
                            is TermuxDocument.Opened.ReadOnly -> FolderRead.Failed(name, getString(R.string.main_read_cannot_edit))
                            else -> FolderRead.Failed(name, getString(R.string.main_read_not_text))
                        }
                    } catch (e: Throwable) {
                        FolderRead.Failed(name, (e as? RemoteException)?.failure?.message ?: RemoteErrors.map(e, connection.host).message)
                    }
                    handler.post { if (!isFinishing && !isDestroyed && !cancelled.get()) done(read) }
                }.start()
            }
        }
    }

    private fun readTermuxForEditor(path: String, then: () -> Unit) = readForEditor(FolderAddress.Target.TermuxFile(path), then)

    private fun readRemoteForEditor(connectionId: String, path: String, then: () -> Unit) =
        readForEditor(FolderAddress.Target.RemoteFile(connectionId, path), then)

    /** Reads the file and opens it in a tab (or read-only), with a Cancel box while it is read. */
    private fun readForEditor(target: FolderAddress.Target, then: () -> Unit) {
        val name = when (target) {
            is FolderAddress.Target.TermuxFile -> TermuxDocument.nameOf(target.path)
            is FolderAddress.Target.RemoteFile -> RemoteDocument.nameOf(target.path)
        }
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        val box = BusyDialog(this, handler, getString(R.string.main_opening_file, name), onCancel = { cancelled.set(true) })
        box.start()
        readFolderFile(target, cancelled) { read ->
            box.end()
            when (read) {
                is FolderRead.Failed -> toast("${read.name}: ${read.why}")
                is FolderRead.ReadOnly -> {
                    openReadOnlyTab(read.name, read.text)
                    toast(getString(R.string.main_shown_read_only, read.name, read.why))
                    then()
                }
                is FolderRead.Editable -> {
                    openTermuxFile(read.ref.path, read.text, read.spec, read.ref.modified, read.ref)
                    then()
                }
            }
        }
    }

    /**
     * Brings back the tabs of files in Termux or on a server that were open, one after the other, without taking the
     * screen from what the person is doing. The tab that was showing is shown again if nothing else was touched.
     */
    private fun restoreFolderFiles(entries: List<SessionStore.Entry>, activeIndex: Int) {
        if (entries.isEmpty()) return
        pendingFolderFiles.addAll(entries)
        var start: Tab? = tabs.getOrNull(activeTab)
        val failed = ArrayList<Pair<String, String>>()
        fun next(i: Int) {
            if (i >= entries.size) {
                if (failed.isNotEmpty()) toast(SessionPlan.failureWords(failed))
                return
            }
            val entry = entries[i]
            val target = FolderAddress.parse(entry.uri)
            if (target == null) {
                pendingFolderFiles.remove(entry)
                return next(i + 1)
            }
            readFolderFile(target, java.util.concurrent.atomic.AtomicBoolean(false)) { read ->
                pendingFolderFiles.remove(entry)
                when (read) {
                    is FolderRead.Failed -> failed.add(read.name to read.why)
                    is FolderRead.ReadOnly -> failed.add(read.name to read.why)
                    is FolderRead.Editable -> if (tabs.none { sameSource(termuxOf(it), read.ref) }) {
                        val tab = Tab(null, read.name).apply {
                            text = read.text
                            encoding = read.spec
                            termux = read.ref
                            selStart = entry.selStart
                            selEnd = entry.selEnd
                            scrollY = entry.scrollY
                            pinned = entry.pinned
                        }
                        val blankStart = tabs.size == 1 && fileUri == null && termuxRef == null && !modified && !readOnly && editor.text.isEmpty()
                        if (blankStart) {
                            storeActive()
                            tabs[0] = tab
                            showTab(0)
                            start = tab
                        } else {
                            tabs.add(tab)
                            refreshTabs()
                            if (i == activeIndex && tabs.getOrNull(activeTab) === start && !modified) switchTo(tabs.size - 1)
                            // A file from Termux or a server arrives last, but a pinned one belongs at the front.
                            orderPinned()
                        }
                        sessionKept = false
                    }
                }
                next(i + 1)
            }
        }
        next(0)
    }

    // -------------------------------------------------------------------- Termux files

    /** Opens the Termux file at [path] for editing, or shows its tab if it is open already. */
    private fun openTermuxFile(
        path: String,
        content: String,
        spec: TextEncoding.Spec,
        stamp: Long,
        ref: TermuxDocument.Ref = TermuxDocument.Ref(path, stamp),
    ) {
        val name = TermuxDocument.nameOf(path)
        if (!editorSettings.openInTabs) {
            confirmDiscardActive {
                handler.removeCallbacks(autosaveTask)
                loading = true
                try {
                    editor.setTextNoHistory(content)
                } finally {
                    loading = false
                }
                tabs.getOrNull(activeTab)?.renewDoc()
                fileUri = null
                termuxRef = ref
                fileName = name
                lang = Highlighter.languageFor(name)
                modified = false
                readOnly = false
                activeEncoding = spec
                diskModified = -1L
                diskSize = -1L
                editor.readOnly = false
                status.readOnly = false
                status.encodingLabel = spec.shortLabel
                refreshAll()
            }
            return
        }
        val open = tabs.indices.firstOrNull { sameSource(termuxOf(tabs[it]), ref) }
        if (open != null) {
            if (open != activeTab) switchTo(open)
            return
        }
        storeActive()
        val tab = Tab(null, name).apply {
            text = content
            encoding = spec
            termux = ref
        }
        val cur = tabs[activeTab]
        if (cur.uri == null && cur.termux == null && !cur.modified && cur.text.isEmpty() && !cur.readOnly) {
            tabs[activeTab] = tab
        } else {
            tabs.add(tab)
            activeTab = tabs.size - 1
        }
        showTab(activeTab)
    }

    /** True when two references are the same file: the same path in Termux, or on the same connection. */
    private fun sameSource(a: TermuxDocument.Ref?, b: TermuxDocument.Ref): Boolean {
        if (a == null || a.path != b.path) return false
        val ra = a as? RemoteDocument.Ref
        val rb = b as? RemoteDocument.Ref
        return (ra == null && rb == null) || (ra != null && rb != null && ra.connectionId == rb.connectionId)
    }

    /** Takes what the Remote files screen left: a file to open in a tab, or a shell to start. */
    private fun takeRemote() {
        RemoteHandoff.takeFile()?.let {
            openTermuxFile(it.ref.path, it.text, it.spec, it.ref.modified, it.ref)
            showEditorScreen()
        }
        RemoteHandoff.takeShell()?.let { openSshShell(it) }
        RemoteHandoff.takeFolder()?.let { openFolderInEditor(it) }
    }

    /** Starts an SSH shell for the saved connection [id] in a terminal tab, in [folder] on the server when there is one. */
    private fun openSshShell(id: String, folder: String? = null) {
        val c = remoteStore(this).connection(id) ?: return
        val link = remoteLink(this)
        val credentials = try {
            link.credentials(c)
        } catch (e: RemoteException) {
            toast(e.failure.message)
            return
        }
        val session = TerminalHub.newLinkTab(SshShellLink(c, credentials, link.trusted(c.id)), c.name)
        folder?.let { RemoteLaunch.enterFolder(it) }?.let { session.sendWhenConnected(it) }
        if (!terminalShowing) {
            terminalFromExplorer = explorerShowing
            setScreen(explorerOn = false, terminalOn = true)
        }
        terminalPane.tabsChanged()
        terminalPane.terminal.requestFocus()
    }

    /**
     * Saves [data] over the file of [t] on its server, off the main thread. The file on the server is checked against
     * what was read first, unless [force]; it is written through a part file, so Cancel or a dropped connection leaves
     * the old file as it was.
     */
    private fun saveRemote(t: Tab, ref: RemoteDocument.Ref, data: ByteArray, force: Boolean, then: () -> Unit) {
        val connection = remoteStore(this).connection(ref.connectionId)
        if (connection == null) {
            toast(getString(R.string.main_remote_deleted))
            return
        }
        val name = RemoteDocument.nameOf(ref.path)
        val active = isActive(t)
        val serial = editSerial
        val stop = AtomicBoolean(false)
        val box = BusyDialog(this, handler, getString(R.string.main_saving_file, name), onCancel = { stop.set(true) })
        busy = box
        box.start()
        val transfer = object : Transfer {
            override val cancelled: Boolean get() = stop.get()
        }
        Thread {
            var saved: RemoteDocument.Ref? = null
            var failure: com.whatcode.remote.RemoteFailure? = null
            try {
                saved = remoteLink(this).session(connection).run { c ->
                    if (!force && RemoteDocument.changedSince(ref, c.stat(ref.path))) {
                        throw RemoteException(FailureKind.CHANGED, getString(R.string.main_remote_changed_err, name))
                    }
                    c.upload(ref.path, java.io.ByteArrayInputStream(data), transfer)
                    RemoteDocument.afterSave(ref, data.size, c.stat(ref.path))
                }
            } catch (e: Throwable) {
                failure = (e as? RemoteException)?.failure ?: RemoteErrors.map(e, connection.host)
            }
            handler.post {
                if (busy === box) busy = null
                box.end()
                if (isFinishing || isDestroyed) return@post
                val ok = saved
                if (ok != null) {
                    if (isActive(t)) {
                        termuxRef = ok
                        if (!active || editSerial == serial) modified = false
                        refreshAll()
                    } else {
                        t.termux = ok
                        t.modified = false
                        refreshTabs()
                    }
                    pluginSaved(t)
                    toast(getString(R.string.main_saved))
                    then()
                } else {
                    remoteSaveFailed(t, ref, name, failure ?: return@post, then)
                }
            }
        }.start()
    }

    /** Tells the person why a save to a server did not work, and offers what can be done about it. */
    private fun remoteSaveFailed(t: Tab, ref: RemoteDocument.Ref, name: String, failure: com.whatcode.remote.RemoteFailure, then: () -> Unit) {
        when (failure.kind) {
            FailureKind.CHANGED -> {
                val dialog = AppTheme.dialogBuilder(this)
                    .setTitle(getString(R.string.main_remote_changed_title))
                    .setMessage(getString(R.string.main_remote_changed_message, name))
                    .setPositiveButton(getString(R.string.main_replace)) { _, _ -> saveTermux(t, force = true, then = then) }
                    .setNegativeButton(getString(R.string.main_discard_mine)) { _, _ -> reloadRemote(t, ref) }
                if (isActive(t)) dialog.setNeutralButton(getString(R.string.main_save_as_ellipsis)) { _, _ -> saveAs() }
                dialog.show().also { AppTheme.styleDialog(it, this) }
            }
            FailureKind.DROPPED -> AppTheme.dialogBuilder(this)
                .setTitle(getString(R.string.main_save_unsure_title))
                .setMessage(getString(R.string.main_remote_dropped_message, name))
                .setPositiveButton(getString(R.string.main_save_again)) { _, _ -> saveTermux(t, force = true, then = then) }
                .setNegativeButton(getString(R.string.common_cancel), null)
                .show().also { AppTheme.styleDialog(it, this) }
            FailureKind.CANCELLED -> toast(getString(R.string.main_save_cancelled, name))
            FailureKind.NEEDS_PASSWORD, FailureKind.HOST_KEY_REFUSED, FailureKind.CERT_REFUSED ->
                toast(getString(R.string.main_remote_connect_first))
            else -> toast(getString(R.string.main_save_failed, failure.message))
        }
    }

    /** Reads tab [t]'s file from its server again and puts it in the tab in place of its text. */
    private fun reloadRemote(t: Tab, ref: RemoteDocument.Ref) {
        val connection = remoteStore(this).connection(ref.connectionId) ?: return
        Thread {
            try {
                val (bytes, now) = remoteLink(this).session(connection).run(retry = true) { c ->
                    val out = java.io.ByteArrayOutputStream()
                    c.download(ref.path, out)
                    out.toByteArray() to c.stat(ref.path)
                }
                val opened = RemoteDocument.open(bytes, bytes.size.toLong()) as? TermuxDocument.Opened.Editable
                handler.post {
                    if (isFinishing || isDestroyed) return@post
                    if (opened == null) return@post toast(getString(R.string.main_remote_reload_uneditable))
                    val fresh = RemoteDocument.Ref(ref.path, now?.modified ?: ref.modified, ref.connectionId, bytes.size.toLong())
                    if (isActive(t)) {
                        loading = true
                        try {
                            editor.setTextNoHistory(opened.text)
                        } finally {
                            loading = false
                        }
                        termuxRef = fresh
                        activeEncoding = opened.spec
                        status.encodingLabel = opened.spec.shortLabel
                        modified = false
                        refreshAll()
                    } else {
                        t.text = opened.text
                        t.history = null
                        t.encoding = opened.spec
                        t.termux = fresh
                        t.modified = false
                        refreshTabs()
                    }
                    pluginReloaded(t)
                }
            } catch (e: Throwable) {
                val f = (e as? RemoteException)?.failure ?: RemoteErrors.map(e, connection.host)
                handler.post { toast(getString(R.string.main_reload_failed, f.message)) }
            }
        }.start()
    }

    /**
     * Saves tab [t] back to its file in Termux. The save fails if the file was changed there after it was read, unless
     * [force]; nothing is replaced until all of it has arrived, so Cancel leaves the file as it was. [then] runs after a
     * save that worked.
     */
    private fun saveTermux(t: Tab, force: Boolean = false, then: () -> Unit = {}) {
        val ref = termuxOf(t) ?: return
        if (busy != null) return
        val active = isActive(t)
        val name = TermuxDocument.nameOf(ref.path)
        if (trimsOnSave(name, true)) {
            if (active) editor.trimTrailingWhitespace() else {
                val trimmed = TrimWhitespace.trim(t.text)
                if (trimmed != t.text) {
                    t.text = trimmed
                    t.history = null // its steps describe the text as it was
                    pluginReloaded(t)
                }
            }
        }
        val spec = if (active) activeEncoding else t.encoding
        val data = TermuxDocument.encode(if (active) editor.text.toString() else t.text, spec)
        if (data == null) {
            AppTheme.dialogBuilder(this)
                .setTitle(getString(R.string.main_chars_not_in, spec.label))
                .setMessage(getString(R.string.main_termux_lossy_message, spec.label, name))
                .setPositiveButton(getString(R.string.main_save_as_utf8)) { _, _ ->
                    if (isActive(t)) {
                        activeEncoding = TextEncoding.Spec.UTF_8
                        status.encodingLabel = activeEncoding.shortLabel
                    } else {
                        t.encoding = TextEncoding.Spec.UTF_8
                    }
                    saveTermux(t, force, then)
                }
                .setNegativeButton(getString(R.string.common_cancel), null)
                .show().also { AppTheme.styleDialog(it, this) }
            return
        }
        if (ref is RemoteDocument.Ref) {
            saveRemote(t, ref, data, force, then)
            return
        }
        val serial = editSerial
        val cancelled = AtomicBoolean(false)
        val box = BusyDialog(this, handler, getString(R.string.main_saving_file, name), onCancel = { cancelled.set(true) })
        busy = box
        box.start()
        termuxFiles.saveFile(ref.path, data, if (force) 0L else ref.modified, cancelled) { result ->
            if (busy === box) busy = null
            box.end()
            if (isFinishing || isDestroyed) return@saveFile
            when (result) {
                is FsResult.Ok -> {
                    val saved = TermuxDocument.Ref(ref.path, result.value.modified)
                    if (isActive(t)) {
                        termuxRef = saved
                        // Typing while the box was not showing yet leaves the file changed, as it was before the save.
                        if (!active || editSerial == serial) modified = false
                        refreshAll()
                    } else {
                        t.termux = saved
                        t.modified = false
                        refreshTabs()
                    }
                    pluginSaved(t)
                    toast(getString(R.string.main_saved))
                    then()
                }
                is FsResult.Failed -> termuxSaveFailed(t, name, result.failure, then)
            }
        }
    }

    /** Tells the person why a save to Termux did not work, and offers what can be done about it. */
    private fun termuxSaveFailed(t: Tab, name: String, failure: FsFailure, then: () -> Unit) {
        when (TermuxDocument.advice(failure)) {
            TermuxDocument.SaveAdvice.CHANGED -> {
                val dialog = AppTheme.dialogBuilder(this)
                    .setTitle(getString(R.string.main_termux_changed_title))
                    .setMessage(getString(R.string.main_termux_changed_message, name))
                    .setPositiveButton(getString(R.string.main_replace)) { _, _ -> saveTermux(t, force = true, then = then) }
                    .setNegativeButton(getString(R.string.main_discard_mine)) { _, _ -> reloadTermux(t) }
                if (isActive(t)) dialog.setNeutralButton(getString(R.string.main_save_as_ellipsis)) { _, _ -> saveAs() }
                dialog.show().also { AppTheme.styleDialog(it, this) }
            }
            TermuxDocument.SaveAdvice.UNSURE -> AppTheme.dialogBuilder(this)
                .setTitle(getString(R.string.main_save_unsure_title))
                .setMessage(getString(R.string.main_termux_dropped_message, name))
                .setPositiveButton(getString(R.string.main_save_again)) { _, _ -> saveTermux(t, force = true, then = then) }
                .setNegativeButton(getString(R.string.common_cancel), null)
                .show().also { AppTheme.styleDialog(it, this) }
            TermuxDocument.SaveAdvice.PLAIN ->
                toast(if (failure.code == "cancelled") getString(R.string.main_save_cancelled, name) else getString(R.string.main_save_failed, failure.words()))
        }
    }

    /** Reads tab [t]'s file from Termux again and puts it in the tab in place of its text. */
    private fun reloadTermux(t: Tab) {
        val ref = termuxOf(t) ?: return
        if (ref is RemoteDocument.Ref) return reloadRemote(t, ref)
        termuxFiles.readFile(ref.path, AtomicBoolean(false)) { result ->
            if (isFinishing || isDestroyed) return@readFile
            val file = (result as? FsResult.Ok)?.value
            if (file == null) {
                toast(getString(R.string.main_reload_failed, (result as FsResult.Failed).failure.words()))
                return@readFile
            }
            val opened = TermuxDocument.open(file) as? TermuxDocument.Opened.Editable
            if (opened == null) {
                toast(getString(R.string.main_termux_reload_uneditable))
                return@readFile
            }
            val now = TermuxDocument.Ref(ref.path, file.modified)
            if (isActive(t)) {
                loading = true
                try {
                    editor.setTextNoHistory(opened.text)
                } finally {
                    loading = false
                }
                termuxRef = now
                activeEncoding = opened.spec
                status.encodingLabel = opened.spec.shortLabel
                modified = false
                refreshAll()
            } else {
                t.text = opened.text
                t.history = null
                t.encoding = opened.spec
                t.termux = now
                t.modified = false
                refreshTabs()
            }
            pluginReloaded(t)
        }
    }

    // -------------------------------------------------------------------- files

    /** Asks before the file in the editor is thrown away (used when files replace each other instead of opening in tabs). */
    private fun confirmDiscardActive(then: () -> Unit) {
        if (!modified) {
            then()
            return
        }
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.main_unsaved_title))
            .setMessage(getString(R.string.main_unsaved_discard_message, fileName))
            .setPositiveButton(getString(R.string.main_discard)) { _, _ -> then() }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    /** Leaving the app: asks if any open file has unsaved changes. */
    private fun confirmExit() {
        val dirty = tabs.filter { isModified(it) }
        if (dirty.isEmpty()) {
            finishAffinity()
            return
        }
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.main_unsaved_title))
            .setMessage(getString(R.string.main_unsaved_discard_message, dirty.joinToString(", ") { nameOf(it) }))
            .setPositiveButton(getString(R.string.main_discard)) { _, _ ->
                discardingOnExit = true
                CrashRecovery.clearAll(recoveryDir)
                finishAffinity()
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    /** New: a blank file in a new tab, or in place of the open file when tabs are off. */
    private fun newFile() {
        if (!editorSettings.openInTabs) {
            confirmDiscardActive { resetActive() }
            return
        }
        storeActive()
        val cur = tabs[activeTab]
        if (cur.uri == null && !cur.modified && cur.text.isEmpty()) return // already a blank file
        tabs.add(Tab(null, "untitled.txt"))
        showTab(tabs.size - 1)
    }

    private fun resetActive() {
        handler.removeCallbacks(autosaveTask)
        loading = true
        try {
            editor.setTextNoHistory("")
        } finally {
            loading = false
        }
        tabs.getOrNull(activeTab)?.renewDoc()
        fileUri = null
        fileName = "untitled.txt"
        lang = Highlighter.languageFor(fileName)
        modified = false
        readOnly = false
        activeEncoding = TextEncoding.Spec.UTF_8
        diskModified = -1L
        diskSize = -1L
        termuxRef = null
        editor.readOnly = false
        status.readOnly = false
        status.encodingLabel = activeEncoding.shortLabel
        refreshAll()
    }

    /** Opens read-only text content (e.g. a decoded archive manifest or entry) in an editor tab with highlighting. */
    private fun openReadOnlyTab(name: String, content: String) {
        if (!editorSettings.openInTabs) {
            confirmDiscardActive {
                handler.removeCallbacks(autosaveTask)
                loading = true
                try {
                    editor.setTextNoHistory(content)
                } finally {
                    loading = false
                }
                tabs.getOrNull(activeTab)?.renewDoc()
                fileUri = null
                termuxRef = null
                fileName = name
                lang = Highlighter.languageFor(name)
                modified = false
                readOnly = true
                editor.readOnly = true
                status.readOnly = true
                refreshAll()
            }
            return
        }
        storeActive()
        val tab = Tab(null, name).apply {
            text = content
            readOnly = true
        }
        val cur = tabs[activeTab]
        if (cur.uri == null && !cur.modified && cur.text.isEmpty() && !cur.readOnly) {
            tabs[activeTab] = tab
        } else {
            tabs.add(tab)
            activeTab = tabs.size - 1
        }
        showTab(activeTab)
    }

    private fun openPicker() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
        startActivityForResult(i, REQ_OPEN)
    }

    private fun readDecoded(u: Uri, quiet: Boolean = false, overrideEncoding: TextEncoding.Spec? = null): TextEncoding.Decoded? = try {
        documents.readEncoded(u, overrideEncoding = overrideEncoding)
    } catch (e: OutOfMemoryError) {
        // A huge file is not an Exception, so without this it would take the whole app down.
        if (!quiet) toast(getString(R.string.main_open_too_large))
        null
    } catch (e: Exception) {
        if (!quiet) toast(getString(R.string.main_open_failed, reason(e)))
        null
    }

    /**
     * Opens a file. A file that is already open is just switched to. Otherwise it gets a new tab (a blank, untouched
     * file is replaced instead), or, with tabs turned off, it replaces the open file after asking about unsaved
     * changes. [then] runs once the file is showing.
     */
    private fun openActiveInViewer() {
        val u = fileUri
        val path = if (u?.scheme == "file") u.path else null
        if (path == null) {
            toast(getString(R.string.main_viewer_save_first))
            return
        }
        val target = File(path)
        if (!modified) {
            LargeFileViewerActivity.launch(this, target)
            return
        }
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.main_unsaved_title))
            .setMessage(getString(R.string.main_viewer_save_before, fileName))
            .setPositiveButton(getString(R.string.common_save)) { _, _ ->
                if (writeTo(u!!, byHand = true)) LargeFileViewerActivity.launch(this, target)
            }
            .setNegativeButton(getString(R.string.main_viewer_open_saved)) { _, _ ->
                LargeFileViewerActivity.launch(this, target)
            }
            .setNeutralButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun openUri(u: Uri, then: () -> Unit = {}) {
        if (u == fileUri) {
            then()
            return
        }
        FolderAddress.parse(u.toString())?.let { return openFolderFile(it, then) }
        storeActive()
        val existing = tabs.indexOfFirst { it.uri == u }
        if (existing >= 0) {
            showTab(existing)
            then()
            return
        }
        val local = if (u.scheme == "file") u.path?.let(::File) else null
        if (local != null && local.isFile &&
            LargeFileConfig.isViewerTier(largeFiles.largeFileMode, local.length(), largeFiles.viewerAbove) &&
            largeFiles.viewerOpen != ViewerOpen.NEVER
        ) {
            Thread {
                val isText = try {
                    TextFile.isText(local.inputStream())
                } catch (_: Exception) {
                    null
                }
                handler.post {
                    if (isFinishing || isDestroyed) return@post
                    when {
                        isText == false -> toast(com.whatcode.files.NotTextException().message.orEmpty())
                        isText == null -> proceedOpenUri(u, then)
                        largeFiles.viewerOpen == ViewerOpen.ALWAYS -> LargeFileViewerActivity.launch(this, local)
                        else -> askViewerOrEditor(local, u, then)
                    }
                }
            }.start()
            return
        }
        proceedOpenUri(u, then)
    }

    private fun askViewerOrEditor(file: File, u: Uri, then: () -> Unit) {
        val sizeStr = com.whatcode.explorer.logic.ExplorerSort.sizeLabel(file.length(), decimal = false)
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.main_large_file_title, sizeStr))
            .setMessage(getString(R.string.main_large_file_message, largeFiles.viewerAbove))
            .setPositiveButton(getString(R.string.main_open_in_viewer)) { _, _ -> LargeFileViewerActivity.launch(this, file) }
            .setNegativeButton(getString(R.string.main_open_in_editor)) { _, _ -> proceedOpenUri(u, then) }
            .setNeutralButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun proceedOpenUri(u: Uri, then: () -> Unit) {
        if (!editorSettings.openInTabs) {
            confirmDiscardActive { replaceActive(u, then) }
            return
        }
        readAsync(u) { decoded ->
            val name = documents.displayName(u) ?: u.lastPathSegment ?: "file"
            val stamp = stampFor(u)
            val tab = Tab(u, name).apply {
                text = decoded.text
                encoding = decoded.spec
                diskModified = stamp.first
                diskSize = stamp.second
            }
            if (u.scheme == "file" && u.path != null) {
                val es = ExplorerSettings(this)
                es.recentFiles = ExplorerBookmarks.recordRecent(es.recentFiles, u.path!!, name)
            }
            val cur = tabs[activeTab]
            if (cur.uri == null && !cur.modified && cur.text.isEmpty() && !cur.readOnly) {
                tabs[activeTab] = tab
            } else {
                tabs.add(tab)
                activeTab = tabs.size - 1
            }
            showTab(activeTab)
            if (decoded.invalidUtf8) toast(getString(R.string.main_invalid_utf8, decoded.spec.label))
            then()
        }
    }

    /** Loads a file into the editor in place of the open one, then runs [then]. */
    private fun replaceActive(u: Uri, then: () -> Unit) {
        readAsync(u) { decoded ->
            handler.removeCallbacks(autosaveTask)
            loading = true
            try {
                editor.setTextNoHistory(decoded.text)
            } finally {
                loading = false
            }
            tabs.getOrNull(activeTab)?.renewDoc()
            val stamp = stampFor(u)
            fileUri = u
            fileName = documents.displayName(u) ?: u.lastPathSegment ?: "file"
            lang = Highlighter.languageFor(fileName)
            modified = false
            readOnly = false
            activeEncoding = decoded.spec
            diskModified = stamp.first
            diskSize = stamp.second
            editor.readOnly = false
            status.readOnly = false
            status.encodingLabel = activeEncoding.shortLabel
            refreshAll()
            if (decoded.invalidUtf8) toast(getString(R.string.main_invalid_utf8, decoded.spec.label))
            then()
        }
    }

    /**
     * Reads [u] and gives the decoded text to [done] on the main thread. A small file is read at once. A big one, or one of
     * unknown size, is read on another thread with a box that shows the progress and has Cancel. A file that
     * fails, is not text or is cancelled says so, and [done] is not called.
     */
    private fun readAsync(u: Uri, overrideEncoding: TextEncoding.Spec? = null, done: (TextEncoding.Decoded) -> Unit) {
        if (busy != null) return // one job at a time; the box covers the screen, so this is a stray second tap
        val size = documents.size(u)
        if (overrideEncoding == null && !IoPlan.readInBackground(size)) {
            readDecoded(u)?.let(done)
            return
        }
        val stop = java.util.concurrent.atomic.AtomicBoolean(false)
        val box = BusyDialog(this, handler, getString(R.string.main_opening_file, documents.displayName(u) ?: "file")) { stop.set(true) }
        busy = box
        jobCancelled = stop
        box.start()
        Thread {
            var decoded: TextEncoding.Decoded? = null
            var failure: Throwable? = null
            try {
                decoded = documents.readEncoded(u, { n -> handler.post { if (busy === box) box.update(n, size) } }, { stop.get() }, overrideEncoding)
            } catch (t: Throwable) {
                failure = t
            }
            handler.post {
                if (busy === box) {
                    busy = null
                    jobCancelled = null
                }
                box.end()
                if (isFinishing || isDestroyed) return@post
                when {
                    decoded != null -> done(decoded)
                    failure is ReadCancelled -> toast(getString(R.string.main_cancelled))
                    failure is OutOfMemoryError -> toast(getString(R.string.main_open_too_large))
                    failure is NotTextException -> toast(getString(R.string.main_open_failed, reason(failure)))
                    failure != null -> {
                        ErrorLog.log(this, "read", failure)
                        toast(getString(R.string.main_open_failed, reason(failure)))
                    }
                }
            }
        }.start()
    }

    /** True while a save waits for the language server to format the file. */
    private var formattingForSave = false

    /** The save the person asked for, formatted first when that is chosen and the file's server can. */
    private fun save() {
        if (formattingForSave) return
        val server = lsp
        if (server == null || readOnly || !server.formatsOnSave()) {
            saveAsked()
            return
        }
        formattingForSave = true
        val tab = tabs.getOrNull(activeTab)
        server.formatThen {
            formattingForSave = false
            if (isFinishing || isDestroyed) return@formatThen
            if (tabs.getOrNull(activeTab) === tab) saveAsked() else toast(getString(R.string.main_not_saved_formatted))
        }
    }

    /** The person's save of the showing file, once the plugins that step into saves have had their say. */
    private fun saveAsked() {
        val t = tabs.getOrNull(activeTab) ?: return
        beforeSave(t, "manual") {
            if (tabs.getOrNull(activeTab) === t) saveNow() else toast(getString(R.string.main_not_saved_plugins))
        }
    }

    /**
     * Runs [then] unless a plugin cancels the save of [t]. Plugins may change the text first. A save asked for again
     * while they are still at it is dropped. Saving while the app is being left does not come through here.
     */
    private fun beforeSave(t: Tab, reason: String, then: () -> Unit) {
        if (!pluginsUp || !plugins.hooked(Hook.SAVE)) return then()
        val id = t.docId
        if (!savesAsked.add(id)) return
        plugins.intercept(HookSubject.Save(id, reason), pluginSurface) { outcome ->
            savesAsked.remove(id)
            if (isFinishing || isDestroyed) return@intercept
            when {
                outcome.cancelledBy != null -> {
                    // A change made before the cancel must not start an autosave that makes it again, and again.
                    handler.removeCallbacks(autosaveTask)
                    pluginStopped(outcome, getString(R.string.main_not_saved))
                }
                tabs.any { it === t && it.docId == id } -> then()
            }
        }
    }

    private fun pluginStopped(outcome: HookOutcome, what: String) = toast(
        if (outcome.reason.isEmpty()) getString(R.string.main_stopped_by_plugin, what, outcome.cancelledBy)
        else getString(R.string.main_stopped_by_plugin_reason, what, outcome.cancelledBy, outcome.reason),
    )

    private fun timedAutosave() {
        val t = tabs.getOrNull(activeTab) ?: return
        if (fileUri == null || !autosave.enabled || !modified || writing || busy != null) return
        beforeSave(t, "autosave") { if (tabs.getOrNull(activeTab) === t) autosaveNow() }
    }

    private fun saveNow() {
        val u = fileUri
        if (u == null && termuxRef != null && !readOnly) {
            tabs.getOrNull(activeTab)?.let { saveTermux(it) }
            return
        }
        if (readOnly || u == null) pickSaveAs() else saveByHand(u)
    }

    /**
     * A save the person asked for. A big text is written on another thread with a box that shows the progress. It has
     * no Cancel: the file is emptied when writing starts, so stopping halfway would leave it cut short.
     */
    private fun saveByHand(u: Uri, ignoreLossy: Boolean = false) {
        if (busy != null) return
        if (writing) {
            toast(getString(R.string.main_still_saving))
            return
        }
        val rawText = editor.text.toString()
        if (!ignoreLossy && !TextEncoding.canEncodeExactly(rawText, activeEncoding)) {
            askLossySave(u)
            return
        }
        if (!IoPlan.writeInBackground(editor.text?.length ?: 0)) {
            writeTo(u, byHand = true, ignoreLossy = ignoreLossy)
            return
        }
        if (trimsOnSave(documents.displayName(u) ?: fileName, true)) editor.trimTrailingWhitespace()
        val text = editor.text.toString()
        val enc = activeEncoding
        val serial = editSerial
        val total = text.length.toLong()
        val box = BusyDialog(this, handler, getString(R.string.main_saving_file, documents.displayName(u) ?: fileName), null)
        busy = box
        box.start()
        Thread {
            var failure: Throwable? = null
            try {
                TextFile.writeWithEncoding(documents.openForWrite(u), text, enc) { n -> handler.post { if (busy === box) box.update(n.toLong(), total) } }
            } catch (t: Throwable) {
                failure = t
            }
            handler.post {
                if (busy === box) busy = null
                box.end()
                if (isFinishing || isDestroyed) return@post
                if (failure != null) {
                    ErrorLog.log(this, "save", failure)
                    toast(getString(R.string.main_save_failed, reason(failure)))
                    return@post
                }
                // Typing while the box was not showing yet leaves the file changed, as it was before the save.
                if (editSerial == serial) modified = false
                fileUri = u
                fileName = documents.displayName(u) ?: fileName
                lang = Highlighter.languageFor(fileName)
                val stamp = stampFor(u)
                diskModified = stamp.first
                diskSize = stamp.second
                saveRecoveryJournal()
                refreshAll()
                lsp?.saved()
                tabs.getOrNull(activeTab)?.let { pluginSaved(it) }
                toast(getString(R.string.main_saved))
            }
        }.start()
    }

    private fun askLossySave(u: Uri) {
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.main_chars_not_in, activeEncoding.label))
            .setMessage(getString(R.string.main_lossy_message, activeEncoding.label))
            .setPositiveButton(getString(R.string.main_switch_to_utf8)) { _, _ ->
                activeEncoding = TextEncoding.Spec.UTF_8
                status.encodingLabel = activeEncoding.shortLabel
                saveByHand(u, ignoreLossy = true)
            }
            .setNeutralButton(getString(R.string.main_save_anyway)) { _, _ -> saveByHand(u, ignoreLossy = true) }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun saveAs() {
        val t = tabs.getOrNull(activeTab) ?: return
        beforeSave(t, "manual") { if (tabs.getOrNull(activeTab) === t) pickSaveAs() }
    }

    private fun pickSaveAs() {
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, fileName)
        }
        startActivityForResult(i, REQ_SAVE_AS)
    }

    /** Restarts the wait before autosave. Only a file that already has a place to be saved to is autosaved. */
    private fun scheduleAutosave() {
        handler.removeCallbacks(autosaveTask)
        if (!autosave.enabled || fileUri == null) return
        handler.postDelayed(autosaveTask, autosave.delaySeconds * 1000L)
    }

    /**
     * Saves the showing file if it has unsaved changes. A big text is written on another thread (no box, the person
     * keeps typing), unless [inBackground] is false, as when the app is being left and must finish writing now.
     */
    private fun autosaveNow(inBackground: Boolean = true) {
        handler.removeCallbacks(autosaveTask)
        val u = fileUri ?: return
        if (!autosave.enabled || !modified) return
        if (writing || busy != null) return // the file is being written already
        if (inBackground && IoPlan.writeInBackground(editor.text?.length ?: 0)) {
            autosaveInBackground(u)
            return
        }
        writeTo(u, quiet = true)
    }

    private fun autosaveInBackground(u: Uri) {
        writing = true
        val text = editor.text.toString()
        val enc = activeEncoding
        val serial = editSerial
        Thread {
            var failure: Throwable? = null
            try {
                TextFile.writeWithEncoding(documents.openForWrite(u), text, enc)
            } catch (t: Throwable) {
                failure = t
            }
            handler.post {
                writing = false
                if (isFinishing || isDestroyed) return@post
                when {
                    failure != null -> {
                        ErrorLog.log(this, "autosave", failure)
                        toast(getString(R.string.main_autosave_failed, reason(failure)))
                    }
                    fileUri == u && editSerial == serial -> {
                        modified = false
                        val stamp = stampFor(u)
                        diskModified = stamp.first
                        diskSize = stamp.second
                        saveRecoveryJournal()
                        refreshAll()
                        lsp?.saved()
                        tabs.getOrNull(activeTab)?.let { pluginSaved(it) }
                    }
                    else -> scheduleAutosave() // typed meanwhile: what was written is already behind
                }
            }
        }.start()
    }

    /** Autosave for leaving the app: the showing file, and every other tab that has unsaved changes and a file. */
    private fun autosaveAll() {
        autosaveNow(inBackground = false)
        val current = tabs.getOrNull(activeTab)
        var changed = false
        for (t in tabs) {
            val u = t.uri
            if (t !== current && t.modified && u != null && writeTabText(t, u)) changed = true
        }
        if (changed) refreshTabs()
    }

    private fun writeTo(u: Uri, quiet: Boolean = false, byHand: Boolean = false, ignoreLossy: Boolean = false): Boolean {
        if (writing) {
            if (!quiet) toast(getString(R.string.main_still_saving))
            return false
        }
        val currentText = editor.text.toString()
        if (!quiet && !ignoreLossy && !TextEncoding.canEncodeExactly(currentText, activeEncoding)) {
            askLossySave(u)
            return false
        }
        return try {
            if (trimsOnSave(documents.displayName(u) ?: fileName, byHand)) editor.trimTrailingWhitespace()
            TextFile.writeWithEncoding(documents.openForWrite(u), editor.text.toString(), activeEncoding)
            fileUri = u
            fileName = documents.displayName(u) ?: fileName
            lang = Highlighter.languageFor(fileName)
            modified = false
            val stamp = stampFor(u)
            diskModified = stamp.first
            diskSize = stamp.second
            saveRecoveryJournal()
            refreshAll()
            lsp?.saved()
            tabs.getOrNull(activeTab)?.let { pluginSaved(it) }
            if (!quiet) toast(getString(R.string.main_saved))
            true
        } catch (e: Exception) {
            toast(getString(if (quiet) R.string.main_autosave_failed else R.string.main_save_failed, reason(e)))
            false
        }
    }

    // ------------------------------------------------------------------ B3/B4 editor features

    private fun toggleReadOnly() {
        readOnly = !readOnly
        editor.readOnly = readOnly
        status.readOnly = readOnly
        status.refresh()
        toast(getString(if (readOnly) R.string.main_read_only_enabled else R.string.main_editing_enabled))
    }

    private fun previewFile() {
        if (!PreviewLogic.isPreviewable(fileName)) {
            toast(getString(R.string.main_preview_supported))
            return
        }
        PreviewActivity.launch(this, fileName, editor.text.toString(), editorSettings.previewJavascript)
    }

    private fun compareWithSaved() {
        val u = fileUri
        if (u == null) {
            toast(getString(R.string.main_buffer_not_saved))
            return
        }
        val currentText = editor.text.toString()
        val name = fileName
        Thread {
            val savedText = try {
                documents.readEncoded(u, overrideEncoding = activeEncoding).text
            } catch (e: Exception) {
                handler.post { toast(getString(R.string.main_read_saved_failed, reason(e))) }
                return@Thread
            }
            val res = LineDiff.diff(savedText, currentText)
            val diffText = LineDiff.formatUnified(res, getString(R.string.main_diff_saved_label, name), getString(R.string.main_diff_editor_label, name))
            handler.post {
                if (isFinishing || isDestroyed) return@post
                if (res.identical) {
                    toast(getString(R.string.main_no_unsaved_diff))
                } else {
                    openReadOnlyTab("$name.diff", diffText)
                }
            }
        }.start()
    }

    private fun showEncodingMenu() {
        val specs = TextEncoding.Spec.values()
        val labels = specs.map { s ->
            if (s == activeEncoding) "✓  ${s.label}" else "     ${s.label}"
        }.toTypedArray()
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.main_file_encoding_title, activeEncoding.shortLabel))
            .setItems(labels) { _, which ->
                val chosen = specs[which]
                if (chosen == activeEncoding) return@setItems
                val u = fileUri
                if (u != null && !modified) {
                    AppTheme.dialogBuilder(this)
                        .setTitle(chosen.label)
                        .setMessage(getString(R.string.main_encoding_reopen_message, chosen.label))
                        .setPositiveButton(getString(R.string.main_reopen)) { _, _ ->
                            readAsync(u, overrideEncoding = chosen) { decoded ->
                                loading = true
                                try {
                                    editor.setTextNoHistory(decoded.text)
                                } finally {
                                    loading = false
                                }
                                activeEncoding = chosen
                                status.encodingLabel = chosen.shortLabel
                                modified = false
                                tabs.getOrNull(activeTab)?.let { pluginReloaded(it) }
                                refreshAll()
                            }
                        }
                        .setNegativeButton(getString(R.string.main_convert_on_save)) { _, _ ->
                            activeEncoding = chosen
                            status.encodingLabel = chosen.shortLabel
                            modified = true
                            refreshAll()
                        }
                        .setNeutralButton(getString(R.string.common_cancel), null)
                        .show().also { AppTheme.styleDialog(it, this) }
                } else {
                    activeEncoding = chosen
                    status.encodingLabel = chosen.shortLabel
                    if (u != null) modified = true
                    refreshAll()
                }
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun showRecentFiles() {
        val recent = ExplorerSettings(this).recentFiles.filter { File(it.path).isFile }
        if (recent.isEmpty()) {
            toast(getString(R.string.main_no_recent_files))
            return
        }
        val labels = recent.map { "${it.name}\n${it.path.substringBeforeLast('/')}" }.toTypedArray()
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.main_menu_recent))
            .setItems(labels) { _, which ->
                openUri(Uri.fromFile(File(recent[which].path))) { showEditorScreen() }
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun confirmOpenUrl(url: String) {
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.main_open_link_title))
            .setMessage(url)
            .setPositiveButton(getString(R.string.common_open)) { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: Exception) {
                    toast(getString(R.string.main_no_browser))
                }
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun buildSplitPane(): LinearLayout {
        val pane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(palette.editor)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(colorBar)
            setPadding(dp(10), dp(4), dp(6), dp(4))
        }
        val title = TextView(this).apply {
            setTextColor(colorText)
            textSize = 13f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        splitTitle = title
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(
            Icons.button(this, Icon.CLOSE, getString(R.string.main_close_split_view), colorMuted) { closeSplitView() },
            LinearLayout.LayoutParams(dp(48), dp(48)),
        )
        pane.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        pane.addView(View(this).apply { setBackgroundColor(palette.outline) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        val se = CodeEditText(this).apply {
            applyAppearance(appearance, palette)
            gravity = Gravity.TOP or Gravity.START
            readOnly = true
            wordWrap = editorSettings.wordWrap
        }
        splitEditor = se
        pane.addView(se, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return pane
    }

    private fun openSplitView(tabIndex: Int) {
        val t = tabs.getOrNull(tabIndex) ?: return
        val pane = splitPane ?: return
        val se = splitEditor ?: return
        splitTabIndex = tabIndex
        se.pinchZoom = editorSettings.pinchZoom
        se.zoomMinSp = editorSettings.zoomMinSp
        se.zoomMaxSp = editorSettings.zoomMaxSp
        se.onZoomChanged = editor.onZoomChanged
        val content = if (tabIndex == activeTab) editor.text.toString() else t.text
        val title = if (tabIndex == activeTab) fileName else t.name
        splitTitle?.text = getString(R.string.main_split_title, title)
        se.setTextNoHistory(content)
        setSplitPaneShown(true)
    }

    private fun closeSplitView() {
        splitTabIndex = -1
        setSplitPaneShown(false)
    }

    private fun setSplitPaneShown(shown: Boolean) {
        val pane = splitPane ?: return
        val visibility = if (shown) View.VISIBLE else View.GONE
        if (pane.visibility == visibility) return
        LayoutMotion.animateNext(pane.parent as? ViewGroup)
        pane.visibility = visibility
    }

    private fun stampFor(u: Uri): Pair<Long, Long> {
        if (u.scheme == "file" && u.path != null) {
            val f = File(u.path!!)
            if (f.isFile) return f.lastModified() to f.length()
        }
        return documentModified(u) to documents.size(u)
    }

    /**
     * When a document on the phone's own storage last changed, or -1 for any other kind: other providers may change
     * the time on their own, which would ask about a change nobody made.
     */
    private fun documentModified(u: Uri): Long {
        if (u.authority != "com.android.externalstorage.documents") return -1L
        return try {
            contentResolver.query(u, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else -1L
            } ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }

    private fun checkDiskChanged() {
        if (!editorSettings.watchExternalChanges || diskPromptShowing) return
        val u = fileUri ?: return
        val (nowMtime, nowSize) = stampFor(u)
        if (diskModified < 0L || nowMtime < 0L || (nowMtime == diskModified && nowSize == diskSize)) return
        diskModified = nowMtime
        diskSize = nowSize
        diskPromptShowing = true
        val builder = AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.main_disk_changed_title))
            .setMessage(
                getString(if (modified) R.string.main_disk_changed_dirty else R.string.main_disk_changed_clean, fileName),
            )
            .setPositiveButton(getString(R.string.main_reload)) { _, _ ->
                diskPromptShowing = false
                readAsync(u, overrideEncoding = activeEncoding) { decoded ->
                    loading = true
                    try {
                        editor.setTextNoHistory(decoded.text)
                    } finally {
                        loading = false
                    }
                    modified = false
                    tabs.getOrNull(activeTab)?.let { pluginReloaded(it) }
                    refreshAll()
                }
            }
            .setNegativeButton(getString(R.string.main_keep_editor)) { _, _ -> diskPromptShowing = false }
            .setOnCancelListener { diskPromptShowing = false }
        if (modified) builder.setNeutralButton(getString(R.string.main_compare)) { _, _ -> diskPromptShowing = false; compareWithSaved() }
        builder.show().also { AppTheme.styleDialog(it, this) }
    }

    private fun saveRecoveryJournal() {
        if (!::editor.isInitialized || !editorSettings.crashRecovery) return
        val dirtyEntries = ArrayList<CrashRecovery.RecoveryEntry>()
        tabs.forEachIndexed { idx, tab ->
            val isCur = idx == activeTab
            val isDirty = if (isCur) modified else tab.modified
            val isRo = if (isCur) readOnly else tab.readOnly
            if (!isDirty || isRo) return@forEachIndexed
            val txt = if (isCur) editor.text.toString() else tab.text
            val nm = if (isCur) fileName else tab.name
            val uri = (if (isCur) fileUri else tab.uri)?.toString()
            val enc = if (isCur) activeEncoding.id else tab.encoding.id
            dirtyEntries.add(CrashRecovery.RecoveryEntry("tab$idx", uri, nm, enc, txt, System.currentTimeMillis()))
        }
        val dir = recoveryDir
        Thread {
            if (dirtyEntries.isEmpty()) {
                CrashRecovery.clearAll(dir)
            } else {
                CrashRecovery.markActive(dir)
                CrashRecovery.saveEntries(dir, dirtyEntries)
            }
        }.start()
    }

    private fun checkCrashRecovery() {
        if (!editorSettings.crashRecovery) return
        val dir = recoveryDir
        if (!CrashRecovery.hasUncleanSession(dir)) return
        val entries = CrashRecovery.readAll(dir)
        if (entries.isEmpty()) {
            CrashRecovery.clearAll(dir)
            return
        }
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.main_recover_title))
            .setMessage(getString(R.string.main_recover_message, entries.size))
            .setPositiveButton(getString(R.string.main_recover)) { _, _ ->
                storeActive()
                for (e in entries) {
                    val u = e.uri?.let { Uri.parse(it) }
                    val existing = if (u != null) tabs.indexOfFirst { it.uri == u } else -1
                    if (existing >= 0) {
                        tabs[existing].apply {
                            text = e.text
                            modified = true
                            encoding = TextEncoding.Spec.fromId(e.encodingId)
                        }
                        if (existing == activeTab) showTab(activeTab)
                    } else {
                        val t = Tab(u, e.name).apply {
                            text = e.text
                            modified = true
                            encoding = TextEncoding.Spec.fromId(e.encodingId)
                        }
                        tabs.add(t)
                        activeTab = tabs.size - 1
                        showTab(activeTab)
                    }
                }
                showEditorScreen()
                CrashRecovery.clearAll(dir)
            }
            .setNegativeButton(getString(R.string.main_discard)) { _, _ -> CrashRecovery.clearAll(dir) }
            .setCancelable(false)
            .show().also { AppTheme.styleDialog(it, this) }
    }
}
