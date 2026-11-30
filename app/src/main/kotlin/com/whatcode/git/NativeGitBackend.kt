package com.whatcode.git

import org.eclipse.jgit.api.CheckoutCommand
import org.eclipse.jgit.api.CreateBranchCommand
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ListBranchCommand
import org.eclipse.jgit.api.MergeCommand
import org.eclipse.jgit.api.RebaseCommand
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.api.RevertCommand
import org.eclipse.jgit.blame.BlameGenerator
import org.eclipse.jgit.diff.DiffEntry
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.diff.EditList
import org.eclipse.jgit.diff.HistogramDiff
import org.eclipse.jgit.diff.RawText
import org.eclipse.jgit.diff.RawTextComparator
import org.eclipse.jgit.dircache.DirCacheIterator
import org.eclipse.jgit.lib.BranchTrackingStatus
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.NullProgressMonitor
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.lib.ProgressMonitor
import org.eclipse.jgit.lib.Ref
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.lib.RepositoryBuilder
import org.eclipse.jgit.lib.RepositoryState
import org.eclipse.jgit.lib.StoredConfig
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.revwalk.RevSort
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.storage.file.FileBasedConfig
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import org.eclipse.jgit.treewalk.EmptyTreeIterator
import org.eclipse.jgit.treewalk.FileTreeIterator
import org.eclipse.jgit.treewalk.filter.PathFilterGroup
import org.eclipse.jgit.util.FS
import org.eclipse.jgit.util.SystemReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure-JVM native Git backend powered by Eclipse JGit.
 * Implements the command set in [GitCommands] directly in-process without requiring Termux or external `git` binaries.
 */
object NativeGitBackend {

    const val VERSION = "JGit 6.10.0"

    @Volatile
    var globalConfigFile: File? = null

    fun probe(): GitProbe = GitProbe(installed = true, version = VERSION, canInstall = false)

    fun state(cwd: String): GitOpState {
        val dir = File(cwd)
        if (!dir.exists()) return GitOpState(repo = false)
        val repo = openRepo(dir) ?: return GitOpState(repo = false)
        return repo.use {
            when (it.repositoryState) {
                RepositoryState.MERGING, RepositoryState.MERGING_RESOLVED -> GitOpState(repo = true, merging = true)
                RepositoryState.CHERRY_PICKING, RepositoryState.CHERRY_PICKING_RESOLVED -> GitOpState(repo = true, cherryPicking = true)
                RepositoryState.REVERTING, RepositoryState.REVERTING_RESOLVED -> GitOpState(repo = true, reverting = true)
                RepositoryState.REBASING, RepositoryState.REBASING_INTERACTIVE,
                RepositoryState.REBASING_MERGE, RepositoryState.REBASING_REBASING -> GitOpState(repo = true, rebasing = true)
                RepositoryState.BISECTING -> GitOpState(repo = true, bisecting = true)
                else -> GitOpState(repo = true)
            }
        }
    }

    fun run(
        cwd: String,
        args: List<String>,
        options: GitRunOptions = GitRunOptions(),
        onLog: ((String) -> Unit)? = null,
        cancelled: AtomicBoolean = AtomicBoolean(false),
    ): GitResult<GitOutput> {
        if (args.isEmpty()) return GitResult.Failed(GitFailure("bad", "Empty git command"))
        val dir = File(cwd)
        val sub = args[0]

        if (sub != "clone" && sub != "init" && sub != "config" && !dir.exists()) {
            return GitResult.Failed(GitFailure("nocwd", "Folder does not exist: $cwd"))
        }

        return try {
            val out = when (sub) {
                "init" -> cmdInit(dir, args)
                "clone" -> cmdClone(dir, args, options, onLog, cancelled)
                "config" -> cmdConfig(dir, args)
                "diff" -> cmdDiff(dir, args, options)
                else -> {
                    val repo = openRepo(dir)
                        ?: return GitResult.Ok(GitOutput(128, "", "fatal: not a git repository (or any of the parent directories): .git"))
                    repo.use { r ->
                        when (sub) {
                            "rev-parse" -> cmdRevParse(r, dir, args)
                            "status" -> cmdStatus(r)
                            "for-each-ref" -> cmdForEachRef(r, args)
                            "remote" -> cmdRemote(r, args)
                            "stash" -> cmdStash(r, args)
                            "log" -> cmdLog(r, args)
                            "show" -> cmdShow(r, args, options)
                            "blame" -> cmdBlame(r, args)
                            "apply" -> cmdApply(r, args, options)
                            "add" -> cmdAdd(r, args)
                            "reset" -> cmdReset(r, args)
                            "restore" -> cmdRestore(r, args)
                            "checkout" -> cmdCheckout(r, args)
                            "rm" -> cmdRm(r, args)
                            "clean" -> cmdClean(r, args)
                            "commit" -> cmdCommit(r, args, options)
                            "switch" -> cmdSwitch(r, args)
                            "branch" -> cmdBranch(r, args)
                            "merge" -> cmdMerge(r, args)
                            "rebase" -> cmdRebase(r, args)
                            "cherry-pick" -> cmdCherryPick(r, args)
                            "revert" -> cmdRevert(r, args)
                            "tag" -> cmdTag(r, args)
                            "fetch" -> cmdFetch(r, args, options, onLog, cancelled)
                            "pull" -> cmdPull(r, args, options, onLog, cancelled)
                            "push" -> cmdPush(r, args, options, onLog, cancelled)
                            "ls-remote" -> cmdLsRemote(r, args, options, cancelled)
                            else -> GitOutput(1, "", "Unsupported native git command: $sub")
                        }
                    }
                }
            }
            if (cancelled.get()) GitResult.Failed(GitFailure("cancelled", "Cancelled."))
            else GitResult.Ok(truncateIfNeeded(out, options.maxBytes))
        } catch (e: org.eclipse.jgit.api.errors.CanceledException) {
            GitResult.Failed(GitFailure("cancelled", "Cancelled."))
        } catch (e: Exception) {
            if (cancelled.get()) GitResult.Failed(GitFailure("cancelled", "Cancelled."))
            else GitResult.Ok(GitOutput(1, "", NativeMessages.explain(e.message ?: e.cause?.message)))
        }
    }

    private fun truncateIfNeeded(o: GitOutput, maxBytes: Int): GitOutput {
        if (maxBytes <= 0 || o.out.length <= maxBytes) return o
        return GitOutput(o.exit, o.out.substring(0, maxBytes), o.err, truncated = true, timedOut = o.timedOut)
    }

    private fun openRepo(dir: File): Repository? {
        return runCatching {
            val builder = RepositoryBuilder().findGitDir(dir)
            if (builder.gitDir == null) null else builder.build()
        }.getOrNull()
    }

    private fun creds(options: GitRunOptions): UsernamePasswordCredentialsProvider? =
        if (options.user.isNotEmpty() || options.pass.isNotEmpty()) {
            UsernamePasswordCredentialsProvider(options.user, options.pass)
        } else null

    private fun monitor(onLog: ((String) -> Unit)?, cancelled: AtomicBoolean): ProgressMonitor {
        if (onLog == null && !cancelled.get()) {
            return object : ProgressMonitor {
                override fun start(totalTasks: Int) {}
                override fun beginTask(title: String?, totalWork: Int) {}
                override fun update(completed: Int) {}
                override fun endTask() {}
                override fun isCancelled(): Boolean = cancelled.get()
                override fun showDuration(enabled: Boolean) {}
            }
        }
        return object : ProgressMonitor {
            private var task = ""
            private var total = 0
            private var done = 0
            private var lastPct = -1
            override fun start(totalTasks: Int) {}
            override fun beginTask(title: String?, totalWork: Int) {
                task = title.orEmpty()
                total = totalWork
                done = 0
                lastPct = -1
                if (task.isNotEmpty()) onLog?.invoke("$task\n")
            }
            override fun update(completed: Int) {
                done += completed
                if (total > 0) {
                    val pct = (done * 100 / total).coerceIn(0, 100)
                    if (pct >= lastPct + 10 || pct == 100) {
                        lastPct = pct
                        onLog?.invoke("$task: $pct% ($done/$total)\n")
                    }
                }
            }
            override fun endTask() {}
            override fun isCancelled(): Boolean = cancelled.get()
            override fun showDuration(enabled: Boolean) {}
        }
    }

