package com.whatcode.plugins.api

import com.whatcode.git.GitCommands
import com.whatcode.git.GitParse
import java.io.File

/** What git printed for a call, or why it could not be run. */
class GitRun(val exit: Int, val out: String, val err: String, val failed: String? = null)

/**
 * Runs git for a plugin, with exactly the arguments [GitCalls] made. [done] may be called on any thread, once. A push
 * never carries a login of the person's: it works only where git already has what it needs.
 */
interface GitSurface {
    fun run(cwd: String, args: List<String>, stdin: String, done: (GitRun) -> Unit)
}

/**
 * `whatcode.git`: the repository of the open project, and nothing else. A plugin never writes a command line: each call
 * here makes one fixed command out of checked pieces, so that an argument cannot become an option, a path cannot leave
 * the project, and a commit cannot carry another name or skip a check. Reading is `git.read`; staging and committing
 * need `git.write` with the scope "commit", and a push needs the scope "push". No Android here (unit tested).
 */
object GitCalls {

    const val READ = "git.read"
    const val WRITE = "git.write"

    /** The scope words of [WRITE], narrowest first. */
    const val COMMIT = "commit"
    const val PUSH = "push"

    const val MAX_LOG = 100
    const val DEFAULT_LOG = 20
    const val MAX_CHANGES = 2_000
    const val MAX_BRANCHES = 500
    const val MAX_DIFF = 200_000
    const val MAX_PATHS = 200
    const val MAX_MESSAGE = 5_000
    private const val MAX_ERROR = 500

    private val READS = setOf("git.status", "git.log", "git.diff", "git.branches")
    private val WRITES = mapOf("git.stage" to COMMIT, "git.commit" to COMMIT, "git.push" to PUSH)

    fun handles(method: String) = method in READS || method in WRITES

    fun permission(method: String): String? = when (method) {
        in READS -> READ
        in WRITES -> WRITE
        else -> null
    }

    /** The scope word that [method] needs of `git.write`, or null for a call that reads. */
    fun level(method: String): String? = WRITES[method]

    /** What to run, whether to ask the person first, and how to read the answer. */
    class Plan(
        val args: List<String>,
        val stdin: String = "",
        /** What the person is asked before it runs; null when no question is asked. */
        val confirm: String? = null,
        val shape: (GitRun) -> ApiResult,
    )

    class Planned(val plan: Plan?, val error: ApiResult.Err?)

    private fun fail(error: ApiResult.Err) = Planned(null, error)

    /** [root] is the open project's folder, or null; [closed] is the app's own folder, which is never reached. */
    fun plan(method: String, args: Any?, root: String?, closed: File): Planned {
        val permission = permission(method) ?: return fail(ApiResult.Err(ApiError.UNKNOWN_METHOD, "WhatCode has no call of that name."))
        val map = args as? Map<*, *> ?: emptyMap<Any, Any?>()
        if (root == null) {
            return fail(ApiResult.Err(ApiError.UNAVAILABLE, "Open a folder of this phone first. Termux and server folders cannot be reached."))
        }
        // Git looks upwards for a repository; one above the project would show and change files outside it.
        if (!File(root, ".git").exists()) {
            return fail(ApiResult.Err(ApiError.UNAVAILABLE, "The open folder is not the top of a Git repository."))
        }
        fun path(value: Any?): String? = FileCalls.inside(permission, value, root, closed).path
        fun pathError(value: Any?): ApiResult.Err? = FileCalls.inside(permission, value, root, closed).error
        return when (method) {
            "git.status" -> Planned(Plan(GitCommands.status()) { run -> reply(run) { status(it.out) } }, null)
            "git.branches" -> Planned(Plan(GitCommands.branches()) { run -> reply(run) { branches(it.out) } }, null)
            "git.log" -> {
                val limit = map["limit"]?.let { whole(it, 1, MAX_LOG) ?: return fail(ApiResult.invalid("\"limit\" is a whole number from 1 to $MAX_LOG.")) } ?: DEFAULT_LOG
                val at = map["path"]
                if (at != null) pathError(at)?.let { return fail(it) }
                Planned(Plan(GitCommands.log(limit, all = false, path = at?.let { path(it) })) { run -> reply(run) { log(it.out) } }, null)
            }
            "git.diff" -> {
                val staged = when (val v = map["staged"]) {
                    null -> false
                    is Boolean -> v
                    else -> return fail(ApiResult.invalid("\"staged\" is true or false."))
                }
                val at = map["path"]
                if (at != null) pathError(at)?.let { return fail(it) }
                Planned(Plan(GitCommands.diff(at?.let { path(it) }, staged)) { run -> reply(run) { diff(it.out) } }, null)
            }
            "git.stage" -> {
                val list = map["paths"] as? List<*> ?: return fail(ApiResult.invalid("\"paths\" must be a list of paths."))
                if (list.isEmpty() || list.size > MAX_PATHS) return fail(ApiResult.invalid("\"paths\" holds 1 to $MAX_PATHS paths."))
                val names = ArrayList<String>()
                for (item in list) {
                    val found = FileCalls.inside(permission, item, root, closed)
                    names.add(found.path ?: return fail(found.error!!))
                }
                Planned(Plan(GitCommands.stage(names.distinct())) { run -> reply(run) { null } }, null)
            }
            "git.commit" -> {
                val message = map["message"] as? String ?: return fail(ApiResult.invalid("\"message\" must be text."))
                if (message.isBlank()) return fail(ApiResult.invalid("A commit needs a message."))
                if (message.length > MAX_MESSAGE) return fail(ApiResult.invalid("A message is limited to $MAX_MESSAGE characters."))
                if ('\u0000' in message) return fail(ApiResult.invalid("A message cannot hold a null character."))
                // Nothing is passed to skip checks, to amend, to sign off or to change the name: the commit is the person's own.
                Planned(Plan(GitCommands.commit(), stdin = message) { run -> reply(run) { null } }, null)
            }
            "git.push" -> {
                val remote = map["remote"]?.let { (it as? String)?.takeIf(::validRemote) ?: return fail(ApiResult.invalid("\"remote\" is the name of a remote, such as origin.")) }
                val branch = map["branch"]?.let { (it as? String)?.takeIf { b -> GitCommands.validRefName(b) && !b.startsWith("+") } ?: return fail(ApiResult.invalid("\"branch\" is the name of a branch.")) }
                // With only a branch git would read it as the name of a remote.
                if (branch != null && remote == null) return fail(ApiResult.invalid("A branch needs the remote to send it to."))
                val folder = File(root).name.ifEmpty { root }
                val question = "Send " + (if (branch != null) "the branch \"$branch\"" else "the current branch") +
                    " of \"$folder\" to " + (if (remote != null) "the remote \"$remote\"" else "its remote") +
                    "?\n\nThis publishes your commits to another repository, and it cannot be taken back from here."
                // No force, no tags, no other place to send it to, and no new upstream: only the plain push.
                Planned(Plan(GitCommands.push(remote, branch), confirm = question) { run -> reply(run) { null } }, null)
            }
            else -> fail(ApiResult.Err(ApiError.UNKNOWN_METHOD, "WhatCode has no call of that name."))
        }
    }

