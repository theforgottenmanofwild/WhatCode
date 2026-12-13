package com.whatcode.hosting

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.ErrorLog
import com.whatcode.git.GitCommands
import com.whatcode.git.GitRepo
import com.whatcode.git.GitResult
import com.whatcode.git.GitUi
import com.whatcode.settings.GitHostingActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/**
 * The open pull requests (GitHub) or merge requests (GitLab) of the opened repository, what CI says about the current
 * commit, and making a new request from the current branch.
 */
class PullRequestsActivity : SettingsPage("Pull requests and CI") {

    /** What was read from the service; [checks] is null when the current commit could not be looked up. */
    private class Loaded(
        val project: HostProject,
        val api: HostApi,
        val requests: List<PullRequest>,
        val checks: List<CiCheck>?,
        val checksProblem: String?,
        val branch: String?,
        val pushed: Boolean,
        val ahead: Int,
    )

    private lateinit var repo: GitRepo
    private val settings by lazy { hostSettings(this) }
    private var loaded: Loaded? = null
    private var status = "Loading\u2026"
    private var needsSettings = false

    /** Answers that belong to an earlier look are dropped. */
    private var generation = 0

    override fun onPrepare() {
        repo = GitRepo(intent.getStringExtra(EXTRA_CWD).orEmpty())
    }

    override fun onStart() {
        super.onStart()
        load()
    }

    private fun load() {
        val mine = ++generation
        loaded = null
        needsSettings = !settings.enabled
        status = if (needsSettings) "GitHub and GitLab are switched off. Nothing is sent until you turn them on." else "Loading\u2026"
        render()
        if (needsSettings) return
        repo.remotes { remotes ->
            if (mine != generation || isDestroyed) return@remotes
            if (remotes !is GitResult.Ok) return@remotes fail((remotes as GitResult.Failed).failure.words())
            val gitlab = settings.gitlabHost
            val found = remotes.value.sortedBy { if (it.name == "origin") 0 else 1 }
                .firstNotNullOfOrNull { r -> HostProject.parse(r.fetchUrl, gitlab)?.let { r.name to it } }
                ?: return@remotes fail("No remote of this repository is on github.com or $gitlab.")
            val (remote, project) = found
            val token = settings.token(project.provider)
            if (token == null) {
                needsSettings = true
                return@remotes fail("Add a ${project.provider.label} token for ${project.host} in the settings.")
            }
            repo.status { state ->
                if (mine != generation || isDestroyed) return@status
                if (state !is GitResult.Ok) return@status fail((state as GitResult.Failed).failure.words())
                val s = state.value
                val upstream = s.upstream?.takeIf { it.startsWith("$remote/") }
                val branch = upstream?.removePrefix("$remote/") ?: s.branch
                fetch(mine, project, HostApi.of(project, token, HttpsHostHttp()), s.oid, branch, upstream != null, s.ahead)
            }
        }
    }

    private fun fetch(mine: Int, project: HostProject, api: HostApi, sha: String?, branch: String?, pushed: Boolean, ahead: Int) =
        background("Reading from ${project.provider.label}", mine) {
            val requests = api.requests()
            var checks: List<CiCheck>? = null
            var problem: String? = null
            if (sha != null) {
                try {
                    checks = api.checks(sha)
                } catch (e: HostError) {
                    // A commit that was never pushed is unknown to the service.
                    problem = if (e.status == 404 || e.status == 422) "This commit is not on ${project.provider.label} yet." else e.message
                }
            }
            val result = Loaded(project, api, requests, checks, problem, branch, pushed, ahead)
            show(mine) {
                loaded = result
                status = ""
            }
        }

    private fun fail(message: String) {
        status = message
        render()
    }

    override fun render() {
        content.removeAllViews()
        if (status.isNotEmpty()) content.addView(muted(status))
        val now = loaded
        if (needsSettings) action("Git hosting settings") { startActivity(Intent(this, GitHostingActivity::class.java)) }
        if (now == null) {
            if (!needsSettings && status != "Loading\u2026") action("Try again") { load() }
            return
        }
        val provider = now.project.provider
        content.addView(muted("${now.project.host}/${now.project.path}"))

        content.addView(sectionTitle("CI ON THE CURRENT COMMIT"))
        val checks = now.checks
        when {
            now.checksProblem != null -> content.addView(muted(now.checksProblem))
            checks == null -> content.addView(muted("There is no commit yet."))
            checks.isEmpty() -> content.addView(muted("No checks reported."))
            else -> {
                content.addView(muted("Overall: ${CiCheck.overall(checks)?.words}"))
                for (c in checks) action("${mark(c.state)}  ${c.name}") { browse(c.url) }
            }
        }

        content.addView(sectionTitle(provider.requests.uppercase()))
        action("New ${provider.request}\u2026") { newRequest(now) }
        if (now.requests.isEmpty()) content.addView(muted("None are open."))
        for (r in now.requests) {
            val draft = if (r.draft) "Draft \u00B7 " else ""
            action("#${r.number}  $draft${r.title}") { open(now, r) }
        }
        if (now.requests.size >= HostApi.PAGE) content.addView(muted("Only the newest ${HostApi.PAGE} are shown."))
        action("Refresh") { load() }
    }