    private fun loadGlobalConfig(): FileBasedConfig? {
        val file = globalConfigFile ?: File(FS.DETECTED.userHome(), ".gitconfig")
        file.parentFile?.mkdirs()
        return FileBasedConfig(file, FS.DETECTED).apply { load() }
    }

    private fun defaultAuthor(repo: Repository): PersonIdent {
        val local = runCatching { FileBasedConfig(File(repo.directory, "config"), FS.DETECTED).apply { load() } }.getOrNull()
        var name = local?.getString("user", null, "name")
        var email = local?.getString("user", null, "email")
        if (name.isNullOrBlank() || email.isNullOrBlank()) {
            val global = runCatching { loadGlobalConfig() }.getOrNull()
            if (name.isNullOrBlank()) name = global?.getString("user", null, "name")
            if (email.isNullOrBlank()) email = global?.getString("user", null, "email")
        }
        if (name.isNullOrBlank()) name = repo.config.getString("user", null, "name")
        if (email.isNullOrBlank()) email = repo.config.getString("user", null, "email")
        return PersonIdent(name?.ifBlank { null } ?: "WhatCode User", email?.ifBlank { null } ?: "user@whatcode.local")
    }

    // ------------------------------------------------------------------ init & clone & config

    private fun cmdInit(dir: File, args: List<String>): GitOutput {
        dir.mkdirs()
        val bIdx = args.indexOf("-b")
        val branch = if (bIdx >= 0) args.getOrNull(bIdx + 1) else null
        val cmd = Git.init().setDirectory(dir)
        if (!branch.isNullOrBlank()) cmd.setInitialBranch(branch)
        cmd.call().close()
        return GitOutput(0, "Initialized empty Git repository in ${dir.absolutePath}/.git/", "")
    }

    private fun cmdClone(
        dir: File,
        args: List<String>,
        options: GitRunOptions,
        onLog: ((String) -> Unit)?,
        cancelled: AtomicBoolean,
    ): GitOutput {
        val sep = args.indexOf("--")
        val url = if (sep >= 0) args.getOrNull(sep + 1) else args.lastOrNull { !it.startsWith("-") }
        if (url.isNullOrBlank()) return GitOutput(128, "", "fatal: You must specify a repository to clone.")
        val folder = if (sep >= 0) args.getOrNull(sep + 2) else null
        val targetName = folder?.ifBlank { null } ?: URIish(url).humanishName.ifBlank { "repo" }
        val targetDir = if (File(targetName).isAbsolute) File(targetName) else File(dir, targetName)
        Git.cloneRepository()
            .setURI(url)
            .setDirectory(targetDir)
            .setCredentialsProvider(creds(options))
            .setProgressMonitor(monitor(onLog, cancelled))
            .call()
            .close()
        return GitOutput(0, "Cloned into ${targetDir.absolutePath}", "")
    }

    private fun cmdConfig(dir: File, args: List<String>): GitOutput {
        val global = "--global" in args
        val getIdx = args.indexOf("--get")
        val unsetIdx = args.indexOf("--unset")
        val cfg: StoredConfig = if (global) {
            loadGlobalConfig() ?: return GitOutput(1, "", "No global gitconfig path")
        } else {
            val repo = openRepo(dir) ?: return GitOutput(128, "", "not a git repository")
            repo.config
        }
        if (getIdx >= 0) {
            val key = args.getOrNull(getIdx + 1) ?: return GitOutput(1, "", "Missing key")
            val (sec, sub, name) = splitConfigKey(key) ?: return GitOutput(1, "", "Invalid key: $key")
            val v = cfg.getString(sec, sub, name) ?: return GitOutput(1, "", "")
            return GitOutput(0, "$v\n", "")
        }
        if (unsetIdx >= 0) {
            val key = args.getOrNull(unsetIdx + 1) ?: return GitOutput(1, "", "Missing key")
            val (sec, sub, name) = splitConfigKey(key) ?: return GitOutput(1, "", "Invalid key: $key")
            cfg.unset(sec, sub, name)
            cfg.save()
            return GitOutput(0, "", "")
        }
        val positional = args.drop(1).filter { !it.startsWith("-") }
        if (positional.size >= 2) {
            val (sec, sub, name) = splitConfigKey(positional[0]) ?: return GitOutput(1, "", "Invalid key")
            cfg.setString(sec, sub, name, positional[1])
            cfg.save()
            return GitOutput(0, "", "")
        }
        return GitOutput(1, "", "Unsupported config arguments")
    }

    private fun splitConfigKey(key: String): Triple<String, String?, String>? {
        val parts = key.split('.')
        return when (parts.size) {
            2 -> Triple(parts[0], null, parts[1])
            3 -> Triple(parts[0], parts[1], parts[2])
            else -> null
        }
    }

    // ------------------------------------------------------------------ rev-parse & status

    private fun cmdRevParse(repo: Repository, dir: File, args: List<String>): GitOutput {
        if ("--show-toplevel" in args) {
            return GitOutput(0, repo.workTree.absolutePath + "\n", "")
        }
        if ("--verify" in args && "HEAD" in args) {
            val head = repo.resolve(Constants.HEAD) ?: return GitOutput(1, "", "")
            return GitOutput(0, head.name + "\n", "")
        }
        if ("--show-cdup" in args) {
            val root = repo.workTree.canonicalFile
            val cur = dir.canonicalFile
            val rel = cur.relativeToOrNull(root)?.invariantSeparatorsPath.orEmpty()
            val cdup = if (rel.isEmpty()) "" else rel.split('/').joinToString("") { "../" }
            val prefix = if (rel.isEmpty()) "" else "$rel/"
            return GitOutput(0, "$cdup\n$prefix\n", "")
        }
        return GitOutput(1, "", "Unsupported rev-parse")
    }

    private fun cmdStatus(repo: Repository): GitOutput {
        val sb = StringBuilder()
        val headId = repo.resolve(Constants.HEAD)
        sb.append("# branch.oid ").append(headId?.name ?: "(initial)").append('\u0000')
        val headRef = repo.exactRef(Constants.HEAD)
        if (headRef != null && headRef.isSymbolic) {
            val branchName = Repository.shortenRefName(headRef.target.name)
            sb.append("# branch.head ").append(branchName).append('\u0000')
            val tracking = runCatching { BranchTrackingStatus.of(repo, branchName) }.getOrNull()
            if (tracking != null) {
                sb.append("# branch.upstream ").append(Repository.shortenRefName(tracking.remoteTrackingBranch)).append('\u0000')
                sb.append("# branch.ab +").append(tracking.aheadCount).append(" -").append(tracking.behindCount).append('\u0000')
            }
        } else {
            sb.append("# branch.head (detached)\u0000")
        }

        val status = Git(repo).status().call()
        val indexChanged = HashSet<String>()
        indexChanged.addAll(status.added)
        indexChanged.addAll(status.changed)
        indexChanged.addAll(status.removed)
        val wtChanged = HashSet<String>()
        wtChanged.addAll(status.modified)
        wtChanged.addAll(status.missing)

        val allTracked = (indexChanged + wtChanged).sorted()
        for (p in allTracked) {
            if (p in status.conflicting) continue
            val x = when (p) {
                in status.added -> 'A'
                in status.changed -> 'M'
                in status.removed -> 'D'
                else -> '.'
            }
            val y = when (p) {
                in status.modified -> 'M'
                in status.missing -> 'D'
                else -> '.'
            }
            sb.append("1 ").append(x).append(y).append(" N... 100644 100644 100644 ")
                .append("0000000000000000000000000000000000000000 0000000000000000000000000000000000000000 ")
                .append(p).append('\u0000')
        }
        for (p in status.conflicting.sorted()) {
            val stageState = status.conflictingStageState[p]
            val xy = when (stageState) {
                org.eclipse.jgit.lib.IndexDiff.StageState.BOTH_ADDED -> "AA"
                org.eclipse.jgit.lib.IndexDiff.StageState.BOTH_DELETED -> "DD"
                org.eclipse.jgit.lib.IndexDiff.StageState.DELETED_BY_US -> "DU"
                org.eclipse.jgit.lib.IndexDiff.StageState.DELETED_BY_THEM -> "UD"
                org.eclipse.jgit.lib.IndexDiff.StageState.ADDED_BY_US -> "AU"
                org.eclipse.jgit.lib.IndexDiff.StageState.ADDED_BY_THEM -> "UA"
                else -> "UU"
            }
            sb.append("u ").append(xy).append(" N... 100644 100644 100644 100644 ")
                .append("0000000000000000000000000000000000000000 0000000000000000000000000000000000000000 ")
                .append("0000000000000000000000000000000000000000 ")
                .append(p).append('\u0000')
        }
        for (p in status.untracked.sorted()) {
            sb.append("? ").append(p).append('\u0000')
        }
        return GitOutput(0, sb.toString(), "")
    }