    private fun validRemote(name: String) =
        name.length in 1..100 && !name.startsWith("-") && name.all { it.isLetterOrDigit() || it in "._-" }

    private fun reply(run: GitRun, value: (GitRun) -> Any?): ApiResult {
        run.failed?.let { return ApiResult.Err(ApiError.UNAVAILABLE, "Git could not be run: ${it.take(MAX_ERROR)}") }
        if (run.exit != 0) {
            val words = run.err.trim().ifBlank { run.out.trim() }.ifBlank { "Git ended with code ${run.exit}." }
            return ApiResult.Err(ApiError.UNAVAILABLE, words.take(MAX_ERROR))
        }
        return ApiResult.Ok(value(run))
    }

    private fun status(out: String): Map<String, Any?> {
        val s = GitParse.status(out)
        return linkedMapOf(
            "branch" to s.branch, "upstream" to s.upstream, "ahead" to s.ahead.toLong(), "behind" to s.behind.toLong(),
            "changes" to s.changes.take(MAX_CHANGES).map { c ->
                linkedMapOf<String, Any?>(
                    "path" to c.path, "index" to c.x.toString(), "work" to c.y.toString(),
                    "untracked" to c.untracked, "conflict" to c.conflict,
                )
            },
            "truncated" to (s.changes.size > MAX_CHANGES),
        )
    }

    private fun branches(out: String): List<Map<String, Any?>> = GitParse.branches(out).take(MAX_BRANCHES).map { b ->
        linkedMapOf<String, Any?>(
            "name" to b.name, "remote" to b.remote, "current" to b.current, "sha" to b.sha,
            "upstream" to b.upstream, "ahead" to b.ahead.toLong(), "behind" to b.behind.toLong(),
        )
    }

    private fun log(out: String): List<Map<String, Any?>> = GitParse.log(out).map { c ->
        linkedMapOf<String, Any?>("hash" to c.hash, "author" to c.author, "email" to c.email, "time" to c.time, "subject" to c.subject)
    }

    private fun diff(out: String): Map<String, Any?> =
        linkedMapOf("text" to out.take(MAX_DIFF), "truncated" to (out.length > MAX_DIFF))

    private fun whole(v: Any?, min: Int, max: Int): Int? {
        val n = when (v) {
            is Long -> v
            is Int -> v.toLong()
            is Double -> if (v.isFinite() && v == Math.floor(v)) v.toLong() else return null
            else -> return null
        }
        return if (n in min..max) n.toInt() else null
    }
}
