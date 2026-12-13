package com.whatcode.explorer

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.assistant.AssistantRunner
import com.whatcode.assistant.CommitText
import com.whatcode.assistant.Prompts
import com.whatcode.git.GitAccess
import com.whatcode.git.GitActions
import com.whatcode.git.GitChange
import com.whatcode.git.GitCommands
import com.whatcode.git.GitConflictActivity
import com.whatcode.git.GitDiffActivity
import com.whatcode.git.GitFailure
import com.whatcode.git.GitHub
import com.whatcode.git.GitOpState
import com.whatcode.git.GitPlace
import com.whatcode.git.GitPrefs
import com.whatcode.git.GitRepo
import com.whatcode.git.GitResult
import com.whatcode.git.GitRunOptions
import com.whatcode.git.GitScreenActivity
import com.whatcode.git.GitStatus
import com.whatcode.git.GitUi
import com.whatcode.settings.TerminalSettings
import com.whatcode.terminal.TerminalHub
import com.whatcode.ui.AppTheme

/**
 * The sidebar's Git panel. It walks the person through what is missing (the connection to Termux, git itself, a
 * repository) and then shows the repository: the branch, fetch, pull and push, the commit box, and the changed files
 * in three lists (conflicts, staged, changes). A tap on a file opens its diff; the other screens (history, branches,
 * stashes, tags, remotes, reflog and settings) are one tap away at the bottom.
 */