    // ------------------------------------------------------------------ refs, remotes, stashes

    private fun cmdForEachRef(repo: Repository, args: List<String>): GitOutput {
        val sb = StringBuilder()
        if ("refs/tags" in args) {
            val tags = repo.refDatabase.getRefsByPrefix(Constants.R_TAGS)
            RevWalk(repo).use { rw ->
                for (ref in tags) {
                    val name = Repository.shortenRefName(ref.name)
                    val obj = runCatching { rw.parseAny(ref.objectId) }.getOrNull()
                    val isTag = obj is org.eclipse.jgit.revwalk.RevTag
                    val type = if (isTag) "tag" else "commit"
                    val shortId = ref.objectId?.abbreviate(7)?.name() ?: ""
                    val peeled = if (isTag) runCatching { rw.peel(obj).id.abbreviate(7).name() }.getOrDefault("") else ""
                    val date = when (obj) {
                        is org.eclipse.jgit.revwalk.RevTag -> obj.taggerIdent?.`when`?.time?.div(1000) ?: 0L
                        is RevCommit -> obj.commitTime.toLong()
                        else -> 0L
                    }
                    val msg = when (obj) {
                        is org.eclipse.jgit.revwalk.RevTag -> obj.shortMessage
                        is RevCommit -> obj.shortMessage
                        else -> ""
                    }
                    sb.append(name).append('\t').append(type).append('\t').append(shortId).append('\t')
                        .append(peeled).append('\t').append(date).append('\t').append(msg).append('\n')
                }
            }
            return GitOutput(0, sb.toString(), "")
        }

        val headTarget = repo.exactRef(Constants.HEAD)?.let { if (it.isSymbolic) it.target.name else null }
        val refs = repo.refDatabase.getRefsByPrefix(Constants.R_HEADS) + repo.refDatabase.getRefsByPrefix(Constants.R_REMOTES)
        RevWalk(repo).use { rw ->
            for (ref in refs) {
                if (ref.name.endsWith("/HEAD")) continue
                val headMark = if (ref.name == headTarget) "*" else " "
                val shortId = ref.objectId?.abbreviate(7)?.name() ?: ""
                val commit = ref.objectId?.let { runCatching { rw.parseCommit(it) }.getOrNull() }
                val date = commit?.commitTime?.toLong() ?: 0L
                val subject = commit?.shortMessage ?: ""
                var upstream = ""
                var track = ""
                if (ref.name.startsWith(Constants.R_HEADS)) {
                    val bName = Repository.shortenRefName(ref.name)
                    val st = runCatching { BranchTrackingStatus.of(repo, bName) }.getOrNull()
                    if (st != null) {
                        upstream = Repository.shortenRefName(st.remoteTrackingBranch)
                        val parts = ArrayList<String>()
                        if (st.aheadCount > 0) parts.add("ahead ${st.aheadCount}")
                        if (st.behindCount > 0) parts.add("behind ${st.behindCount}")
                        if (parts.isNotEmpty()) track = "[${parts.joinToString(", ")}]"
                    }
                }
                sb.append(headMark).append('\t').append(ref.name).append('\t').append(shortId).append('\t')
                    .append(upstream).append('\t').append(track).append('\t').append(date).append('\t').append(subject).append('\n')
            }
        }
        return GitOutput(0, sb.toString(), "")
    }

    private fun cmdRemote(repo: Repository, args: List<String>): GitOutput {
        val sub = args.getOrNull(1)
        if (sub == "-v" || sub == null) {
            val sb = StringBuilder()
            val cfg = repo.config
            for (name in repo.remoteNames.sorted()) {
                val url = cfg.getString("remote", name, "url").orEmpty()
                val pushUrl = cfg.getString("remote", name, "pushurl") ?: url
                sb.append(name).append('\t').append(url).append(" (fetch)\n")
                sb.append(name).append('\t').append(pushUrl).append(" (push)\n")
            }
            return GitOutput(0, sb.toString(), "")
        }
        val git = Git(repo)
        return when (sub) {
            "add" -> {
                git.remoteAdd().setName(args[2]).setUri(URIish(args[3])).call()
                GitOutput(0, "", "")
            }
            "remove", "rm" -> {
                git.remoteRemove().setRemoteName(args[2]).call()
                GitOutput(0, "", "")
            }
            "rename" -> {
                val old = args[2]
                val nw = args[3]
                val cfg = repo.config
                val url = cfg.getString("remote", old, "url") ?: return GitOutput(1, "", "No such remote: $old")
                cfg.unsetSection("remote", old)
                cfg.setString("remote", nw, "url", url)
                cfg.setString("remote", nw, "fetch", "+refs/heads/*:refs/remotes/$nw/*")
                cfg.save()
                GitOutput(0, "", "")
            }
            "set-url" -> {
                git.remoteSetUrl().setRemoteName(args[2]).setRemoteUri(URIish(args[3])).call()
                GitOutput(0, "", "")
            }
            else -> GitOutput(1, "", "Unsupported remote subcommand: $sub")
        }
    }

    private fun cmdStash(repo: Repository, args: List<String>): GitOutput {
        val sub = args.getOrNull(1) ?: "list"
        val git = Git(repo)
        return when (sub) {
            "list" -> {
                val stashes = git.stashList().call()
                val sb = StringBuilder()
                stashes.forEachIndexed { idx, c ->
                    sb.append("stash@{").append(idx).append('}')
                        .append(GitCommands.US).append(c.shortMessage)
                        .append(GitCommands.US).append(c.commitTime)
                        .append('\n')
                }
                GitOutput(0, sb.toString(), "")
            }
            "push" -> {
                val untracked = "-u" in args
                val mIdx = args.indexOf("-m")
                val msg = if (mIdx >= 0) args.getOrNull(mIdx + 1) else null
                val cmd = git.stashCreate().setIncludeUntracked(untracked)
                if (!msg.isNullOrBlank()) cmd.setWorkingDirectoryMessage(msg)
                val created = cmd.call()
                if (created == null) GitOutput(0, "No local changes to save", "")
                else GitOutput(0, "Saved working directory ${created.shortMessage}", "")
            }
            "apply", "pop" -> {
                val ref = args.lastOrNull { it.startsWith("stash@{") }
                val cmd = git.stashApply()
                if (ref != null) cmd.setStashRef(ref)
                cmd.call()
                if (sub == "pop") {
                    val idx = ref?.removePrefix("stash@{")?.removeSuffix("}")?.toIntOrNull() ?: 0
                    git.stashDrop().setStashRef(idx).call()
                }
                GitOutput(0, "", "")
            }
            "drop" -> {
                val ref = args.lastOrNull { it.startsWith("stash@{") }
                val idx = ref?.removePrefix("stash@{")?.removeSuffix("}")?.toIntOrNull() ?: 0
                git.stashDrop().setStashRef(idx).call()
                GitOutput(0, "", "")
            }
            "branch" -> {
                val name = args[2]
                val ref = args.getOrNull(3) ?: "stash@{0}"
                val id = repo.resolve(ref) ?: return GitOutput(1, "", "Unknown stash: $ref")
                git.checkout().setCreateBranch(true).setName(name).setStartPoint(id.name).call()
                git.stashApply().setStashRef(ref).call()
                val idx = ref.removePrefix("stash@{").removeSuffix("}").toIntOrNull() ?: 0
                git.stashDrop().setStashRef(idx).call()
                GitOutput(0, "", "")
            }
            else -> GitOutput(1, "", "Unsupported stash subcommand: $sub")
        }
    }

