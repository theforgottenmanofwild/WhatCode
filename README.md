# WhatCode

A lightweight dev tool app for Android with a file explorer, a code editor and a terminal, written in Kotlin.

- **File explorer**: browse your phone's folders; bookmarks, recent files, instant Trash with Undo, progress boxes with Hide, archives (zip, 7z, tar and more) you can make with levels, passwords and volumes and open with a password, extract that asks only when a name clashes, file templates, per-folder sorting, and customizable settings.
- **Code editor**: tabs, split view, syntax highlighting for more than 70 languages, code folding, multi-cursor, word completion, language servers that the app installs and runs itself, or connects to (errors, suggestions, hover, semantic colors, inlay hints, code lens, go to definition, a search for symbols in the whole project, call and type hierarchy, smarter expand selection, folding blocks, breadcrumbs, links in the text, format and rename), snippets, Emmet abbreviations (nesting, grouping, numbering, lorem, JSX, CSS shortcuts), encoding switcher, crash recovery, diff view, live Markdown/HTML/SVG preview, customizable key rows, command palette (`Ctrl+Shift+P` or top-bar icon), search and replace in files (include/exclude globs, per-file and per-line preview checkboxes, single-step undo), debugging via Debug Adapter Protocol for Python and Node.js (line breakpoints, step bar, call stack, variables and watches), project tasks (`whatcode.tasks.json` with built-in and custom problem matchers feeding into the Problems list), optional AI assistant (explain selected code, help with problems and draft commit messages, previewing everything before sending), wide-screen docked sidebar, hardware keyboard shortcuts, advanced settings for its waits and limits, and accessibility support (48dp touch targets and screen reader support for the editor, gutter actions, tabs and terminal).
- **Run and web view**: run a file or project and see its page in a built-in web view, with a console that shows the page's messages and runs JavaScript you type, results that open when tapped, and a history of your lines.
- **Terminal**: a built-in Alpine Linux terminal right inside WhatCode (downloaded on first use, no Termux required), as a screen and as a quick panel under the editor, with tabs, a native emulator (colors, mouse, full-screen programs) and background execution (**Keep running in the background**) for terminal sessions, preview servers and long jobs with restart recovery if stopped. Termux remains available as an optional backend in Settings.
- **Remote files**: browse, edit and save files on FTP, FTPS and SFTP servers, upload, download, rename and delete, any server folder opened as the editor's folder with its files in the sidebar tree, their tabs brought back after a restart, an SSH shell in the terminal screen (**Terminal on \<connection\>**), remote language servers over SSH configured per connection, and saved connections with SSH keys made or imported in the app, passwords and keys locked with the Android Keystore and left out of backups.
- **Git**: a sidebar panel and screens for the opened folder, powered by a built-in native Git engine (Eclipse JGit) that works immediately with no external setup: stage, commit, amend, push, pull and fetch, a commit graph, branches, stashes, tags, remotes, the reflog, blame, diffs you can stage by hunk (lines under each other or side by side), a conflict resolver, change bars in the editor, and GitHub and GitLab pull/merge requests and commit CI status checks with Keystore host-locked tokens.
- **Termux files**: browse and fully manage the files and folders inside Termux from a screen of its own, over the same local connection as the terminal: open files in the editor and save them back (with a check for changes made in Termux), open a folder as the editor's folder, make, rename, copy, move, delete, Trash and restore, with the file explorer's row menu and selecting.
- **APK & binary tools**: inspect APK signatures, permissions, ABIs and versions, install APKs, browse the contents of APKs and archives with binary XML decoding, and view any file in the hex viewer.
- **Large files**: progressive syntax highlighting, large-file mode thresholds, and a streaming large-file viewer with search, tailing, and piece-table editing.
- **Plugins**: add commands, panels, key row buttons, themes, tasks and language servers written in JavaScript, each in a sandbox and each limited to the permissions you reviewed before installing it (see [Plugins](#plugins)).
- **Settings sync & diagnostics**: keep settings in sync via a chosen folder or file with conflict prompts (**Settings > Settings sync**), and share a redacted diagnostics report combining the error log and environment check (**Settings > Share diagnostics**). If the app crashes or stops responding, a **WhatCode stopped** screen shows the report with a **Copy report** button.

Builds and documentation are on the project website (`site/`): a **stable**
release published by hand, and a **nightly** build from every commit to `main`. The in-app updater follows the installed
channel unless you choose the other one.

## Plugins
Plugins add commands, panels, screens, key row buttons, status items, themes, syntax colors, snippets, tasks and
language servers. They run in a sandboxed script engine with limits on time and memory, and each one can only do what
the permissions you have seen on its review screen allow.

- **Find and install**: open the Plugins screen from the sidebar or **Settings > Tools > Plugins** and search the public
  list, or give a GitHub repository, a zip address, a zip file or an install link. Nothing is installed until you have
  read what the plugin asks for and pressed **Install**.
- **Versions and updates**: pick a release or go back to an older one. A plugin updates by itself only when the new
  version asks for nothing more.
- **Permissions you can read**: a plugin asks for each permission with a reason, strong ones carry a warning and ask
  again on first use, optional ones have a switch, and running a command or pushing with Git asks every time.
- **Write your own**: developer mode loads a plugin straight from a folder, reads it again when you save a file, and
  starts you off with a template and TypeScript definitions of the API.
  On a computer, the same files are in the
  [whatcode-plugin-sdk](https://www.npmjs.com/package/whatcode-plugin-sdk) package on npm (`plugin-sdk/`, MIT license).

The documentation has a section on plugins: [using them](docs/06-plugins/01-using-plugins.md),
[their permissions](docs/06-plugins/02-plugin-permissions.md),
[finding and updating them](docs/06-plugins/03-finding-and-updating-plugins.md),
[writing one](docs/06-plugins/04-writing-plugins.md), [the `plugin.json` file](docs/06-plugins/05-plugin-manifest.md)
and [the API](docs/06-plugins/06-plugin-api.md).

The [Plugins page](https://theforgottenmanofwild.github.io/WhatCode/plugins) on the website lists the public plugins,
with search and tags, permissions, each plugin's readme, changelog, contributors and versions, and a button that opens the review in the app. The list itself is kept in
[whatcode-plugins](https://github.com/theforgottenmanofwild/whatcode-plugins); the website picks up changes within
about six hours.

## Community
Questions, ideas and help: join the [Discord server](https://discord.gg/bJxwDj492x).
WhatCode doesn't accept outside contributions. See [CONTRIBUTING.md](CONTRIBUTING.md).

## Structure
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
    TypingLogic.kt       auto-closing brackets and smart indentation (plain logic, unit tested)
    EditorTuning.kt      the limits and lists set on the Editor advanced page
    IndentDefault.kt     the indentation chosen for files that show no pattern (plain logic, unit tested)
    BracketMatch.kt      the bracket next to the cursor and its partner, for the highlight (plain logic, unit tested)
    TagMatch.kt          closing tags, renaming a tag pair and the pair to highlight in HTML, XML and SVG (plain logic, unit tested)
    AttributeQuotes.kt   the quotes of attribute values in HTML, XML and SVG (plain logic, unit tested)
    MatchJump.kt         where the "jump to matching" key goes, for tags and brackets (plain logic, unit tested)
    MarkupElements.kt    where the elements of HTML, XML and SVG start and end (plain logic, unit tested)
    SelectionExpander.kt the steps of the "expand selection" key, with the ones a language server gives (plain logic, unit tested)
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
    BackgroundEdit.kt    changes to a file that is not on screen, recorded so undo takes them back
    LineDiff.kt          line-by-line comparison of two versions of a file (plain logic, unit tested)
    Outline.kt           the symbols of a file, for Go to symbol and the current scope
    Bookmarks.kt, JumpHistory.kt   bookmarked lines, and Back and forward between places
    PreviewActivity.kt, PreviewLogic.kt   the Markdown, HTML and SVG preview
  lsp/                 language servers: the client for the protocol (JSON, messages, a connection over a TCP socket or over pipes, the client and the manager that keeps one connection for each server), the catalog of servers and how each is installed and started, the installer, the scheduler that starts a server only when a file and a project need it within a limit, the saved choices, the problem marks and Problems panel (Problems, ProblemAssist), the filter box for long lists (FilterList, ListFilter), semantic colors (SemanticTokens reads a server's numbers into stretches of text and keeps them up to date from its changes; LspSemantic asks for them and LspLink is what such small controllers use of the editor's side), inlay hints (InlayHints keeps them in place while you type and works out what is written for each; LspInlay asks for them), code lens (CodeLenses keeps the lenses in place while you type, says which are still to be filled in, what is written for each and what a tap does; LspLens asks for them and for their words), symbols in the project (WorkspaceSymbols joins the answers of the servers and puts them in order; ProjectSymbols is the search box and its list), call and type hierarchy (Hierarchy has the entries, the tree that grows as it is opened and its guards against loops and depth; HierarchyView is the screen), the steps a server gives the "expand selection" key (SelectionRanges turns its answer into offsets; LspSelection keeps them ready for the key), the blocks a server says can fold (FoldingRanges turns its answer into the blocks the editor folds and puts them beside its own; LspFolding asks for them), the path to the cursor from a server's outline (Breadcrumbs works out which names hold an offset and keeps them in place while you type; LspBreadcrumbs asks for them), links in the text (DocumentLinks places the links a server found, keeps them in place while you type, finds the one under a tap and says where it leads; LspDocumentLinks asks for them), the card that says which servers serve a file and what each can do (ServerOverview), the settings that tell a server to send hints and lenses (ServerQuirks), routed local/remote servers (RoutedServers), and the editor's side of it (LspEditor); plain logic is unit tested
  palette/             command palette: searching all editor, app and Settings actions with recent items first (AppCommands, Command, CommandPalette, CommandSearch, FuzzyMatch, SettingsPages)
  tasks/               project tasks (`whatcode.tasks.json`): running tasks in the terminal or background and built-in/custom problem matchers feeding into Problems (TasksFile, TaskRunner, TaskController, TaskProblems, ProblemMatching, OutputLines, TaskWords)
  debug/               debugging via Debug Adapter Protocol for Python (`debugpy`) and Node.js (`js-debug`): breakpoints, step bar, call stack, variables and watches (Breakpoints, DapConnection, DapSession, DebugAdapter, DebugBar, DebugController, DebugDetails, DebugHost)
  assistant/           optional AI assistant to explain selected code, help with problems and draft commit messages with preview before sending (AssistantClient, AssistantRunner, AssistantSettings, Chat, Clip, EditorAssistant, Prompts)
  hosting/             GitHub and GitLab pull/merge requests and commit CI checks with Keystore host-locked tokens (GitHubApi, GitLabApi, HostApi, HostAndroid, HostRemote, HostSettings, PullRequestsActivity)
  background/          keeps terminal sessions, preview servers and long jobs alive in the background and recovers stopped sessions (BackgroundKeeper, BackgroundLogic, BackgroundRecovery, BackgroundService, BackgroundState)
  adaptive/            wide-screen docked sidebar and hardware keyboard shortcuts (AdaptiveLayout, Chord, HardwareKeys, HardwareShortcuts, SavedWidths, SidebarDock, WindowSize)
  accessibility/       48dp touch targets, modal focus and screen reader support for editor, gutter actions, tabs and terminal (AccessibilityText, EditorAccessibility, Modal, TouchTargets, WhatCodeApp)
  diagnostics/         Share diagnostics report combining error log and environment check with redaction (Diagnostics, DiagnosticsRedactor, DiagnosticsReport)
  plugins/             plugins: the manifest and permissions, installing with its review screen and storage (the folder itself), the sandboxed script engine and its limits (runtime/), the API plugins call (api/, data/), their panels, screens and status items (ui/), installing from GitHub and updates (web/), developer mode (dev/) and search in the public list (registry/)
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
    GitPanel.kt          the sidebar's Git panel: connecting, installing git, the changes and committing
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
      ExplorerFormat.kt    the dates, item counts and names shown in the explorer's rows
      ExplorerAccess.kt    which folders need the access to all files
      ExplorerFind.kt      Find file in the explorer: names below a folder
      ExplorerTrash.kt     the Trash: moving in, listing, restoring and emptying, with a crash-safe index
  search/              search and replace in files: Find file, include/exclude globs, per-file/line preview checkboxes and single-step undo (FileSearch, FindLogic, PathFilter, ReplaceFile, ReplaceFlow, ReplaceLogic, ReplaceMessages, ReplacePreviewDialog, ReplaceRunner, ReplaceSection, ReplaceSelection, ReplaceUndoStore, SearchLogic, Stamp, StoppableText)
  files/               files, folders and what was open
    Workspace.kt         the open folder, on the phone, in Termux or on a server, and its file list
    FolderSource.kt      where the open folder is and how it is written down, and the addresses of the files in it (plain logic, unit tested)
    FileOps.kt           new file and folder, rename, delete, copy and move, and the rules for names (plain logic, unit tested)
    JobProgress.kt, JobSpeed.kt   how far a copy, move, delete, Trash, compress or extract has got and its speed (plain logic, unit tested)
    IoPlan.kt            when opening or saving runs off the main thread, and how its progress is worded (plain logic)
    TextFile.kt, TextEncoding.kt   reads and writes file text without changing any line ending, and encoding conversion (plain logic, unit tested)
    CrashRecovery.kt     unsaved buffer recovery after a crash
    SharedFiles.kt       hands files, read only, to the app picked in Open with or Share
    DocumentIo.kt        reads and writes the opened documents by address
    StorageAccess.kt     the access to all files: whether it is given, and the settings page for it
    SessionStore.kt      remembers the open files for the next start
    SessionPlan.kt       how the remembered tabs are brought back, the Termux and server ones last (plain logic, unit tested)
  run/                 Run and the web view: what to run, the page server, the web view screen, and the console (the script sent into the page, results as rows that open, the log and the history of typed lines; plain logic is unit tested)
  terminal/            the terminal: the emulator (plain logic, unit tested), its view, tabs and quick panel, the built-in Alpine Linux setup (BuiltinEnv, TarExtractor, Proot), the environment check (EnvCheck), the optional Termux bridge (TermuxBridge), the server connection and the messages of its file view (plain logic, unit tested)
  git/                 Git: the built-in Eclipse JGit backend (NativeGitBackend), the client, the parsers, diffs, hunk patches, conflicts and the commit graph (plain logic, unit tested), the diff, conflict and Git screens, and the editor's change bars
  remote/              remote files: the saved connections and keys (plain logic, unit tested), the FTP, FTPS and SFTP clients, the SSH shell, remote language servers over SSH (`RemoteLsp`, `RemoteDevSettings`, `SshExec`, `RemoteServerSet`), the Keystore lock, the Remote files screen and what it hands to the editor
  termuxfiles/         the Termux files screen and the rules behind it (paths, what a file's bytes are, the row menu, changing things, the Trash; plain logic, unit tested)
  apk/                 APK metadata/signature inspector, archive readers and writer (zip, 7z, tar, RAR 4 and more), the Create archive and password boxes, binary XML decoder, build output locator, hex viewer
  bigfile/             streaming large-file viewer, sparse line index, search, piece-table overlay editing, atomic save
  settings/            the Settings screens and the saved choices
    SettingsActivity.kt  the settings hub (every settings screen is built on ui/SettingsPage.kt)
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
    Accents.kt, Contrast.kt   accent colors and the readability checks
    ThemeColors.kt       the screen colors a theme changes, kept readable (plain logic, unit tested)
    ThemeFile.kt         the JSON of themes a person adds (plain logic, unit tested)
    Badges.kt            small accent marks after a label
    Loading.kt           the small turning circle
    LayoutMotion.kt      animates layout changes such as a pane opening
    CappedScrollView.kt  a scrolling box that grows up to a height
    PluginAccent.kt      a plugin's accent color, adjusted to stay readable (plain logic, unit tested)
    PluginTile.kt        the lettered tile that stands for a plugin in a list
    Icons.kt             the drawn icons
app/src/test/            unit tests, in the same folders as the code they test
terminal-server/       the small Go server that runs in the built-in Linux or in Termux and serves the shells, the file view, git, and the jobs (language servers and installs run without a terminal); `main.go` and `server.go` check each request and hand it to a package in `internal/` (`ws`, `shell`, `fsview`, `gitview`, `jobs`, and `wire` and `wstest` shared by them and their tests) (built by scripts/build-terminal-server.sh into the app's assets)
docs/                  user documentation, shown on the website and readable here (sections: basics, editing, running code, online tools, the app, plugins, reference)
plugin-sdk/            the whatcode-plugin-sdk npm package (MIT): whatcode.d.ts, the types of the plugin API, the template that Load as plugin starts from, and CHANGELOG.md
js-engine/             the script engine that plugins run in: QuickJS, its bridge to the app and the prebuilt libraries for each processor type (scripts/build-js-engine.sh)
site/                  React website (Vite): downloads, docs, Forums, Plugins and Source
.github/               workflows: nightly.yml (every push to main), release.yml (stable, manual),
                       site.yml, codeql.yml (code scanning), close-pull-requests.yml, and the shared
                       build-apk action
scripts/release-notes.py   turns RELEASE_NOTES.md into the release description
RELEASE_NOTES.md       the notes for the next stable release, written by hand
RELEASING.md           how releases, signing keys and the site are set up
VERSION                base version for builds
```

## Build
Needs JDK 17 or newer and the Android SDK (platform 35).

```sh
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # signed with a debug key unless KEYSTORE is set (see RELEASING.md)
```
Override the version with `-PversionName=1.2.3 -PversionCode=42`.
Release builds make a universal APK and one APK for each processor type. The plugin script engine is committed as
prebuilt libraries in `js-engine/prebuilt/`, so the normal build needs no C compiler; run
`scripts/build-js-engine.sh` only after changing `js-engine/`. `./gradlew test` runs the unit tests, which also
check that `plugin-sdk/whatcode.d.ts` matches the plugin API.