internal class GitPanel(
    private val activity: Activity,
    private val palette: AppTheme.Palette,
    private val host: SidebarHost,
    private val close: () -> Unit,
) {
    val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 0, 0, dp(24))
    }
    private val prefs = activity.getSharedPreferences(GitPrefs.FILE, Context.MODE_PRIVATE)

    /** Counts the renders, so that a slow answer for an older render is dropped. */
    private var serial = 0

    /** The folder whose repository is on screen, or null while one of the cards before it is. */
    private var shown: String? = null

    /** Where the opened folder stands in the repository that shows. */
    private var place: GitPlace? = null

    // What the person typed or chose in the commit box survives a redraw.
    private var message = ""
    private val assistant by lazy { AssistantRunner(activity) }
    private var amend = false
    private var signoff = false

    private val installLog = StringBuilder()

    init {
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(14), 0, dp(4), 0)
        }
        bar.addView(
            TextView(activity).apply {
                text = "Git"
                setTextColor(palette.text)
                textSize = 16f
                gravity = Gravity.CENTER_VERTICAL
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
        )
        bar.addView(
            TextView(activity).apply {
                text = "\u21BB"
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(palette.text)
                contentDescription = "Refresh"
                background = AppTheme.pressable(activity, palette.surface, palette.ripple, 12f)
                setOnClickListener { render() }
            },
            LinearLayout.LayoutParams(dp(44), dp(44)),
        )
        view.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        view.addView(ScrollView(activity).apply { addView(content) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun dp(v: Int): Int = GitUi.dp(activity, v)

    private fun alive(): Boolean = !activity.isFinishing && !activity.isDestroyed

    // ------------------------------------------------------------------ small pieces

    private fun section(title: String, vararg actions: Pair<String, () -> Unit>) {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(6), dp(2))
        }
        row.addView(
            TextView(activity).apply {
                text = title
                setTextColor(palette.accent)
                textSize = 11f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                letterSpacing = 0.08f
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        for ((label, tap) in actions) {
            row.addView(
                TextView(activity).apply {
                    text = label
                    setTextColor(palette.accent)
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    background = AppTheme.pressable(activity, palette.background, palette.ripple, 10f)
                    setOnClickListener { tap() }
                },
            )
        }
        content.addView(row)
    }

    private fun noteView(text: String, color: Int = palette.muted) = TextView(activity).apply {
        this.text = text
        setTextColor(color)
        textSize = 12.5f
        setPadding(dp(14), dp(6), dp(14), dp(6))
    }

    private fun note(text: String, color: Int = palette.muted) {
        content.addView(noteView(text, color))
    }

    private fun button(label: String, primary: Boolean = false, tap: () -> Unit) {
        content.addView(
            GitUi.smallButton(activity, palette, label, primary, tap),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(14), dp(6), dp(14), dp(2))
            },
        )
    }

    private fun row(title: String, subtitle: String?, tap: () -> Unit) {
        content.addView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = AppTheme.pressable(activity, palette.background, palette.ripple, 0f)
                addView(TextView(activity).apply {
                    text = title
                    setTextColor(palette.text)
                    textSize = 15f
                })
                if (subtitle != null) {
                    addView(TextView(activity).apply {
                        text = subtitle
                        setTextColor(palette.muted)
                        textSize = 12f
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    })
                }
                setOnClickListener { tap() }
            },
        )
    }

    // ------------------------------------------------------------------ the steps before a repository

    fun render() {
        val mine = ++serial
        val path = host.gitFolder()
        if (path == null) {
            clear()
            if (host.folderOpen()) {
                note("Git can't reach the opened folder: it isn't on the phone's storage or in Termux (a cloud drive, for example). Open a folder from one of those to use Git.")
                button("Open another folder") { close(); host.explorerAction(ExplorerAction.OPEN_FOLDER) }
            } else {
                note("Open a folder to use Git. Git works on the files in that folder.")
                button("Open a folder") { close(); host.explorerAction(ExplorerAction.OPEN_FOLDER) }
            }
            return
        }
        // Git runs in the app for every folder it can open itself; only the others need the server in Termux.
        if (GitHub.client.needsServer(path)) {
            if (GitAccess.inTermux(path) && TerminalHub.settings.backend == TerminalSettings.Backend.BUILTIN) {
                termuxBackendCard(path)
                return
            }
            if (!host.terminalEnabled() || TerminalHub.currentEndpoint() == null) {
                connectCard(
                    if (GitAccess.inTermux(path)) "This folder is in Termux's own storage, so Git runs there, through the same server as the terminal. It needs to be connected first."
                    else "WhatCode can't open this folder itself (it needs All files access), so Git runs through Termux instead. It needs to be connected first.",
                )
                return
            }
        }
        // A repository that is already on screen stays while it is read again, so the list keeps its place.
        if (shown != path) {
            clear()
            note("Looking at the folder…")
        }
        GitHub.probe(path) { r ->
            if (mine != serial || !alive()) return@probe
            when (r) {
                is GitResult.Failed -> failure(r.failure)
                is GitResult.Ok -> {
                    if (!r.value.installed) installCard(r.value.canInstall) else checkRepo(path, mine)
                }
            }
        }
    }

    private fun clear() {
        shown = null
        content.removeAllViews()
    }

    private fun failure(f: GitFailure) {
        clear()
        when (f.code) {
            "offline" -> connectCard(f.words())
            "old" -> updateCard(f.words())
            else -> {
                note(f.words(), palette.text)
                button("Try again") { render() }
            }
        }
    }

    private fun connectCard(why: String) {
        clear()
        note(why)
        button("Connect to Termux", primary = true) {
            host.gitConnect(restart = false) { if (alive()) render() }
        }
    }

    /** A folder in Termux's storage, while the terminal uses the built-in Alpine, which cannot open it. */
    private fun termuxBackendCard(path: String) {
        clear()
        note("This folder is in Termux's own storage:", palette.text)
        note(path)
        note("Only Termux can open it. Switch the terminal to Termux and Git runs there, or open the folder from the phone's storage instead.")
        button("Use Termux for Git and the terminal", primary = true) {
            TerminalHub.switchBackend(TerminalSettings.Backend.TERMUX) {
                host.gitConnect(restart = false) { if (alive()) render() }
            }
        }
        button("Open another folder") { close(); host.explorerAction(ExplorerAction.OPEN_FOLDER) }
    }

    /** A server that was started by an older app keeps running while terminals are open in it. */
    private fun updateCard(why: String) {
        clear()
        note(why)
        button("Update the server", primary = true) {
            GitUi.confirm(activity, "Update the server?", "The server in Termux is started again. Programs running in terminal tabs are stopped.", "Update") {
                host.gitConnect(restart = true) { if (alive()) render() }
            }
        }
    }

    private fun installCard(canInstall: Boolean) {
        clear()
        content.removeAllViews()
        note("Git is not installed in Termux yet.", palette.text)
        if (!canInstall) {
            note("Termux's package manager was not found. In the terminal, run: pkg install git")
            button("Check again") { render() }
            return
        }
        note("This runs pkg install git in Termux. It needs a connection to the internet and takes a minute or so.")
        val log = TextView(activity).apply {
            setTextColor(palette.muted)
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setPadding(dp(14), dp(6), dp(14), dp(6))
            visibility = View.GONE
        }
        var running = false
        fun install(ssh: Boolean) {
            if (running) return
            running = true
            installLog.clear()
            log.visibility = View.VISIBLE
            log.text = "Starting…"
            GitHub.install(
                ssh = ssh,
                onLog = { t ->
                    installLog.append(t.replace("\r", "\n"))
                    log.text = installLog.toString().split('\n').filter { it.isNotBlank() }.takeLast(14).joinToString("\n")
                },
                done = { r ->
                    running = false
                    if (!alive()) return@install
                    when (r) {
                        is GitResult.Ok -> render()
                        is GitResult.Failed -> {
                            log.text = log.text.toString() + "\n\n" + r.failure.words()
                            GitUi.showMessage(activity, "Could not install git", installLog.toString().ifBlank { r.failure.words() })
                        }
                    }
                },
            )
        }
        button("Install git", primary = true) { install(ssh = false) }
        button("Install git and OpenSSH") { install(ssh = true) }
        note("OpenSSH is only needed for remotes whose address starts with git@ or ssh://.")
        content.addView(log)
    }

    private fun checkRepo(path: String, mine: Int) {
        val r = GitRepo(path)
        r.state { st ->
            if (mine != serial || !alive()) return@state
            when (st) {
                is GitResult.Failed -> {
                    clear()
                    if (st.failure.code == "nocwd" || st.failure.code == "denied") storageHelp(path) else failure(st.failure)
                }
                is GitResult.Ok -> if (!st.value.repo) noRepo(r) else findTop(r, st.value, mine)
            }
        }
    }

    /** git names files from the top of the repository, which may be above the opened folder: everything runs there. */
    private fun findTop(r: GitRepo, op: GitOpState, mine: Int) {
        r.exec(GitCommands.place()) { res ->
            if (mine != serial || !alive()) return@exec
            val out = (res as? GitResult.Ok)?.value
            val found = GitPlace.of(r.cwd, if (out != null && out.ok) out.out else "")
            place = found
            loadRepo(GitRepo(found.top), op, mine)
        }
    }

    private fun storageHelp(path: String) {
        note("Termux cannot open this folder:", palette.text)
        note(path)
        note("Termux needs permission to the phone's storage. In Termux run termux-setup-storage and allow it, or give Termux 'All files access' in Android's settings. Then try again.")
        button("Copy the command") { GitUi.copy(activity, "command", "termux-setup-storage") }
        button("Try again", primary = true) { render() }
    }

    private fun noRepo(r: GitRepo) {
        clear()
        val actions = GitActions(activity, r) { changed() }
        note("This folder is not a git repository yet.", palette.text)
        button("Create a repository here", primary = true) {
            GitUi.ask(activity, "New repository", listOf(Triple("Branch name", "main", false)), "Create") { v ->
                val name = v[0].trim().ifEmpty { "main" }
                if (!GitCommands.validRefName(name)) return@ask GitUi.toast(activity, "That is not a valid branch name")
                actions.run("Create repository", GitCommands.init(name))
            }
        }
        button("Clone a repository into this folder") {
            GitUi.ask(
                activity, "Clone", listOf(Triple("Address, like https://github.com/user/project.git", "", false)), "Clone",
                message = "The folder must be empty.",
            ) { v ->
                val url = v[0].trim()
                if (url.isEmpty()) return@ask
                actions.network("Cloning", GitCommands.clone(url, "."))
            }
        }
    }

    /** Something git did worked, or may have: the files on screen and this panel are looked at again. */
    private fun changed() {
        if (!alive()) return
        host.gitChanged()
        render()
    }

    // ------------------------------------------------------------------ the repository

    private fun loadRepo(r: GitRepo, op: GitOpState, mine: Int) {
        r.remotes { }
        r.status { s ->
            if (mine != serial || !alive()) return@status
            clear()
            when (s) {
                is GitResult.Failed -> {
                    note(s.failure.words(), palette.text)
                    button("Try again") { render() }
                }
                is GitResult.Ok -> {
                    shown = host.gitFolder()
                    showRepo(r, s.value, op)
                }
            }
        }
    }

    private fun showRepo(r: GitRepo, s: GitStatus, op: GitOpState) {
        val actions = GitActions(activity, r) { changed() }

        // The branch, and how it stands to its upstream.
        val standing = buildString {
            if (s.upstream != null) {
                if (s.ahead > 0) append("\u2191${s.ahead}  ")
                if (s.behind > 0) append("\u2193${s.behind}  ")
                if (s.ahead == 0 && s.behind == 0) append("up to date  ")
                append(s.upstream)
            } else if (!s.detached) {
                append("no upstream")
            }
        }
        row(s.title(), standing.ifBlank { null }) { branchMenu(r, s, actions) }

        // A merge, rebase, cherry-pick or revert that is not finished.
        val label = op.label()
        if (label != null) {
            val name = when {
                op.rebasing -> "rebase"
                op.merging -> "merge"
                op.cherryPicking -> "cherry-pick"
                op.reverting -> "revert"
                else -> null
            }
            note(label + if (s.conflicts.isNotEmpty()) ": settle the conflicts below, then continue." else ".", GitUi.MODIFIED)
            if (name != null) {
                val bar = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(14), dp(2), dp(14), dp(4))
                }
                bar.addView(GitUi.smallButton(activity, palette, "Continue", true) {
                    actions.run("Continue", GitCommands.operation(name, "continue"), mayConflict = true)
                })
                bar.addView(GitUi.smallButton(activity, palette, "Abort") {
                    GitUi.confirm(activity, "Abort the $name?", "Everything the $name did so far is undone.", "Abort", danger = true) {
                        actions.run("Abort", GitCommands.operation(name, "abort"))
                    }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
                if (name == "rebase" || name == "cherry-pick") {
                    bar.addView(GitUi.smallButton(activity, palette, "Skip") {
                        actions.run("Skip", GitCommands.operation(name, "skip"), mayConflict = true)
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
                }
                content.addView(bar)
            }
        }

        syncRow(r, s, actions)
        commitBox(r, s, actions)

        if (s.conflicts.isNotEmpty()) {
            section("CONFLICTS (${s.conflicts.size})")
            for (c in s.conflicts) fileRow(r, actions, c, kind = Kind.CONFLICT)
        }
        val staged = s.staged
        if (staged.isNotEmpty()) {
            section("STAGED CHANGES (${staged.size})", "Unstage all" to { actions.run("Unstage", GitCommands.unstageAll()) })
            for (c in staged) fileRow(r, actions, c, kind = Kind.STAGED)
        }
        val work = s.unstaged
        if (work.isNotEmpty()) {
            section(
                "CHANGES (${work.size})",
                "Stash" to { stash(actions) },
                "Stage all" to { actions.run("Stage", GitCommands.stageAll()) },
            )
            for (c in work) fileRow(r, actions, c, kind = Kind.WORK)
        }
        if (s.clean) note("No changes. The working tree is clean.")

        section("MORE")
        for ((title, tab) in listOf(
            "History" to GitScreenActivity.Tab.HISTORY,
            "Branches" to GitScreenActivity.Tab.BRANCHES,
            "Stashes" to GitScreenActivity.Tab.STASHES,
            "Tags" to GitScreenActivity.Tab.TAGS,
            "Remotes" to GitScreenActivity.Tab.REMOTES,
            "Reflog" to GitScreenActivity.Tab.REFLOG,
            "Git settings" to GitScreenActivity.Tab.SETTINGS,
        )) {
            row(title, null) {
                close()
                GitScreenActivity.open(activity, r.cwd, tab)
            }
        }
    }

    // ------------------------------------------------------------------ fetch, pull, push

    private fun syncRow(r: GitRepo, s: GitStatus, actions: GitActions) {
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), dp(2), dp(14), dp(4))
        }
        // Each button stays on one line at the same height, so a count such as "Push ↑20" never wraps and gets cut off.
        // A button that has something to do (commits to pull or to push) is filled with the accent colour.
        fun add(label: String, primary: Boolean, tap: () -> Unit, long: (() -> Unit)? = null) {
            val b = GitUi.smallButton(activity, palette, label, primary, tap).apply {
                maxLines = 1
                isSingleLine = true
                textSize = 12.5f
                setPadding(dp(4), 0, dp(4), 0)
            }
            if (long != null) b.setOnLongClickListener { long(); true }
            bar.addView(b, LinearLayout.LayoutParams(0, dp(40), 1f).apply { if (bar.childCount > 0) marginStart = dp(6) })
        }
        add("Fetch", false, { actions.network("Fetching", GitCommands.fetch()) })
        add(if (s.behind > 0) "Pull \u2193${s.behind}" else "Pull", s.behind > 0, { pull(actions, pullMode()) }, { pickPullMode(actions) })
        add(if (s.ahead > 0) "Push \u2191${s.ahead}" else "Push", s.ahead > 0 && s.behind == 0, { push(r, s, actions, force = false) }, { pushMenu(r, s, actions) })
        content.addView(bar)
    }

    private fun pullMode(): String = prefs.getString(GitPrefs.PULL_MODE, "merge") ?: "merge"

    private fun pull(actions: GitActions, mode: String) = actions.network("Pulling", GitCommands.pull(mode))

    private fun pickPullMode(actions: GitActions) {
        val modes = listOf("merge" to "Merge (default)", "rebase" to "Rebase", "ff-only" to "Fast-forward only")
        GitUi.choose(activity, "Pull with", modes.map { it.second }) { i ->
            prefs.edit().putString(GitPrefs.PULL_MODE, modes[i].first).apply()
            pull(actions, modes[i].first)
        }
    }

    private fun pushMenu(r: GitRepo, s: GitStatus, actions: GitActions) {
        GitUi.choose(activity, "Push", listOf("Push", "Push with tags", "Force push (safe: with lease)")) { i ->
            when (i) {
                0 -> push(r, s, actions, force = false)
                1 -> actions.network("Pushing tags", GitCommands.push(tags = true))
                else -> GitUi.confirm(
                    activity, "Force push?", "This replaces the branch on the remote with yours. It refuses if someone else pushed in the meantime.",
                    "Force push", danger = true,
                ) { push(r, s, actions, force = true) }
            }
        }
    }

    private fun push(r: GitRepo, s: GitStatus, actions: GitActions, force: Boolean) {
        val branch = s.branch ?: return GitUi.toast(activity, "HEAD is detached: switch to a branch first")
        if (s.upstream != null) {
            actions.network("Pushing", GitCommands.push(force = force))
            return
        }
        // No upstream yet: push the branch and make it follow the remote one.
        r.remotes { res ->
            if (!alive()) return@remotes
            val remotes = (res as? GitResult.Ok)?.value.orEmpty()
            when {
                remotes.isEmpty() -> GitUi.ask(
                    activity, "Add a remote first",
                    listOf(Triple("Address of the remote repository", "", false)), "Add and push",
                ) { v ->
                    val url = v[0].trim()
                    if (url.isEmpty()) return@ask
                    actions.runAll("Add remote", listOf(GitCommands.addRemote("origin", url))) {
                        actions.network("Pushing", GitCommands.push("origin", branch, setUpstream = true, force = force))
                    }
                }
                remotes.size == 1 -> actions.network("Pushing", GitCommands.push(remotes[0].name, branch, setUpstream = true, force = force))
                else -> GitUi.choose(activity, "Push to", remotes.map { it.name }) { i ->
                    actions.network("Pushing", GitCommands.push(remotes[i].name, branch, setUpstream = true, force = force))
                }
            }
        }
    }

    // ------------------------------------------------------------------ branches

    private fun branchMenu(r: GitRepo, s: GitStatus, actions: GitActions) {
        r.branches { res ->
            if (!alive()) return@branches
            val list = (res as? GitResult.Ok)?.value.orEmpty()
            val labels = arrayListOf("+  New branch…")
            for (b in list) {
                labels.add((if (b.current) "\u2713  " else "    ") + b.name + (if (b.ahead > 0) "  \u2191${b.ahead}" else "") + (if (b.behind > 0) "  \u2193${b.behind}" else ""))
            }
            GitUi.choose(activity, "Branches", labels) { i ->
                if (i == 0) actions.newBranch() else actions.branchMenu(list[i - 1], s.title())
            }
        }
    }

    // ------------------------------------------------------------------ committing

    private fun commitBox(r: GitRepo, s: GitStatus, actions: GitActions) {
        val edit = EditText(activity).apply {
            hint = if (amend) "Message (empty keeps the old one)" else "Message"
            setText(message)
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            textSize = 14f
            minLines = 2
            maxLines = 6
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = AppTheme.rounded(activity, palette.surface, 10f, palette.outline)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) {
                    message = e?.toString().orEmpty()
                }
            })
        }
        content.addView(edit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(14), dp(8), dp(14), dp(4))
        })

        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(2), dp(14), dp(4))
        }
        fun chip(label: String, on: Boolean, tap: () -> Unit) {
            bar.addView(
                TextView(activity).apply {
                    text = label
                    textSize = 12f
                    setTextColor(if (on) palette.onAccent else palette.text)
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    background = AppTheme.pressable(activity, if (on) palette.accent else palette.key, palette.ripple, 10f, if (on) null else palette.outline)
                    setOnClickListener { tap() }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) },
            )
        }
        chip("Amend", amend) {
            amend = !amend
            if (amend && message.isBlank()) {
                r.exec(GitCommands.lastMessage()) { res ->
                    if (res is GitResult.Ok) message = res.value.out.trim()
                    if (alive()) render()
                }
            } else {
                render()
            }
        }
        chip("Sign-off", signoff) {
            signoff = !signoff
            render()
        }
        if (assistant.enabled()) chip("Write message", false) { writeMessage(r) }
        bar.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(GitUi.smallButton(activity, palette, if (amend) "Amend" else "Commit", true) { doCommit(s, actions) })
        content.addView(bar)
    }

    /** Asks the assistant for a message for the staged changes, after showing what would be sent. */
    private fun writeMessage(r: GitRepo) {
        r.query(
            GitCommands.diff(null, true), options = GitRunOptions(maxBytes = GitRepo.DIFF_BYTES), okExits = setOf(0, 1), parse = { it },
        ) { res ->
            if (!alive()) return@query
            when (res) {
                is GitResult.Failed -> GitUi.toast(activity, res.failure.words())
                is GitResult.Ok -> {
                    val prepared = Prompts.commit(res.value, assistant.maxChars())
                    if (prepared == null) {
                        GitUi.toast(activity, "Nothing is staged")
                    } else {
                        assistant.run(prepared, "Use as message") { text ->
                            message = CommitText.clean(text)
                            if (alive()) render()
                        }
                    }
                }
            }
        }
    }

    private fun doCommit(s: GitStatus, actions: GitActions) {
        val text = message.trim()
        fun done() {
            message = ""
            amend = false
        }
        if (amend) {
            if (text.isEmpty()) {
                actions.run("Amend", GitCommands.amendKeepMessage(), then = ::done)
            } else {
                actions.commit(text, amend = true, signoff = signoff, all = false, then = ::done)
            }
            return
        }
        if (text.isEmpty()) return GitUi.toast(activity, "Write a message first")
        if (s.conflicts.isNotEmpty()) return GitUi.toast(activity, "Settle the conflicts first, and stage those files")
        if (s.staged.isEmpty()) {
            val tracked = s.changes.any { it.unstaged }
            if (!tracked) return GitUi.toast(activity, "Nothing to commit")
            GitUi.confirm(activity, "Nothing is staged", "Commit every change to tracked files?", "Commit all") {
                actions.commit(text, amend = false, signoff = signoff, all = true, then = ::done)
            }
            return
        }
        actions.commit(text, amend = false, signoff = signoff, all = false, then = ::done)
    }

    private fun stash(actions: GitActions) {
        GitUi.ask(
            activity, "Stash changes", listOf(Triple("Message (optional)", "", false)), "Stash",
            message = "Puts the changes aside, including new files, and cleans the working tree.",
        ) { v -> actions.run("Stash", GitCommands.stashPush(v[0].trim(), untracked = true)) }
    }

    // ------------------------------------------------------------------ file rows

    private enum class Kind { CONFLICT, STAGED, WORK }

    private fun fileRow(r: GitRepo, actions: GitActions, c: GitChange, kind: Kind) {
        val letter = when (kind) {
            Kind.STAGED -> c.stagedLetter
            else -> c.workLetter
        }
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(14), dp(4), dp(4), dp(4))
            background = AppTheme.pressable(activity, palette.background, palette.ripple, 0f)
        }
        row.addView(
            TextView(activity).apply {
                text = letter.toString()
                setTextColor(GitUi.letterColor(letter))
                textSize = 13f
                setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(dp(22), ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(activity).apply {
            text = c.name
            setTextColor(if (letter == 'D') palette.muted else palette.text)
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            if (letter == 'D') paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
        })
        val sub = buildString {
            if (c.origPath != null && kind == Kind.STAGED) append(c.origPath.substringAfterLast('/')).append(" \u2192 ")
            append(c.folder)
        }
        if (sub.isNotBlank()) {
            col.addView(TextView(activity).apply {
                text = sub
                setTextColor(palette.muted)
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.START
            })
        }
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })

        fun glyph(text: String, description: String, tap: () -> Unit) {
            row.addView(
                TextView(activity).apply {
                    this.text = text
                    textSize = 20f
                    gravity = Gravity.CENTER
                    setTextColor(palette.accent)
                    contentDescription = description
                    background = AppTheme.pressable(activity, palette.background, palette.ripple, 12f)
                    setOnClickListener { tap() }
                },
                LinearLayout.LayoutParams(dp(40), dp(40)),
            )
        }
        when (kind) {
            Kind.STAGED -> glyph("\u2212", "Unstage") { actions.run("Unstage", GitCommands.unstage(listOf(c.path))) }
            Kind.WORK -> glyph("+", "Stage") { actions.run("Stage", GitCommands.stage(listOf(c.path))) }
            Kind.CONFLICT -> glyph("\u2713", "Mark as resolved") { actions.run("Stage", GitCommands.stage(listOf(c.path))) }
        }
        row.setOnClickListener {
            close()
            when (kind) {
                Kind.CONFLICT -> GitConflictActivity.open(activity, r.cwd, c.path)
                Kind.STAGED -> GitDiffActivity.open(activity, r.cwd, GitDiffActivity.Kind.STAGED, c.path)
                Kind.WORK -> GitDiffActivity.open(
                    activity, r.cwd, if (c.untracked) GitDiffActivity.Kind.UNTRACKED else GitDiffActivity.Kind.WORK, c.path,
                )
            }
        }
        row.setOnLongClickListener {
            fileMenu(r, actions, c, kind)
            true
        }
        content.addView(row)
    }

    private fun fileMenu(r: GitRepo, actions: GitActions, c: GitChange, kind: Kind) {
        val items = arrayListOf<String>()
        val acts = arrayListOf<() -> Unit>()
        if (c.workLetter != 'D' || kind == Kind.STAGED) {
            items.add("Open the file")
            acts.add { close(); openInEditor(r, c.path) }
        }
        when (kind) {
            Kind.CONFLICT -> {
                items.add("Resolve block by block")
                acts.add { close(); GitConflictActivity.open(activity, r.cwd, c.path) }
                items.add("Keep ours (current branch)")
                acts.add { actions.runAll("Take ours", listOf(GitCommands.takeSide("ours", c.path), GitCommands.stage(listOf(c.path)))) }
                items.add("Keep theirs (incoming)")
                acts.add { actions.runAll("Take theirs", listOf(GitCommands.takeSide("theirs", c.path), GitCommands.stage(listOf(c.path)))) }
            }
            Kind.STAGED -> {
                items.add("Unstage")
                acts.add { actions.run("Unstage", GitCommands.unstage(listOf(c.path))) }
            }
            Kind.WORK -> {
                items.add("Stage")
                acts.add { actions.run("Stage", GitCommands.stage(listOf(c.path))) }
                items.add(if (c.untracked) "Delete the file" else "Discard changes")
                acts.add {
                    GitUi.confirm(
                        activity, if (c.untracked) "Delete ${c.name}?" else "Discard changes to ${c.name}?",
                        if (c.untracked) "The file is not in git, so it cannot be brought back." else "The changes cannot be brought back.",
                        if (c.untracked) "Delete" else "Discard", danger = true,
                    ) {
                        actions.run("Discard", if (c.untracked) GitCommands.removeUntracked(listOf(c.path)) else GitCommands.discard(listOf(c.path)))
                    }
                }
                if (c.untracked) {
                    items.add("Add to .gitignore")
                    acts.add { ignore(actions, c.path) }
                }
            }
        }
        if (kind != Kind.CONFLICT) {
            items.add("History of this file")
            acts.add { close(); GitScreenActivity.open(activity, r.cwd, GitScreenActivity.Tab.HISTORY, path = c.path) }
        }
        items.add("Copy the path")
        acts.add { GitUi.copy(activity, "path", c.path) }
        GitUi.choose(activity, c.name, items) { i -> acts[i]() }
    }

    private fun ignore(actions: GitActions, fromTop: String) {
        // The line goes into the .gitignore of the opened folder, so the path is named from there.
        val path = place?.fromFolder(fromTop) ?: return GitUi.toast(activity, "That file is outside the opened folder")
        GitUi.ask(
            activity, "Add to .gitignore", listOf(Triple("Pattern", "/$path", false)), "Add",
            message = "Written at the end of the .gitignore in the opened folder.",
        ) { v ->
            val pattern = v[0].trim()
            if (pattern.isEmpty()) return@ask
            host.appendToGitignore(pattern) { ok ->
                if (!alive()) return@appendToGitignore
                if (ok) actions.repo.status { changed() } else GitUi.toast(activity, "Could not write .gitignore")
            }
        }
    }

    private fun openInEditor(r: GitRepo, path: String) {
        if (!host.openPath("${r.cwd}/$path", 0)) GitUi.toast(activity, "That file is outside the opened folder")
    }
}