    // ------------------------------------------------------------------ log, show, blame

    private fun cmdLog(repo: Repository, args: List<String>): GitOutput {
        if ("-g" in args) return cmdReflog(repo, args)
        val nIdx = args.indexOf("-n")
        val limit = if (nIdx >= 0) args.getOrNull(nIdx + 1)?.toIntOrNull() ?: 50 else 50
        val skip = args.firstOrNull { it.startsWith("--skip=") }?.removePrefix("--skip=")?.toIntOrNull() ?: 0
        val all = "--all" in args
        val author = args.firstOrNull { it.startsWith("--author=") }?.removePrefix("--author=")?.lowercase()
        val grep = args.firstOrNull { it.startsWith("--grep=") }?.removePrefix("--grep=")?.lowercase()
        val sep = args.indexOf("--")
        val path = if (sep >= 0) args.getOrNull(sep + 1) else null

        if (args.any { it.startsWith("--format=%B") } && limit == 1) {
            val head = repo.resolve(Constants.HEAD) ?: return GitOutput(1, "", "No commits yet")
            RevWalk(repo).use { rw ->
                return GitOutput(0, rw.parseCommit(head).fullMessage, "")
            }
        }

        val refsByCommit = buildRefDecorationMap(repo)
        val sb = StringBuilder()
        RevWalk(repo).use { rw ->
            rw.sort(RevSort.COMMIT_TIME_DESC)
            if (all) {
                for (ref in repo.refDatabase.refs) {
                    val id = ref.peeledObjectId ?: ref.objectId ?: continue
                    runCatching { rw.markStart(rw.parseCommit(id)) }
                }
            } else {
                val head = repo.resolve(Constants.HEAD) ?: return GitOutput(0, "", "")
                rw.markStart(rw.parseCommit(head))
            }
            if (path != null) rw.treeFilter = PathFilterGroup.createFromStrings(path)

            var skipped = 0
            var taken = 0
            for (c in rw) {
                if (author != null && author !in c.authorIdent.name.lowercase() && author !in c.authorIdent.emailAddress.lowercase()) continue
                if (grep != null && grep !in c.fullMessage.lowercase()) continue
                if (skipped < skip) {
                    skipped++
                    continue
                }
                val parents = c.parents.joinToString(" ") { it.name }
                val dec = refsByCommit[c.id]?.joinToString(", ").orEmpty()
                sb.append(GitCommands.RS)
                    .append(c.id.name).append(GitCommands.US)
                    .append(parents).append(GitCommands.US)
                    .append(c.authorIdent.name).append(GitCommands.US)
                    .append(c.authorIdent.emailAddress).append(GitCommands.US)
                    .append(c.commitTime).append(GitCommands.US)
                    .append(dec).append(GitCommands.US)
                    .append(c.shortMessage)
                taken++
                if (taken >= limit) break
            }
        }
        return GitOutput(0, sb.toString(), "")
    }

    private fun cmdReflog(repo: Repository, args: List<String>): GitOutput {
        val nIdx = args.indexOf("-n")
        val limit = if (nIdx >= 0) args.getOrNull(nIdx + 1)?.toIntOrNull() ?: 50 else 50
        val skip = args.firstOrNull { it.startsWith("--skip=") }?.removePrefix("--skip=")?.toIntOrNull() ?: 0
        val entries = runCatching { Git(repo).reflog().call().toList() }.getOrDefault(emptyList())
        val sb = StringBuilder()
        entries.drop(skip).take(limit).forEachIndexed { idx, e ->
            sb.append(GitCommands.RS)
                .append(e.newId.name).append(GitCommands.US)
                .append("HEAD@{").append(skip + idx).append('}').append(GitCommands.US)
                .append(e.comment).append(GitCommands.US)
                .append(e.who?.`when`?.time?.div(1000) ?: 0L)
        }
        return GitOutput(0, sb.toString(), "")
    }

    private fun buildRefDecorationMap(repo: Repository): Map<ObjectId, List<String>> {
        val map = HashMap<ObjectId, MutableList<String>>()
        val head = repo.exactRef(Constants.HEAD)
        val headBranch = if (head != null && head.isSymbolic) head.target.name else null
        for (ref in repo.refDatabase.refs) {
            if (ref.name == Constants.HEAD || ref.name.endsWith("/HEAD")) continue
            val id = ref.peeledObjectId ?: ref.objectId ?: continue
            val short = Repository.shortenRefName(ref.name)
            val label = when {
                ref.name == headBranch -> "HEAD -> $short"
                ref.name.startsWith(Constants.R_TAGS) -> "tag: $short"
                else -> short
            }
            map.getOrPut(id) { ArrayList() }.add(label)
        }
        return map
    }

    private fun cmdShow(repo: Repository, args: List<String>, options: GitRunOptions): GitOutput {
        val spec = args.lastOrNull { !it.startsWith("-") && it != "--" } ?: return GitOutput(1, "", "Missing object")
        if (spec.startsWith("HEAD:./") || spec.contains(':')) {
            val parts = spec.split(':', limit = 2)
            val rev = parts[0]
            val relPath = parts[1].removePrefix("./")
            val commitId = repo.resolve(rev) ?: return GitOutput(128, "", "fatal: invalid object name '$rev'")
            RevWalk(repo).use { rw ->
                val commit = rw.parseCommit(commitId)
                val tw = org.eclipse.jgit.treewalk.TreeWalk.forPath(repo, relPath, commit.tree)
                    ?: return GitOutput(128, "", "fatal: path '$relPath' does not exist in '$rev'")
                tw.use {
                    val bytes = repo.open(it.getObjectId(0)).bytes
                    return GitOutput(0, String(bytes, Charsets.UTF_8), "")
                }
            }
        }

        val sep = args.indexOf("--")
        val path = if (sep >= 0) args.getOrNull(sep + 1) else null
        val hashArg = if (sep >= 0) args.getOrNull(sep - 1) else spec
        val commitId = repo.resolve(hashArg) ?: return GitOutput(128, "", "fatal: bad object $hashArg")

        RevWalk(repo).use { rw ->
            val commit = rw.parseCommit(commitId)
            val parentTree = if (commit.parentCount > 0) rw.parseCommit(commit.getParent(0)).tree else null

            if ("--name-status" in args) {
                val refs = buildRefDecorationMap(repo)
                val parents = commit.parents.joinToString(" ") { it.name }
                val dec = refs[commit.id]?.joinToString(", ").orEmpty()
                val sb = StringBuilder()
                sb.append(GitCommands.RS)
                    .append(commit.id.name).append(GitCommands.US)
                    .append(parents).append(GitCommands.US)
                    .append(commit.authorIdent.name).append(GitCommands.US)
                    .append(commit.authorIdent.emailAddress).append(GitCommands.US)
                    .append(commit.commitTime).append(GitCommands.US)
                    .append(dec).append(GitCommands.US)
                    .append(commit.fullMessage)
                    .append(GitCommands.RS).append('\n')
                val entries = diffTrees(repo, parentTree, commit.tree, null)
                for (e in entries) {
                    when (e.changeType) {
                        DiffEntry.ChangeType.ADD -> sb.append("A\t").append(e.newPath).append('\n')
                        DiffEntry.ChangeType.DELETE -> sb.append("D\t").append(e.oldPath).append('\n')
                        DiffEntry.ChangeType.MODIFY -> sb.append("M\t").append(e.newPath).append('\n')
                        DiffEntry.ChangeType.RENAME -> sb.append("R").append(e.score).append('\t').append(e.oldPath).append('\t').append(e.newPath).append('\n')
                        DiffEntry.ChangeType.COPY -> sb.append("C").append(e.score).append('\t').append(e.oldPath).append('\t').append(e.newPath).append('\n')
                    }
                }
                return GitOutput(0, sb.toString(), "")
            }

            if ("--numstat" in args) {
                val sb = StringBuilder()
                val baos = ByteArrayOutputStream()
                DiffFormatter(baos).use { df ->
                    df.setRepository(repo)
                    df.isDetectRenames = true
                    val entries = if (parentTree != null) df.scan(parentTree, commit.tree) else df.scan(EmptyTreeIterator(), CanonicalTreeParser(null, repo.newObjectReader(), commit.tree))
                    for (e in entries) {
                        val header = df.toFileHeader(e)
                        var added = 0
                        var deleted = 0
                        for (edit in header.toEditList()) {
                            added += edit.endB - edit.beginB
                            deleted += edit.endA - edit.beginA
                        }
                        val p = if (e.changeType == DiffEntry.ChangeType.DELETE) e.oldPath else e.newPath
                        sb.append(added).append('\t').append(deleted).append('\t').append(p).append('\n')
                    }
                }
                return GitOutput(0, sb.toString(), "")
            }

            // Patch diff for commit
            val context = args.firstOrNull { it.startsWith("-U") }?.removePrefix("-U")?.toIntOrNull() ?: 3
            val ignoreSpace = "-w" in args
            val out = formatTreeDiff(repo, parentTree, commit.tree, path, context, ignoreSpace)
            return GitOutput(0, out, "")
        }
    }