    private fun mark(state: CiState) = when (state) {
        CiState.PASSED -> "\u2713"
        CiState.FAILED -> "\u2717"
        CiState.RUNNING -> "\u25CF"
        CiState.SKIPPED -> "\u2013"
    }

    private fun action(label: String, run: () -> Unit) = content.addView(
        wide(label, run).apply { isAllCaps = false },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { setMargins(0, dp(4), 0, dp(4)) },
    )

    /** One request with its CI, which is read when it is opened. */
    private fun open(now: Loaded, r: PullRequest) {
        status = "Reading #${r.number}\u2026"
        render()
        val mine = generation
        background("Reading a ${now.project.provider.request}", mine) {
            val checks = try {
                val list = if (r.sha.isEmpty()) emptyList() else now.api.checks(r.sha)
                if (list.isEmpty()) "No checks reported." else list.joinToString("\n") { "${mark(it.state)}  ${it.name}: ${it.state.words}" }
            } catch (e: Exception) {
                ErrorLog.log(applicationContext, "Reading CI", e)
                "CI could not be read: ${e.message}"
            }
            show(mine) {
                status = ""
                val words = "${r.source} \u2192 ${r.target}\nby ${r.author}\n\n$checks\n\n${r.body.take(4000)}".trim()
                AppTheme.dialogBuilder(this)
                    .setTitle("#${r.number}  ${r.title}")
                    .setMessage(words)
                    .setPositiveButton("Open in browser") { _, _ -> browse(r.url) }
                    .setNeutralButton("Copy link") { _, _ -> GitUi.copy(this, "Link", r.url) }
                    .setNegativeButton("Close", null)
                    .show().also { AppTheme.styleDialog(it, this) }
            }
        }
    }

    private fun newRequest(now: Loaded) {
        val provider = now.project.provider
        val branch = now.branch ?: return GitUi.toast(this, "Check out a branch first.")
        if (!now.pushed) return GitUi.toast(this, "Push this branch first.")
        val mine = generation
        repo.exec(GitCommands.lastMessage()) { last ->
            val message = (last as? GitResult.Ok)?.value?.takeIf { it.ok }?.out?.trim().orEmpty()
            background("Reading the default branch", mine) {
                val target = now.api.defaultBranch()
                show(mine) {
                    val behind = if (now.ahead > 0) "\n${now.ahead} commits are not pushed yet and will not be in it." else ""
                    GitUi.ask(
                        this, "New ${provider.request}",
                        listOf(
                            Triple("Title", message.substringBefore('\n'), false),
                            Triple("Merge into", target, false),
                            Triple("Description", message.substringAfter('\n', "").trim(), false),
                        ),
                        "Create", message = "From $branch$behind",
                    ) { v -> create(now, v[0].trim(), branch, v[1].trim(), v[2].trim()) }
                }
            }
        }
    }

    private fun create(now: Loaded, title: String, source: String, target: String, description: String) {
        if (title.isEmpty() || target.isEmpty()) return GitUi.toast(this, "A title and a target branch are needed.")
        if (source == target) return GitUi.toast(this, "Choose a target other than the current branch.")
        status = "Creating\u2026"
        render()
        val mine = generation
        background("Creating a ${now.project.provider.request}", mine) {
            val made = now.api.create(title, source, target, description)
            show(mine) {
                GitUi.toast(this, "Created #${made.number}")
                load()
            }
        }
    }

    private fun browse(url: String) {
        // Only web pages: the address comes from the service and is not trusted to start anything else.
        if (!url.startsWith("https://")) return GitUi.toast(this, "There is no page for this.")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            ErrorLog.log(applicationContext, "Opening a page", e)
            GitUi.toast(this, "No browser could open it.")
        }
    }

    private fun show(mine: Int, update: () -> Unit) = runOnUiThread {
        if (isDestroyed || mine != generation) return@runOnUiThread
        update()
        render()
    }

    private fun background(what: String, mine: Int, work: () -> Unit) {
        Thread({
            try {
                work()
            } catch (e: Exception) {
                ErrorLog.log(applicationContext, what, e)
                show(mine) { status = "$what failed: ${e.message}" }
            }
        }, "hosting").apply { isDaemon = true }.start()
    }

    companion object {
        private const val EXTRA_CWD = "cwd"

        fun open(context: Context, cwd: String) =
            context.startActivity(Intent(context, PullRequestsActivity::class.java).putExtra(EXTRA_CWD, cwd))
    }
}
