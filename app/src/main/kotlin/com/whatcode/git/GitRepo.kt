package com.whatcode.git

import android.os.Handler
import android.os.Looper
import com.whatcode.terminal.TerminalHub

/** The one connection to the terminal server's git view, shared by every git screen. Callbacks run on the main thread. */
object GitHub {
    private val main = Handler(Looper.getMainLooper())

    val client: GitClient by lazy {
        GitClient({ TerminalHub.currentEndpoint() }, track = com.whatcode.processes.AppProcesses::task)
    }

    fun post(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    fun probe(cwd: String? = null, done: (GitResult<GitProbe>) -> Unit) = client.probe(cwd) { r -> post { done(r) } }

    fun install(onLog: (String) -> Unit, ssh: Boolean, done: (GitResult<Unit>) -> Unit) =
        client.install({ t -> post { onLog(t) } }, ssh) { r -> post { done(r) } }

    /** Cancels the push, pull, fetch or clone that is running. */
    fun cancelNetwork() = client.cancelNetwork()

    /**
     * Opens a file by its path in Termux, at a line counted from 1 (0 for where it was left). Set by the editor screen;
     * true when the file is one it can open.
     */
    @Volatile var openFile: ((String, Int) -> Boolean)? = null
}

/** The git commands of one folder, answered on the main thread and already parsed. */
class GitRepo(val cwd: String) {
    /** The remotes' names from the last [remotes] call: needed to tell `origin/main` from a local branch with a slash. */
    @Volatile var remoteNames: Set<String> = setOf("origin")
        private set

    fun state(done: (GitResult<GitOpState>) -> Unit) = GitHub.client.state(cwd) { r -> GitHub.post { done(r) } }

    /** Runs git. A non-zero exit is an answer ([GitResult.Ok] with `ok` false), not a failure. */
    fun exec(
        args: List<String>,
        options: GitRunOptions = GitRunOptions(),
        onLog: ((String) -> Unit)? = null,
        done: (GitResult<GitOutput>) -> Unit,
    ) {
        val log = if (onLog == null) null else { t: String -> GitHub.post { onLog(t) } }
        GitHub.client.run(cwd, args, options, log) { r -> GitHub.post { done(r) } }
    }

    /** Runs git and turns what it printed into [T]; a non-zero exit is a failure with git's own words. */
    fun <T> query(
        args: List<String>,
        options: GitRunOptions = GitRunOptions(),
        okExits: Set<Int> = setOf(0),
        parse: (String) -> T,
        done: (GitResult<T>) -> Unit,
    ) {
        exec(args, options) { r ->
            done(
                when (r) {
                    is GitResult.Failed -> r
                    is GitResult.Ok -> if (r.value.exit in okExits) GitResult.Ok(parse(r.value.out)) else GitResult.Failed(GitFailure("failed", r.value.message()))
                },
            )
        }
    }

    fun status(done: (GitResult<GitStatus>) -> Unit) = query(GitCommands.status(), parse = GitParse::status, done = done)

    fun branches(done: (GitResult<List<GitBranch>>) -> Unit) = query(GitCommands.branches(), parse = GitParse::branches, done = done)

    fun tags(done: (GitResult<List<GitTag>>) -> Unit) = query(GitCommands.tags(), parse = GitParse::tags, done = done)

    fun stashes(done: (GitResult<List<GitStash>>) -> Unit) = query(GitCommands.stashes(), parse = GitParse::stashes, done = done)

    fun remotes(done: (GitResult<List<GitRemote>>) -> Unit) =
        query(GitCommands.remotes(), parse = GitParse::remotes) { r ->
            if (r is GitResult.Ok) remoteNames = r.value.map { it.name }.toSet()
            done(r)
        }

    fun reflog(limit: Int, skip: Int, done: (GitResult<List<GitReflogEntry>>) -> Unit) =
        query(GitCommands.reflog(limit, skip), parse = GitParse::reflog, done = done)

    fun log(
        limit: Int,
        skip: Int = 0,
        all: Boolean = true,
        path: String? = null,
        author: String? = null,
        grep: String? = null,
        follow: Boolean = false,
        done: (GitResult<List<GitCommit>>) -> Unit,
    ) {
        val names = remoteNames
        query(GitCommands.log(limit, skip, all, path, author, grep, follow), parse = { GitParse.log(it, names) }, done = done)
    }

    /** A commit with its message and the files it changed, with the number of lines each one gained and lost. */
    fun show(hash: String, done: (GitResult<GitCommitDetail>) -> Unit) {
        val names = remoteNames
        query(GitCommands.show(hash), parse = { GitParse.show(it, names) }) { r ->
            when (r) {
                is GitResult.Failed -> done(r)
                is GitResult.Ok -> {
                    val detail = r.value
                    if (detail == null) {
                        done(GitResult.Failed(GitFailure("protocol", "Unreadable answer")))
                        return@query
                    }
                    query(GitCommands.showNumstat(hash), parse = { it }) { n ->
                        val files = if (n is GitResult.Ok) GitParse.withNumstat(detail.files, n.value) else detail.files
                        done(GitResult.Ok(GitCommitDetail(detail.commit, detail.body, files)))
                    }
                }
            }
        }
    }

    fun blame(path: String, rev: String? = null, done: (GitResult<List<GitBlameLine>>) -> Unit) =
        query(GitCommands.blame(path, rev), parse = GitParse::blame, done = done)

    /** The files of a diff command. A diff of files outside any repository ends with 1 when they differ, which is fine. */
    fun diff(args: List<String>, done: (GitResult<List<DiffFile>>) -> Unit) =
        query(args, options = GitRunOptions(maxBytes = DIFF_BYTES), okExits = setOf(0, 1), parse = GitDiff::parse, done = done)

    /** Runs a change and tells how it ended in words: null when it worked, else git's message. */
    fun change(args: List<String>, options: GitRunOptions = GitRunOptions(), onLog: ((String) -> Unit)? = null, done: (String?) -> Unit) =
        exec(args, options, onLog) { r ->
            done(
                when (r) {
                    is GitResult.Failed -> r.failure.words()
                    is GitResult.Ok -> if (r.value.ok) null else r.value.message()
                },
            )
        }

    companion object {
        /** The most a diff shows: more than this is cut and the screen says so. */
        const val DIFF_BYTES = 4_000_000
    }
}