    private fun cmdBlame(repo: Repository, args: List<String>): GitOutput {
        val sep = args.indexOf("--")
        val path = if (sep >= 0) args.getOrNull(sep + 1) else args.lastOrNull()
        if (path.isNullOrBlank()) return GitOutput(1, "", "Missing path")
        val rev = if (sep > 0) args.subList(1, sep).lastOrNull { !it.startsWith("-") } else null
        val startId = if (rev != null) repo.resolve(rev) else repo.resolve(Constants.HEAD)
        if (startId == null) return GitOutput(128, "", "fatal: no commits")

        val gen = BlameGenerator(repo, path)
        return gen.use { g ->
            g.push(null, startId)
            val result = g.computeBlameResult() ?: return GitOutput(128, "", "fatal: no such path $path")
            val contents = result.resultContents
            val sb = StringBuilder()
            for (i in 0 until contents.size()) {
                val c = result.getSourceCommit(i)
                val sha = c?.id?.name ?: "0000000000000000000000000000000000000000"
                val author = result.getSourceAuthor(i)
                val origLine = result.getSourceLine(i) + 1
                val finalLine = i + 1
                sb.append(sha).append(' ').append(origLine).append(' ').append(finalLine).append(" 1\n")
                sb.append("author ").append(author?.name ?: "Not Committed Yet").append('\n')
                sb.append("author-mail <").append(author?.emailAddress ?: "not.committed.yet").append(">\n")
                sb.append("author-time ").append((author?.`when`?.time ?: 0L) / 1000).append('\n')
                sb.append("summary ").append(c?.shortMessage ?: "").append('\n')
                sb.append("filename ").append(result.getSourcePath(i) ?: path).append('\n')
                sb.append('\t').append(contents.getString(i)).append('\n')
            }
            GitOutput(0, sb.toString(), "")
        }
    }

    // ------------------------------------------------------------------ diffs & apply

    private fun cmdDiff(dir: File, args: List<String>, options: GitRunOptions): GitOutput {
        val context = args.firstOrNull { it.startsWith("-U") }?.removePrefix("-U")?.toIntOrNull() ?: 3
        val ignoreSpace = "-w" in args
        val sep = args.indexOf("--")

        if ("--no-index" in args) {
            val filePath = if (sep >= 0) args.getOrNull(sep + 2) else args.lastOrNull()
            if (filePath.isNullOrBlank()) return GitOutput(1, "", "Missing file")
            val file = if (File(filePath).isAbsolute) File(filePath) else File(dir, filePath)
            if (!file.isFile) return GitOutput(1, "", "File not found: $filePath")
            val rawB = RawText(file)
            val rawA = RawText(ByteArray(0))
            val edits: EditList = HistogramDiff().diff(RawTextComparator.DEFAULT, rawA, rawB)
            val baos = ByteArrayOutputStream()
            DiffFormatter(baos).use { df ->
                df.setContext(context)
                baos.write("diff --git a/$filePath b/$filePath\nnew file mode 100644\n--- /dev/null\n+++ b/$filePath\n".toByteArray())
                df.format(edits, rawA, rawB)
            }
            return GitOutput(1, baos.toString("UTF-8"), "")
        }

        val repo = openRepo(dir) ?: return GitOutput(128, "", "not a git repository")
        return repo.use { r ->
            val path = if (sep >= 0) args.getOrNull(sep + 1) else null
            val positional = (if (sep >= 0) args.subList(1, sep) else args.drop(1)).filter { !it.startsWith("-") }
            val baos = ByteArrayOutputStream()
            DiffFormatter(baos).use { df ->
                df.setRepository(r)
                df.setContext(context)
                df.isDetectRenames = true
                if (ignoreSpace) df.setDiffComparator(RawTextComparator.WS_IGNORE_ALL)
                if (path != null) df.pathFilter = PathFilterGroup.createFromStrings(path)

                when {
                    "--cached" in args -> {
                        val headTree = r.resolve(Constants.HEAD)?.let { RevWalk(r).use { rw -> rw.parseCommit(it).tree } }
                        val oldIt = if (headTree != null) CanonicalTreeParser(null, r.newObjectReader(), headTree) else EmptyTreeIterator()
                        val newIt = DirCacheIterator(r.readDirCache())
                        df.format(oldIt, newIt)
                    }
                    positional.size == 1 && positional[0] == "HEAD" -> {
                        val headTree = r.resolve(Constants.HEAD)?.let { RevWalk(r).use { rw -> rw.parseCommit(it).tree } }
                        val oldIt = if (headTree != null) CanonicalTreeParser(null, r.newObjectReader(), headTree) else EmptyTreeIterator()
                        val newIt = FileTreeIterator(r)
                        df.format(oldIt, newIt)
                    }
                    positional.size == 1 -> {
                        val fromId = r.resolve(positional[0]) ?: return@use GitOutput(128, "", "unknown revision ${positional[0]}")
                        val fromTree = RevWalk(r).use { rw -> rw.parseCommit(fromId).tree }
                        df.format(CanonicalTreeParser(null, r.newObjectReader(), fromTree), FileTreeIterator(r))
                    }
                    positional.size >= 2 -> {
                        val fromId = r.resolve(positional[0]) ?: return@use GitOutput(128, "", "unknown revision ${positional[0]}")
                        val toId = r.resolve(positional[1]) ?: return@use GitOutput(128, "", "unknown revision ${positional[1]}")
                        RevWalk(r).use { rw ->
                            val fromTree = rw.parseCommit(fromId).tree
                            val toTree = rw.parseCommit(toId).tree
                            df.format(
                                CanonicalTreeParser(null, r.newObjectReader(), fromTree),
                                CanonicalTreeParser(null, r.newObjectReader(), toTree),
                            )
                        }
                    }
                    else -> {
                        val oldIt = DirCacheIterator(r.readDirCache())
                        val newIt = FileTreeIterator(r)
                        df.format(oldIt, newIt)
                    }
                }
                GitOutput(0, baos.toString("UTF-8"), "")
            }
        }
    }

