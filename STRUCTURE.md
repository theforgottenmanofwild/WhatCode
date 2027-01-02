# Project structure

```
app/src/main/kotlin/com/whatcode/
  MainActivity.kt      the editor screen and the file explorer screen it switches with: tabs, menu, opening and saving files
  EditorTab.kt         what an open file keeps while another tab is showing
  TabStrip.kt          the tab bar
  EditorStatus.kt      the status bar
  AutoIndentFilter.kt  copies the indentation onto a new line
  ErrorLog.kt          writes down failures that must not stop the app
  CrashReport.kt       catches a crash and, on Android 11 and newer, a native crash or freeze from the last run, and hands the report to CrashActivity
  CrashActivity.kt     the WhatCode stopped screen with the report and Copy report, in plain system views and its own process
  editor/              the text view and what it does with text
    CodeEditText.kt      the editor view (undo, shortcuts, smart typing hooks)
    ContextActions.kt, EditorContextMenu.kt   the editor's right-click menu and which entries it has (the first is plain logic, unit tested)
    TwoFingerSwipe.kt, SwipeIndent.kt   the two-finger swipe that indents the selected lines (the first is plain logic, unit tested)
    QuickJump.kt, QuickJumpPopup.kt   the list of open tabs and symbols opened from the status bar (the first is plain logic, unit tested)
    TypingLogic.kt       auto-closing brackets and smart indentation (plain logic, unit tested)
    EditorTuning.kt      the limits and lists set on the Editor advanced page
    IndentDefault.kt     the indentation chosen for files that show no pattern (plain logic, unit tested)
    BracketMatch.kt      the bracket next to the cursor and its partner, for the highlight (plain logic, unit tested)
    TagMatch.kt          closing tags, renaming a tag pair and the pair to highlight in HTML, XML and SVG (plain logic, unit tested)
    AttributeQuotes.kt   the quotes of attribute values in HTML, XML and SVG (plain logic, unit tested)
    MatchJump.kt         where the "jump to matching" key goes, for tags and brackets (plain logic, unit tested)
    MarkupElements.kt    where the elements of HTML, XML and SVG start and end (plain logic, unit tested)
    SelectionExpander.kt the steps of the "expand selection" key, with the ones a language server gives (plain logic, unit tested)
    SelectionCount.kt    how much is selected, for the status bar (plain logic, unit tested)
    TagWrap.kt           wrapping in a tag and removing the tag around the cursor (plain logic, unit tested)
    Highlighter.kt       syntax highlighting and the language list
    Lang.kt              a language the editor knows
    highlight/           the language list and the scanners that find what to color
    LineIndex.kt         where every line starts, kept in step with the text (plain logic, unit tested)
    DirtyRange.kt        the one stretch of text a run of edits changed (plain logic, unit tested)
    LongLines.kt         finds lines too long to color or wrap (plain logic, unit tested)
    EditorColouring.kt   colors the text: a short file whole, a longer one only around what shows
    EditorDecorations.kt finds color codes and web links in the visible text (plain logic, unit tested)
    PluginMarksLayer.kt  the colors, marks and notes plugins draw on the open file
    EditorHooks.kt       tells the language server side about taps, scrolling, the cursor and typing
    LineGutter.kt        draws the line numbers
    WhitespacePainter.kt draws the marks for spaces and tabs
    ViewClip.kt          the part of the editor that is on screen
    EditOps.kt           line tools: duplicate, move, join, comment, indent (plain logic, unit tested)
    EditHistory.kt       undo and redo steps and when edits join into one step (plain logic, unit tested)
    LineCounter.kt       line and column for the status bar without counting a big file each time
    LineNumbers.kt       which rows the line number gutter numbers and how wide it is (plain logic, unit tested)
    EditorAppearance.kt  puts the font, colors, margins and line numbers on the editor
    SyntaxScheme.kt      the syntax colors of a theme
    LineTools.kt         sort, reverse and de-duplicate lines, change case, swap characters (plain logic, unit tested)
    TextConvert.kt       converts indentation and line endings (plain logic, unit tested)
    TextTools.kt         the list of the text tools and what each one does (plain logic, unit tested)
    TextToolRunner.kt    the Text tools menu, and running a tool on the editor
    JsonFormat.kt        formatting and minifying JSON, token by token (plain logic, unit tested)
    snippets/            snippets: the built-in ones, reading a body's tab stops, finding the word before the
                         cursor, the person's own snippets and their file, Emmet abbreviations for HTML, XML,
                         JSX and CSS (plain logic, unit tested), the hint above the cursor, and the
                         Tab and Snip key handling in the editor
    multi/               several cursors: the rules for editing in many places at once (plain logic, unit tested)
                         and the cursors' drawing and keys in the editor
    completion/          word completion: finding the words that start with what was typed (plain logic, unit
                         tested), the list under the cursor and when it is shown
    IndentGuides.kt      where the indent guides go (plain logic, unit tested)
    GuidePainter.kt      draws the indent guides and the column ruler
    LineEndings.kt       LF, CRLF or mixed line endings for the status bar (plain logic, unit tested)
    TrimWhitespace.kt    trims the ends of lines when saving, keeping every line ending (plain logic, unit tested)
    WhitespaceMarks.kt   which spaces and tabs get a mark (plain logic, unit tested)
    SemanticLayer.kt     the colors a language server gives to names, put on the text over the highlighter's own (they move with the typing and never change the text)
    InlayLayer.kt        the types and parameter names a language server gives, drawn faintly after the end of their lines (they move with the typing and never change the text)
    LensLayer.kt         the code lens a language server gives (`3 references`, `Run test`), drawn as tappable words after the end of their lines and after the hints (they move with the typing and never change the text)
    FindBar.kt           find and replace
    BreakpointGutter.kt  breakpoint dots and current-line highlight in the editor gutter
    Folds.kt, FoldRegions.kt   code folding: the blocks that are folded, and where blocks can fold
    SymbolDialog.kt      Go to symbol: the list of the file's symbols with a filter box
    ReviewLayer.kt       proposed changes shown in the text, removed lines and added lines
    BackgroundEdit.kt    changes to a file that is not on screen, recorded so undo takes them back
    LineDiff.kt          line-by-line comparison of two versions of a file (plain logic, unit tested)
    Outline.kt           the symbols of a file, for Go to symbol and the current scope
    Bookmarks.kt, JumpHistory.kt   bookmarked lines, and Back and forward between places
    PreviewActivity.kt, PreviewLogic.kt   the Markdown, HTML and SVG preview
  lsp/                 language servers: the client for the protocol (JSON, messages, a connection over a TCP socket or over pipes, the client and the manager that keeps one connection for each server), the catalog of servers and how each is installed and started, the installer, the scheduler that starts a server only when a file and a project need it within a limit, the saved choices, the problem marks and Problems panel (Problems, ProblemAssist), the filter box for long lists (FilterList, ListFilter), semantic colors (SemanticTokens reads a server's numbers into stretches of text and keeps them up to date from its changes; LspSemantic asks for them and LspLink is what such small controllers use of the editor's side), inlay hints (InlayHints keeps them in place while you type and works out what is written for each; LspInlay asks for them), code lens (CodeLenses keeps the lenses in place while you type, says which are still to be filled in, what is written for each and what a tap does; LspLens asks for them and for their words), symbols in the project (WorkspaceSymbols joins the answers of the servers and puts them in order; ProjectSymbols is the search box and its list), call and type hierarchy (Hierarchy has the entries, the tree that grows as it is opened and its guards against loops and depth; HierarchyView is the screen), the steps a server gives the "expand selection" key (SelectionRanges turns its answer into offsets; LspSelection keeps them ready for the key), the blocks a server says can fold (FoldingRanges turns its answer into the blocks the editor folds and puts them beside its own; LspFolding asks for them), the path to the cursor from a server's outline (Breadcrumbs works out which names hold an offset and keeps them in place while you type; LspBreadcrumbs asks for them), links in the text (DocumentLinks places the links a server found, keeps them in place while you type, finds the one under a tap and says where it leads; LspDocumentLinks asks for them), the card that says which servers serve a file and what each can do (ServerOverview), the settings that tell a server to send hints and lenses (ServerQuirks), routed local/remote servers (RoutedServers), and the editor's side of it (LspEditor); plain logic is unit tested
  palette/             command palette: searching all editor, app and Settings actions with recent items first (AppCommands, Command, CommandPalette, CommandSearch, FuzzyMatch, SettingsPages)
  tasks/               project tasks (`whatcode.tasks.json`): running tasks in the terminal or background and built-in/custom problem matchers feeding into Problems (TasksFile, TaskRunner, TaskController, TaskProblems, ProblemMatching, OutputLines, TaskWords)
  db/                  the SQLite database viewer: its rules (SqliteRules, plain logic, unit tested), the open database (SqliteStore) and the screen (SqliteViewerActivity)
  api/                 the API tester: requests and GraphQL (ApiRequest, GraphqlSchema, JsonText), saved data (ApiStore), cURL and Postman import (ApiImport), all unit tested, and the screen (ApiTesterActivity)
  schema/              the SQL schema editor: the model, the SQL it writes and reads (SchemaModel, SchemaSql, SchemaParser; unit tested), SQLite and server connections (SchemaTargets), the diagram and the screen
  debug/               debugging via Debug Adapter Protocol for Python (`debugpy`) and Node.js (`js-debug`): breakpoints, step bar, call stack, variables and watches (Breakpoints, DapConnection, DapSession, DebugAdapter, DebugBar, DebugController, DebugDetails, DebugHost)
  actions/             the Assistant section’s actions: blocks, triggers and runs, and screen control through Wireless debugging (ActionAdb, AdbClient, AdbSpake2, AdbWire, ActionPairService, ActionShellServer) or Shizuku (ActionShell); also ActionAgent, ActionBlocks, ActionCatalog, ActionDevice, ActionEditorActivity, ActionEngine, ActionEvents, ActionIdeas, ActionMath, ActionModel, ActionPhone, ActionPresets, ActionPrompt, ActionRisk, ActionRunActivity, ActionRunner, ActionScreen, ActionService, ActionSetupActivity, ActionShellText, ActionShellWatch, ActionStore, ActionSun, ActionTriggers, ActionWatch, ActionWords
  assistant/           optional assistant and agent: Assistant Bubble (Beta), circle to explain, the bubble outside the app (AssistService, PhoneActions, PhoneLaunch; Beta), the Assistant section and its to-dos, reminders and saved lists (AssistantSection, Personal, PersonalStore, PersonalTools, Reminders, TodoViews, TodoWidget, VoiceReply, Wake, WakeActivity, WakeModel, WakeService, WakeWords, ShareActivity, PersonalBackup, PersonalTransferActivity), permissions and sandboxed tools (Agent, AgentRun, AgentScreen, AgentCards, AgentMenus, AgentVoice, AppTools, Assistant, AssistantClient, AssistantSettings, Cards, Chat, ChatLog, ChatStore, ChatViews, Clip, CodeSpeechFormatter, Confirmations, ContextCollector, Dictation, EditorAssistant, Engine, HelpPages, InlineCompletion, InlineSuggest, LocalServers, LockGate, ModelAdvice, ModelList, ModelPicker, Motion, OrbView, Overlay, PendingChangeSet, Permissions, ProjectFiles, Prompts, Protocol, Questions, QuickReply, ReviewBar, ReviewController, Risk, Sandbox, Screen, SmartLinks, SmartOpen, Speech, SubAgent, Transcript, Waiting, WebTester, AgentConfig, AgentService, AssistPanel, ChatMemory, ChatScrollView, Checkpoints, CodeCheck, HelperLog, HelperViews, Jobs, MarkdownView, Mcp, Mend, PlanMode, ProjectServers, Replies, ScreenText, Speaker, UiFix)
  hosting/             GitHub and GitLab pull/merge requests and commit CI checks with Keystore host-locked tokens (GitHubApi, GitLabApi, HostApi, HostAndroid, HostRemote, HostSettings, PullRequestsActivity)
  background/          keeps terminal sessions, preview servers and long jobs alive in the background and recovers stopped sessions (BackgroundKeeper, BackgroundLogic, BackgroundRecovery, BackgroundService, BackgroundState)
  adaptive/            wide-screen docked sidebar and hardware keyboard shortcuts (AdaptiveLayout, Chord, HardwareKeys, HardwareShortcuts, SavedWidths, SidebarDock, WindowSize)
  accessibility/       48dp touch targets, modal focus and screen reader support for editor, gutter actions, tabs and terminal (AccessibilityText, EditorAccessibility, Modal, TouchTargets, WhatCodeApp)
  diagnostics/         Share diagnostics report combining error log and environment check with redaction (Diagnostics, DiagnosticsRedactor, DiagnosticsReport)
  plugins/             plugins: the manifest and permissions, installing with its review screen and storage (the folder itself), the sandboxed script engine and its limits (runtime/), the API plugins call (api/, data/), their panels, screens and status items (ui/), installing from GitHub and updates (web/), developer mode (dev/) and search, ratings and reviews of the public list (registry/)
  processes/           the list of what the app runs, with the rules for stopping each (plain logic, unit tested)
  keys/                the extra keys above the keyboard
    KeyBar.kt            the key rows
    KeyCommands.kt       actions mapped to extra keys
    KeyEditor.kt         the saved key layout and the quick key dialogs
    KeyEditorActivity.kt the Key Editor page
  explorer/            the file explorer
    FileExplorer.kt      the file explorer screen: the path, the list, opening a file in the editor, the row menu, Find file
    Sidebar.kt           the sliding file browser
    FilesPanel.kt        the sidebar's file list
    SearchPanel.kt       the sidebar's search and replace panel
    SearchResultRow.kt   a file or match row in the sidebar's search results
    ExplorerRows.kt      the rows of the explorer's list
    TreeRow.kt           the tree style's row divider and open/close arrow
    PlacesPopup.kt       the list that drops from a folder's name
    OtherPlaces.kt       the phone, Termux and server entries of that list, for moving between the file screens
    GitPanel.kt          the sidebar's Git panel: connecting, installing git, the changes and committing
    NewProject.kt        asking for a name, then making and opening a new project
    ProjectsActivity.kt  lists all projects in WhatCodeProjects with Open, Export ZIP, Share, Rename, Copy path and Delete
    RunPanel.kt          the sidebar's Run, Tasks and Debug panel
    RegistryPanel.kt     the sidebar's Find plugins panel
    PluginPanelView.kt   the sidebar's view of a plugin's panel
    ExplorerEmptyView.kt the words and button shown when there is nothing to list
    ExplorerAddButton.kt the + button
    ExplorerOptionsPanel.kt the View and Sort options
    NameDialog.kt, NewFileDialog.kt, PropertiesDialog.kt   file dialogs
    FindFileDialog.kt    Find file
    ExplorerOptions.kt   how the explorer lists things (layout, what rows show, hidden files, order), saved for the next start
    StorageRoots.kt, TrashRoots.kt   storage roots and Trash folders (one on each storage volume, and the app's own as the fallback)
    ExplorerSettings.kt  where the explorer starts, how it moves between folders and what taps do
    PullToRefresh.kt     pull the list down to read the folder again
    FileIcons.kt         file type icons and colors
    logic/               the explorer's rules, all plain logic and unit tested
      ExplorerPaths.kt     path rules: the path bar, going up, where a renamed path goes
      ExplorerSort.kt      the order of the explorer's list and the short size label
      ExplorerTree.kt      the rows of the tree style: open folders followed by what is in them
      ExplorerFormat.kt    the dates, item counts and names shown in the explorer's rows
      ExplorerAccess.kt    which folders need the access to all files
      ExplorerFind.kt      Find file in the explorer: names below a folder
      ExplorerTrash.kt     the Trash: moving in, listing, restoring and emptying, with a crash-safe index
  search/              search and replace in files: Find file, include/exclude globs, per-file/line preview checkboxes and single-step undo (FileSearch, FindLogic, PathFilter, ReplaceFile, ReplaceFlow, ReplaceLogic, ReplaceMessages, ReplacePreviewDialog, ReplaceRunner, ReplaceSection, ReplaceSelection, ReplaceUndoStore, SearchLogic, Stamp, StoppableText)
  files/               files, folders and what was open; `transfer/` copies and moves between the phone, Termux and servers (unit tested)
    Workspace.kt         the open folder, on the phone, in Termux or on a server, and its file list
    FolderSource.kt      where the open folder is and how it is written down, and the addresses of the files in it (plain logic, unit tested)
    Projects.kt          making, listing and ZIP-exporting project folders (plain logic, unit tested)
    FileOps.kt           new file and folder, rename, delete, copy and move, and the rules for names (plain logic, unit tested)
    JobProgress.kt, JobSpeed.kt   how far a copy, move, delete, Trash, compress or extract has got and its speed (plain logic, unit tested)
    IoPlan.kt            when opening or saving runs off the main thread, and how its progress is worded (plain logic)
    TextFile.kt, TextEncoding.kt   reads and writes file text without changing any line ending, and encoding conversion (plain logic, unit tested)
    CrashRecovery.kt     unsaved buffer recovery after a crash
    SharedFiles.kt       hands files, read only, to the app picked in Open with or Share
    DocumentIo.kt        reads and writes the opened documents by address
    PickedFile.kt        checks the address a file picker gave back before it is opened
    StorageAccess.kt     the access to all files: whether it is given, and the settings page for it
    SessionStore.kt      remembers the open files for the next start
    SessionPlan.kt       how the remembered tabs are brought back, the Termux and server ones last (plain logic, unit tested)
    PinnedTabs.kt        the order of pinned tabs and what a bulk close may take (plain logic, unit tested)
  run/                 `.http` and `.rest` files (HttpFileParser, HttpRunner, HttpShown, HttpPanel, HttpController); Share on LAN and its QR code (LanShare, LanShareActivity, QrCode); Run and the web view: what to run, the page server, the web view screen, and the console (the script sent into the page, results as rows that open, the log and the history of typed lines; plain logic is unit tested)
  terminal/            the terminal: the emulator (plain logic, unit tested), its view, tabs and quick panel, the built-in Alpine Linux setup (BuiltinEnv, TarExtractor, Proot), ending a program with everything it started (ProcessTree), the environment check (EnvCheck), the optional Termux bridge (TermuxBridge), the server connection and the messages of its file view (plain logic, unit tested)
  git/                 Git: the built-in Eclipse JGit backend (NativeGitBackend), the client, the parsers, diffs, hunk patches, conflicts, the commit graph and history editing (NativeRebase, RebasePlan; unit tested), the diff, conflict, rebase and Git screens, and the editor's change bars
  remote/              remote files: the saved connections and keys (plain logic, unit tested), the FTP, FTPS and SFTP clients, the SSH shell, remote language servers over SSH (`RemoteLsp`, `RemoteDevSettings`, `SshExec`, `RemoteServerSet`), the Keystore lock, the Remote files screen and what it hands to the editor
  setup/               first-time setup: its pages and what each tool needs (SetupFlow; plain logic, unit tested) and the screen
  tools/               which tools are on, their order, the start screen and the side bar's buttons (ToolList) and the screens Back returns to (ScreenHistory), both plain logic, unit tested, what a change stops or restarts (Tools), each tool's name, icon and screen (ToolInfo) and the side bar of tools with screens of their own (ToolFrame)
  termuxfiles/         the Termux files screen (its file actions in TermuxFileActions) and the rules behind it (paths, what a file's bytes are, the row menu, changing things, the Trash; plain logic, unit tested)
  apk/                 APK metadata/signature inspector, archive readers and writer (zip, 7z, tar and more; RAR is read only, and unlocked by RarUnlock when it has a password, with the unlocked copy kept by JoinCache), the Create archive and password boxes, binary XML decoder, build output locator, hex viewer
  bigfile/             streaming large-file viewer, sparse line index, search, piece-table overlay editing, atomic save
  settings/            the Settings screens and the saved choices
    SettingsActivity.kt  the settings hub (every settings screen is built on ui/SettingsPage.kt)
    ToolsActivity.kt     Settings > Tools: switch tools on or off, order them and arrange the editor's side bar
    SettingsHubPage.kt   a settings page that lists other pages (the hub, File explorer, Code editor)
    SettingsIndex.kt     what the Search settings box finds, by page name and words about what is on it (plain logic, unit tested)
    SettingsRows.kt      every single setting with its page, for the same search box
    CodeEditorSettingsActivity.kt   Settings > Tools > Code editor: links to the editor's settings pages
    explorer/            Settings > Tools > File explorer and its pages (View, Sorting, Start and navigation, Taps, Safety, Row menu, Archives and APKs)
    sync/                Settings sync engine and SAF folder/file targets (SafTarget, SettingsSync, SyncEngine, SyncPlan, SyncSettings)
    AppearanceActivity.kt, ThemesActivity.kt, ThemeEditActivity.kt, UserThemes.kt, SyntaxColorsActivity.kt, TypingActivity.kt, NavigationActivity.kt, BarsActivity.kt, TabsActivity.kt, LayoutActivity.kt, FilesRecoveryActivity.kt, WebViewSettingsActivity.kt, TextToolsActivity.kt, CompletionActivity.kt, MultiCursorActivity.kt, SnippetsActivity.kt (and SnippetEditDialog.kt), AutosaveActivity.kt, LargeFileActivity.kt
    RemoteActivity.kt    Settings > Tools > Remote connections: add, edit, test and delete connections, and the SSH keys
    RemoteServersActivity.kt   Settings > Tools > Remote connections > Language servers on a server: enable remote LSPs per SSH connection
    LspActivity.kt       Settings > Tools > Language servers: the servers on this phone, the limits, custom servers, and a switch and an address for each remote language
    LspServerActivity.kt one server's page: install, update and remove with a progress bar, startup timeout, initialization options and feature switches
    PluginsActivity.kt   Settings > Tools > Plugins: the installed plugins and the public list to explore
    DebuggersActivity.kt Settings > Runtime and tools > Debuggers: install, check and remove Python and Node.js debug adapters
    GitSettingsActivity.kt   Settings > Tools > Git: pull, diff and change bar choices
    GitHostingActivity.kt   Settings > Tools > GitHub and GitLab: switch, GitLab host and Keystore-locked tokens
    ScreenControlActivity.kt   Settings > Tools > Screen control: set up, check and turn off what actions use to control the screen
    AssistantActivity.kt Settings > Tools > Assistant: switch, service address, model, context limit and API key
    ProcessesActivity.kt Settings > Runtime and tools > Processes: everything the app runs, with stop, restart and logs
    EnvCheckActivity.kt  Settings > Tools > Terminal > Environment check: whether the built-in Linux can run its programs
    TerminalActivity.kt  Settings > Tools > Terminal, with TerminalSettings.kt (the saved choices, plain logic, unit tested)
    BackupActivity.kt    the Import and export page
    SettingsSyncActivity.kt   Settings > Settings sync: sync folder/file target, status, manual sync and conflict resolution
    DiagnosticsActivity.kt    Settings > Share diagnostics: previews and shares the redacted diagnostics report
    AdvancedEditorActivity.kt   Settings > Tools > Code editor > Editor advanced, with TuningSettings.kt (the saved choices)
    SettingsBackup.kt    what a settings backup holds and how it is read and checked (plain logic, unit tested)
    BackupZip.kt         the zip file of a backup: the settings and what each plugin saved
    SettingsBackupStore.kt   reads and writes the saved settings for a backup
    EditorSettings.kt, Autosave.kt, AppearanceSettings.kt, LargeFileSettings.kt, ApkSettings.kt   the saved choices
    Tweaks.kt, TweakSettings.kt   the advanced numbers, switches and choices, and how they are saved
    SettingsGlyphs.kt    the small pictures on the settings rows
  update/              in-app updates and the About page
    Updater.kt           reads GitHub releases and downloads builds
    ApkAsset.kt          picks the release's APK for the phone's processor, or the universal one
    UpdateController.kt, UpdateAppActivity.kt, ReleaseActivity.kt, Receivers.kt
    Markdown.kt          shows release notes
  ui/                  shared look
    AppTheme.kt          colors, light/dark mode and drawing helpers
    BusyDialog.kt        the progress box for a job that runs in the background: file name, bar, Cancel and Hide
    ThemedPopup.kt       pop-up menus drawn in the current theme's colors
    RightClick.kt        a mouse or touchpad right click on a view
    Accents.kt, Contrast.kt   accent colors and the readability checks
    BuiltInThemes.kt     the full themes that come with the app
    ThemeColors.kt       the screen colors a theme changes, kept readable (plain logic, unit tested)
    ThemeFile.kt         the JSON of themes a person adds (plain logic, unit tested)
    Badges.kt            small accent marks after a label
    Loading.kt           the small turning circle
    LayoutMotion.kt      animates layout changes such as a pane opening
    CappedScrollView.kt  a scrolling box that grows up to a height
    PluginAccent.kt      a plugin's accent color, adjusted to stay readable (plain logic, unit tested)
    PluginTile.kt        the lettered tile that stands for a plugin in a list
    Icons.kt             the drawn icons
    UiText.kt            finds the string resource for text that is written in English in the code
app/src/main/res/        Android resources, including UI strings (`values/strings*.xml`) and supported locales (`xml/locales_config.xml`)
app/src/test/            unit tests, in the same folders as the code they test
terminal-server/       the small Go server that runs in the built-in Linux or in Termux and serves the shells, the file view, git, and the jobs (language servers and installs run without a terminal); `main.go` and `server.go` check each request and hand it to a package in `internal/` (`ws`, `shell`, `fsview`, `gitview`, `jobs`, and `wire` and `wstest` shared by them and their tests) (built by scripts/build-terminal-server.sh into the app's assets)
docs/                  user documentation, shown on the website and readable here (sections: basics, editing, running code, online tools, the app, plugins, reference)
plugin-sdk/            the whatcode-plugin-sdk npm package (MIT): whatcode.d.ts, the types of the plugin API, the template that Load as plugin starts from, and CHANGELOG.md
js-engine/             the script engine that plugins run in: QuickJS, its bridge to the app (built by scripts/build-js-engine.sh)
rar/                   the RAR reader: the bridge from the app to libarchive (built by scripts/build-rar.sh)
third_party/           the sources of proot, talloc and libandroid-shmem (built by scripts/build-proot.sh) and of libarchive's RAR readers
fdroid/                the F-Droid recipe
site/                  React website (Vite): downloads, docs, Forums, Plugins and Source
.github/               workflows: nightly.yml (every push to nightly), release.yml (stable, manual),
                       site.yml, codeql.yml (code scanning), tests.yml, pull_request_template.md,
                       and the shared build-apk action
scripts/release-notes.py   turns RELEASE_NOTES.md into the release description
RELEASE_NOTES.md       the notes for the next stable release, written by hand
RELEASING.md           how releases, signing keys and the site are set up
VERSION                base version for builds
```