    private fun diffTrees(repo: Repository, oldTree: ObjectId?, newTree: ObjectId, path: String?): List<DiffEntry> {
        ByteArrayOutputStream().use { baos ->
            DiffFormatter(baos).use { df ->
                df.setRepository(repo)
                df.isDetectRenames = true
                if (path != null) df.pathFilter = PathFilterGroup.createFromStrings(path)
                val oldIt = if (oldTree != null) CanonicalTreeParser(null, repo.newObjectReader(), oldTree) else EmptyTreeIterator()
                val newIt = CanonicalTreeParser(null, repo.newObjectReader(), newTree)
                return df.scan(oldIt, newIt)
            }
        }
    }

    private fun formatTreeDiff(repo: Repository, oldTree: ObjectId?, newTree: ObjectId, path: String?, context: Int, ignoreSpace: Boolean): String {
        val baos = ByteArrayOutputStream()
        DiffFormatter(baos).use { df ->
            df.setRepository(repo)
            df.setContext(context)
            df.isDetectRenames = true
            if (ignoreSpace) df.setDiffComparator(RawTextComparator.WS_IGNORE_ALL)
            if (path != null) df.pathFilter = PathFilterGroup.createFromStrings(path)
            val oldIt = if (oldTree != null) CanonicalTreeParser(null, repo.newObjectReader(), oldTree) else EmptyTreeIterator()
            val newIt = CanonicalTreeParser(null, repo.newObjectReader(), newTree)
            df.format(oldIt, newIt)
        }
        return baos.toString("UTF-8")
    }

    private fun cmdApply(repo: Repository, args: List<String>, options: GitRunOptions): GitOutput {
        val patch = options.stdin
        if (patch.isEmpty()) return GitOutput(1, "", "Empty patch")
        val reverse = "-R" in args
        val cached = "--cached" in args
        val effectivePatch = if (reverse) invertPatch(patch) else patch
        if (!cached) {
            Git(repo).apply().setPatch(ByteArrayInputStream(effectivePatch.toByteArray(Charsets.UTF_8))).call()
            return GitOutput(0, "", "")
        }
        // Apply to worktree temporarily? No: apply patch to index blob directly without touching worktree.
        val path = extractPatchPath(effectivePatch) ?: return GitOutput(1, "", "Could not determine path from patch")
        val dc = repo.lockDirCache()
        try {
            val entry = dc.getEntry(path)
            val origBytes = if (entry != null) repo.open(entry.objectId).bytes else ByteArray(0)
            val patched = applyUnifiedPatchToBytes(origBytes, effectivePatch)
                ?: return GitOutput(1, "", "Patch does not apply cleanly to index")
            val newId = repo.newObjectInserter().use { ins ->
                val id = ins.insert(Constants.OBJ_BLOB, patched)
                ins.flush()
                id
            }
            val builder = dc.builder()
            for (i in 0 until dc.entryCount) {
                val e = dc.getEntry(i)
                if (e.pathString != path) builder.add(e)
            }
            val updated = org.eclipse.jgit.dircache.DirCacheEntry(path).apply {
                fileMode = entry?.fileMode ?: org.eclipse.jgit.lib.FileMode.REGULAR_FILE
                setObjectId(newId)
                length = patched.size
            }
            builder.add(updated)
            builder.commit()
        } finally {
            dc.unlock()
        }
        return GitOutput(0, "", "")
    }

    private fun extractPatchPath(patch: String): String? {
        for (line in patch.lineSequence()) {
            if (line.startsWith("+++ b/")) return line.removePrefix("+++ b/").trim()
            if (line.startsWith("--- a/")) return line.removePrefix("--- a/").trim()
        }
        return null
    }

    private fun invertPatch(patch: String): String {
        val out = StringBuilder()
        for (line in patch.lineSequence()) {
            when {
                line.startsWith("--- a/") -> out.append("--- a/").append(line.removePrefix("--- a/"))
                line.startsWith("+++ b/") -> out.append("+++ b/").append(line.removePrefix("+++ b/"))
                line.startsWith("@@ ") -> {
                    val m = Regex("""@@ -(\d+(?:,\d+)?) \+(\d+(?:,\d+)?) @@(.*)""").matchEntire(line)
                    if (m != null) {
                        out.append("@@ -").append(m.groupValues[2]).append(" +").append(m.groupValues[1]).append(" @@").append(m.groupValues[3])
                    } else out.append(line)
                }
                line.startsWith("+") -> out.append('-').append(line.substring(1))
                line.startsWith("-") -> out.append('+').append(line.substring(1))
                else -> out.append(line)
            }
            out.append('\n')
        }
        return out.toString()
    }

    private fun applyUnifiedPatchToBytes(orig: ByteArray, patch: String): ByteArray? {
        val lines = String(orig, Charsets.UTF_8).split('\n').toMutableList()
        if (lines.size == 1 && lines[0].isEmpty() && orig.isEmpty()) lines.clear()
        val patchLines = patch.split('\n')
        var i = 0
        var offset = 0
        val hunkHeader = Regex("""@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@.*""")
        while (i < patchLines.size) {
            val m = hunkHeader.matchEntire(patchLines[i])
            if (m == null) {
                i++
                continue
            }
            val oldStart = m.groupValues[1].toInt()
            var idx = (if (oldStart == 0) 0 else oldStart - 1) + offset
            i++
            while (i < patchLines.size && !patchLines[i].startsWith("@@ ") && !patchLines[i].startsWith("diff ")) {
                val l = patchLines[i]
                when {
                    l.startsWith(" ") -> {
                        if (idx >= lines.size) return null
                        idx++
                    }
                    l.startsWith("-") -> {
                        if (idx >= lines.size) return null
                        lines.removeAt(idx)
                        offset--
                    }
                    l.startsWith("+") -> {
                        lines.add(idx.coerceIn(0, lines.size), l.substring(1))
                        idx++
                        offset++
                    }
                }
                i++
            }
        }
        return lines.joinToString("\n").toByteArray(Charsets.UTF_8)
    }

    // ------------------------------------------------------------------ staging, commit, checkout

    private fun cmdAdd(repo: Repository, args: List<String>): GitOutput {
        val git = Git(repo)
        val sep = args.indexOf("--")
        val paths = if (sep >= 0) args.drop(sep + 1) else emptyList()
        if ("-A" in args || paths.isEmpty()) {
            git.add().addFilepattern(".").call()
            git.add().setUpdate(true).addFilepattern(".").call()
        } else {
            val add = git.add()
            paths.forEach { add.addFilepattern(it) }
            add.call()
            // Also handle deletions of tracked files
            val rm = git.add().setUpdate(true)
            paths.forEach { rm.addFilepattern(it) }
            rm.call()
        }
        return GitOutput(0, "", "")
    }

    private fun cmdReset(repo: Repository, args: List<String>): GitOutput {
        val git = Git(repo)
        val sep = args.indexOf("--")
        val mode = when {
            "--soft" in args -> ResetCommand.ResetType.SOFT
            "--hard" in args -> ResetCommand.ResetType.HARD
            "--mixed" in args -> ResetCommand.ResetType.MIXED
            else -> null
        }
        if (mode != null) {
            val target = args.lastOrNull { !it.startsWith("-") && it != "--" } ?: Constants.HEAD
            git.reset().setMode(mode).setRef(target).call()
            return GitOutput(0, "", "")
        }
        val paths = if (sep >= 0) args.drop(sep + 1) else emptyList()
        val reset = git.reset()
        if (paths.isNotEmpty()) paths.forEach { reset.addPath(it) }
        reset.call()
        return GitOutput(0, "", "")
    }

    private fun cmdRestore(repo: Repository, args: List<String>): GitOutput {
        val sep = args.indexOf("--")
        val paths = if (sep >= 0) args.drop(sep + 1) else listOf(".")
        val cmd = Git(repo).checkout()
        paths.forEach { cmd.addPath(it) }
        cmd.call()
        return GitOutput(0, "", "")
    }

    private fun cmdCheckout(repo: Repository, args: List<String>): GitOutput {
        val git = Git(repo)
        val sep = args.indexOf("--")
        val paths = if (sep >= 0) args.drop(sep + 1) else emptyList()
        val cmd = git.checkout()
        when {
            "--ours" in args -> cmd.setStage(CheckoutCommand.Stage.OURS)
            "--theirs" in args -> cmd.setStage(CheckoutCommand.Stage.THEIRS)
            else -> {
                val rev = args.drop(1).firstOrNull { !it.startsWith("-") && it != "--" }
                if (rev != null && sep > 1) cmd.setStartPoint(rev)
            }
        }
        paths.forEach { cmd.addPath(it) }
        cmd.call()
        return GitOutput(0, "", "")
    }

    private fun cmdRm(repo: Repository, args: List<String>): GitOutput {
        val sep = args.indexOf("--")
        val paths = if (sep >= 0) args.drop(sep + 1) else args.drop(1).filter { !it.startsWith("-") }
        val cached = "--cached" in args
        val cmd = Git(repo).rm().setCached(cached)
        paths.forEach { cmd.addFilepattern(it) }
        cmd.call()
        return GitOutput(0, "", "")
    }

    private fun cmdClean(repo: Repository, args: List<String>): GitOutput {
        val sep = args.indexOf("--")
        val paths = if (sep >= 0) args.drop(sep + 1) else emptyList()
        val dirs = "-d" in args
        val cmd = Git(repo).clean().setCleanDirectories(dirs).setForce(true)
        if (paths.isNotEmpty()) cmd.setPaths(paths.toSet())
        cmd.call()
        return GitOutput(0, "", "")
    }

    private fun cmdCommit(repo: Repository, args: List<String>, options: GitRunOptions): GitOutput {
        val git = Git(repo)
        val amend = "--amend" in args
        val noEdit = "--no-edit" in args
        val all = "--all" in args || "-a" in args
        val allowEmpty = "--allow-empty" in args
        val signoff = "--signoff" in args
        val ident = defaultAuthor(repo)
        var msg = if (noEdit && amend) {
            val head = repo.resolve(Constants.HEAD) ?: return GitOutput(1, "", "Nothing to amend")
            RevWalk(repo).use { it.parseCommit(head).fullMessage }
        } else {
            options.stdin
        }
        if (signoff && !msg.contains("Signed-off-by:")) {
            msg = msg.trimEnd() + "\n\nSigned-off-by: ${ident.name} <${ident.emailAddress}>\n"
        }
        val commit = git.commit()
            .setMessage(msg)
            .setAmend(amend)
            .setAll(all)
            .setAllowEmpty(allowEmpty)
            .setAuthor(ident)
            .setCommitter(ident)
            .call()
        return GitOutput(0, "[${commit.id.abbreviate(7).name()}] ${commit.shortMessage}", "")
    }

    // ------------------------------------------------------------------ branches, merge, rebase, cherry-pick, revert, tag

    private fun cmdSwitch(repo: Repository, args: List<String>): GitOutput {
        val git = Git(repo)
        val create = "-c" in args
        val track = "--track" in args
        val detach = "--detach" in args
        val positional = args.drop(1).filter { !it.startsWith("-") }
        val target = positional.firstOrNull() ?: return GitOutput(1, "", "Missing branch")
        val start = positional.getOrNull(1)
        val cmd = git.checkout()
        when {
            create -> {
                cmd.setCreateBranch(true).setName(target)
                if (!start.isNullOrBlank()) cmd.setStartPoint(start)
            }
            track -> {
                val localName = target.substringAfter('/')
                cmd.setCreateBranch(true)
                    .setName(localName)
                    .setUpstreamMode(CreateBranchCommand.SetupUpstreamMode.TRACK)
                    .setStartPoint(target)
            }
            detach -> cmd.setName(target)
            else -> cmd.setName(target)
        }
        cmd.call()
        return GitOutput(0, "Switched to $target", "")
    }

    private fun cmdBranch(repo: Repository, args: List<String>): GitOutput {
        val git = Git(repo)
        val upstreamArg = args.firstOrNull { it.startsWith("--set-upstream-to=") }
        if (upstreamArg != null) {
            val upstream = upstreamArg.removePrefix("--set-upstream-to=")
            val branch = args.lastOrNull { !it.startsWith("-") } ?: return GitOutput(1, "", "Missing branch")
            val remote = upstream.substringBefore('/')
            val mergeRef = "refs/heads/${upstream.substringAfter('/')}"
            repo.config.setString("branch", branch, "remote", remote)
            repo.config.setString("branch", branch, "merge", mergeRef)
            repo.config.save()
            return GitOutput(0, "", "")
        }
        return when {
            "-d" in args || "-D" in args -> {
                val force = "-D" in args
                val name = args.lastOrNull { !it.startsWith("-") } ?: return GitOutput(1, "", "Missing branch")
                git.branchDelete().setBranchNames(name).setForce(force).call()
                GitOutput(0, "Deleted branch $name", "")
            }
            "-m" in args -> {
                val positional = args.drop(1).filter { !it.startsWith("-") }
                git.branchRename().setOldName(positional[0]).setNewName(positional[1]).call()
                GitOutput(0, "", "")
            }
            else -> {
                val positional = args.drop(1).filter { !it.startsWith("-") }
                val name = positional.firstOrNull() ?: return GitOutput(1, "", "Missing branch name")
                val start = positional.getOrNull(1)
                val cmd = git.branchCreate().setName(name)
                if (!start.isNullOrBlank()) cmd.setStartPoint(start)
                cmd.call()
                GitOutput(0, "", "")
            }
        }
    }

    private fun cmdMerge(repo: Repository, args: List<String>): GitOutput {
        val git = Git(repo)
        if ("--abort" in args) {
            git.reset().setMode(ResetCommand.ResetType.HARD).setRef(Constants.HEAD).call()
            return GitOutput(0, "", "")
        }
        if ("--continue" in args) {
            val ident = defaultAuthor(repo)
            git.commit().setAuthor(ident).setCommitter(ident).setNoVerify(true).call()
            return GitOutput(0, "", "")
        }
        val branch = args.lastOrNull { !it.startsWith("-") } ?: return GitOutput(1, "", "Missing branch")
        val id = repo.resolve(branch) ?: return GitOutput(1, "", "Unknown ref: $branch")
        val cmd = git.merge().include(id)
        if ("--no-ff" in args) cmd.setFastForward(MergeCommand.FastForwardMode.NO_FF)
        if ("--squash" in args) cmd.setSquash(true)
        val res = cmd.call()
        return if (res.mergeStatus.isSuccessful) GitOutput(0, res.mergeStatus.toString(), "")
        else GitOutput(1, "", "Merge ${res.mergeStatus}: conflicts in ${res.conflicts?.keys?.joinToString(", ").orEmpty()}")
    }

    private fun cmdRebase(repo: Repository, args: List<String>): GitOutput {
        val git = Git(repo)
        val cmd = git.rebase()
        when {
            "--continue" in args -> cmd.setOperation(RebaseCommand.Operation.CONTINUE)
            "--skip" in args -> cmd.setOperation(RebaseCommand.Operation.SKIP)
            "--abort" in args -> cmd.setOperation(RebaseCommand.Operation.ABORT)
            else -> cmd.setUpstream(args.last())
        }
        val res = cmd.call()
        return if (res.status.isSuccessful) GitOutput(0, res.status.toString(), "")
        else GitOutput(1, "", "Rebase ${res.status}")
    }

    private fun cmdCherryPick(repo: Repository, args: List<String>): GitOutput {
        val git = Git(repo)
        if ("--abort" in args) {
            git.reset().setMode(ResetCommand.ResetType.HARD).setRef(Constants.HEAD).call()
            return GitOutput(0, "", "")
        }
        if ("--continue" in args) {
            val ident = defaultAuthor(repo)
            git.commit().setAuthor(ident).setCommitter(ident).call()
            return GitOutput(0, "", "")
        }
        val hash = args.last()
        val id = repo.resolve(hash) ?: return GitOutput(1, "", "Unknown commit: $hash")
        val res = git.cherryPick().include(id).call()
        return if (res.status == org.eclipse.jgit.api.CherryPickResult.CherryPickStatus.OK) GitOutput(0, "", "")
        else GitOutput(1, "", "Cherry-pick ${res.status}")
    }

    private fun cmdRevert(repo: Repository, args: List<String>): GitOutput {
        val git = Git(repo)
        if ("--abort" in args) {
            git.reset().setMode(ResetCommand.ResetType.HARD).setRef(Constants.HEAD).call()
            return GitOutput(0, "", "")
        }
        if ("--continue" in args) {
            val ident = defaultAuthor(repo)
            git.commit().setAuthor(ident).setCommitter(ident).call()
            return GitOutput(0, "", "")
        }
        val hash = args.last()
        val id = repo.resolve(hash) ?: return GitOutput(1, "", "Unknown commit: $hash")
        val res = git.revert().include(id).call()
        return if (res != null) GitOutput(0, "", "")
        else GitOutput(1, "", "Revert failed")
    }

    private fun cmdTag(repo: Repository, args: List<String>): GitOutput {
        val git = Git(repo)
        if ("-d" in args) {
            val name = args.last()
            git.tagDelete().setTags(name).call()
            return GitOutput(0, "Deleted tag $name", "")
        }
        val mIdx = args.indexOf("-m")
        val msg = if (mIdx >= 0) args.getOrNull(mIdx + 1) else null
        val positional = ArrayList<String>()
        var i = 1
        while (i < args.size) {
            val a = args[i]
            if (a == "-m") {
                i += 2
                continue
            }
            if (!a.startsWith("-")) positional.add(a)
            i++
        }
        val name = positional.firstOrNull() ?: return GitOutput(1, "", "Missing tag name")
        val target = positional.getOrNull(1)
        val cmd = git.tag().setName(name).setAnnotated(msg != null)
        if (msg != null) cmd.setMessage(msg).setTagger(defaultAuthor(repo))
        if (!target.isNullOrBlank()) {
            val id = repo.resolve(target) ?: return GitOutput(1, "", "Unknown target: $target")
            RevWalk(repo).use { cmd.setObjectId(it.parseAny(id)) }
        }
        cmd.call()
        return GitOutput(0, "", "")
    }

    // ------------------------------------------------------------------ network (fetch, pull, push, ls-remote)

    private fun cmdLsRemote(repo: Repository, args: List<String>, options: GitRunOptions, cancelled: AtomicBoolean): GitOutput {
        val remote = args.last()
        val url = repo.config.getString("remote", remote, "url") ?: remote
        val refs = Git.lsRemoteRepository()
            .setRemote(url)
            .setHeads("--heads" in args)
            .setTags("--tags" in args)
            .setCredentialsProvider(creds(options))
            .call()
        val sb = StringBuilder()
        for (r in refs) sb.append(r.objectId?.name).append('\t').append(r.name).append('\n')
        return GitOutput(0, sb.toString(), "")
    }

    private fun cmdFetch(
        repo: Repository,
        args: List<String>,
        options: GitRunOptions,
        onLog: ((String) -> Unit)?,
        cancelled: AtomicBoolean,
    ): GitOutput {
        val git = Git(repo)
        val prune = "--prune" in args
        val tags = "--tags" in args
        val remotes = if ("--all" in args) repo.remoteNames.toList() else listOfNotNull(args.lastOrNull { !it.startsWith("-") })
        for (r in remotes.ifEmpty { listOf("origin") }) {
            val cmd = git.fetch()
                .setRemote(r)
                .setRemoveDeletedRefs(prune)
                .setCredentialsProvider(creds(options))
                .setProgressMonitor(monitor(onLog, cancelled))
            if (tags) cmd.setTagOpt(org.eclipse.jgit.transport.TagOpt.FETCH_TAGS)
            cmd.call()
        }
        return GitOutput(0, "", "")
    }

    private fun cmdPull(
        repo: Repository,
        args: List<String>,
        options: GitRunOptions,
        onLog: ((String) -> Unit)?,
        cancelled: AtomicBoolean,
    ): GitOutput {
        val git = Git(repo)
        val cmd = git.pull()
            .setCredentialsProvider(creds(options))
            .setProgressMonitor(monitor(onLog, cancelled))
        when {
            "--rebase" in args -> cmd.setRebase(true)
            "--ff-only" in args -> cmd.setFastForward(MergeCommand.FastForwardMode.FF_ONLY)
            // The pull button says "merge" on purpose: do not let a rebase setting in the repository change that.
            "--no-rebase" in args -> cmd.setRebase(false)
        }
        val res = cmd.call()
        if (res.isSuccessful) {
            val upToDate = res.mergeResult?.mergeStatus == org.eclipse.jgit.api.MergeResult.MergeStatus.ALREADY_UP_TO_DATE
            return GitOutput(0, if (upToDate) "Already up to date." else "Pull complete", "")
        }
        val merge = res.mergeResult
        val rebase = res.rebaseResult
        val words = when {
            merge != null && merge.conflicts != null -> NativeMessages.mergeConflict(merge.conflicts.keys)
            merge != null && merge.failingPaths != null -> NativeMessages.localChanges(merge.failingPaths.keys)
            merge?.mergeStatus == org.eclipse.jgit.api.MergeResult.MergeStatus.NOT_SUPPORTED ->
                "The branches have diverged, so this cannot be fast-forwarded. Pull with merge or rebase instead."
            merge?.mergeStatus == org.eclipse.jgit.api.MergeResult.MergeStatus.ABORTED && "--ff-only" in args ->
                "Not possible to fast-forward: the branches have diverged. Pull with merge or rebase instead."
            rebase != null && !rebase.conflicts.isNullOrEmpty() -> NativeMessages.rebaseConflict(rebase.conflicts)
            rebase != null && rebase.status == org.eclipse.jgit.api.RebaseResult.Status.UNCOMMITTED_CHANGES ->
                "Cannot pull with rebase: you have changes that are not committed. Commit or stash them first."
            else -> merge?.mergeStatus?.toString() ?: rebase?.status?.toString() ?: "Pull failed"
        }
        return GitOutput(1, "", words)
    }

    private fun cmdPush(
        repo: Repository,
        args: List<String>,
        options: GitRunOptions,
        onLog: ((String) -> Unit)?,
        cancelled: AtomicBoolean,
    ): GitOutput {
        val git = Git(repo)
        val force = "--force" in args || "--force-with-lease" in args
        val tags = "--tags" in args
        val delete = "--delete" in args
        val setUpstream = "-u" in args
        val positional = args.drop(1).filter { !it.startsWith("-") }
        val remote = positional.getOrNull(0) ?: "origin"
        val refArg = positional.getOrNull(1)

        val cmd = git.push()
            .setRemote(remote)
            .setForce(force)
            .setCredentialsProvider(creds(options))
            .setProgressMonitor(monitor(onLog, cancelled))
        if (tags) cmd.setPushTags()
        if (delete && refArg != null) {
            val full = if (refArg.startsWith("refs/")) refArg else "refs/heads/$refArg"
            cmd.setRefSpecs(RefSpec(":$full"))
        } else if (refArg != null) {
            cmd.setRefSpecs(RefSpec(refArg))
        }
        val results = cmd.call()
        if (setUpstream) {
            val branch = repo.branch
            if (branch != null) {
                repo.config.setString("branch", branch, "remote", remote)
                repo.config.setString("branch", branch, "merge", "refs/heads/${refArg ?: branch}")
                repo.config.save()
            }
        }
        val errors = results.flatMap { it.remoteUpdates }
            .filter { it.status != org.eclipse.jgit.transport.RemoteRefUpdate.Status.OK && it.status != org.eclipse.jgit.transport.RemoteRefUpdate.Status.UP_TO_DATE }
        return if (errors.isEmpty()) GitOutput(0, "", "")
        else GitOutput(1, "", errors.joinToString("\n") { "${it.remoteName}: ${it.message ?: it.status}" })
    }
}
