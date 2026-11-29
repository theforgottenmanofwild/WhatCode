package com.whatcode.git

/**
 * The git command lines the app runs, one function for each, so that what is run is written in one place and is
 * unit tested. Every list starts with the subcommand (the server refuses anything else) and puts file names after `--`.
 * No Android here.
 */
object GitCommands {
    const val RS = "\u001e"
    const val US = "\u001f"

    private val NETWORK = setOf("fetch", "pull", "push", "clone", "ls-remote")

    /** True for the commands that talk to a remote: they take long, and may ask for a login. */
    fun isNetwork(args: List<String>): Boolean = args.firstOrNull() in NETWORK

    // ------------------------------------------------------------------ looking

    fun status(): List<String> = listOf("status", "--porcelain=v2", "-z", "--branch", "--untracked-files=all")

    fun topLevel(): List<String> = listOf("rev-parse", "--show-toplevel")

    fun hasCommits(): List<String> = listOf("rev-parse", "-q", "--verify", "HEAD")

    fun branches(): List<String> = listOf(
        "for-each-ref", "--format=%(HEAD)%09%(refname)%09%(objectname:short)%09%(upstream:short)%09%(upstream:track)%09" +
            "%(committerdate:unix)%09%(contents:subject)",
        "refs/heads", "refs/remotes",
    )

    fun tags(): List<String> = listOf(
        "for-each-ref", "--sort=-creatordate",
        "--format=%(refname:short)%09%(objecttype)%09%(objectname:short)%09%(*objectname:short)%09%(creatordate:unix)%09%(contents:subject)",
        "refs/tags",
    )

    fun remotes(): List<String> = listOf("remote", "-v")

    fun stashes(): List<String> = listOf("stash", "list", "--format=%gd$US%gs$US%ct")

    /** The history: [limit] commits after skipping [skip], newest first, in an order a graph can be drawn from. */
    fun log(
        limit: Int,
        skip: Int = 0,
        all: Boolean = true,
        path: String? = null,
        author: String? = null,
        grep: String? = null,
        follow: Boolean = false,
    ): List<String> {
        val a = arrayListOf("log", "--date-order", "-n", limit.toString())
        if (skip > 0) a.add("--skip=$skip")
        if (all && path == null) a.add("--all")
        if (follow && path != null) a.add("--follow")
        if (!author.isNullOrBlank()) {
            a.add("--author=$author")
            a.add("-i")
        }
        if (!grep.isNullOrBlank()) {
            a.add("--grep=$grep")
            a.add("-i")
        }
        a.add("--format=${RS}%H$US%P$US%an$US%ae$US%at$US%D$US%s")
        if (path != null) {
            a.add("--")
            a.add(path)
        }
        return a
    }

    /** One commit with its whole message and the files it changed (against its first parent when it is a merge). */
    fun show(hash: String): List<String> = listOf(
        "show", "--first-parent", "-m", "-M", "--name-status", "--no-color",
        "--format=${RS}%H$US%P$US%an$US%ae$US%at$US%D$US%B$RS", hash,
    )

    /** The lines added and removed in each file of a commit, as `added TAB removed TAB path`. */
    fun showNumstat(hash: String): List<String> = listOf("show", "--first-parent", "-m", "-M", "--numstat", "--format=", hash)

    fun blame(path: String, rev: String? = null): List<String> {
        val a = arrayListOf("blame", "--porcelain", "-w")
        if (rev != null) a.add(rev)
        a.add("--")
        a.add(path)
        return a
    }

    /** Where HEAD has been, newest first: what `git reflog` shows, in a format a parser can read. */
    fun reflog(limit: Int, skip: Int = 0): List<String> {
        val a = arrayListOf("log", "-g", "-n", limit.toString())
        if (skip > 0) a.add("--skip=$skip")
        a.add("--format=${RS}%H$US%gd$US%gs$US%ct")
        return a
    }

    // ------------------------------------------------------------------ diffs

    private fun diffBase(context: Int, ignoreSpace: Boolean): ArrayList<String> {
        val a = arrayListOf("diff", "--no-color", "--no-ext-diff", "-U${context.coerceIn(0, 100)}")
        if (ignoreSpace) a.add("-w")
        return a
    }

    /** What changed in the work tree (or, with [staged], in the index) for one file, or for all when [path] is null. */
    fun diff(path: String?, staged: Boolean, context: Int = 3, ignoreSpace: Boolean = false): List<String> {
        val a = diffBase(context, ignoreSpace)
        if (staged) a.add("--cached")
        a.add("-M")
        if (path != null) {
            a.add("--")
            a.add(path)
        }
        return a
    }

    /** Everything that differs between the work tree and HEAD (staged and not), for one file or for all. */
    fun diffHead(path: String?, context: Int = 3, ignoreSpace: Boolean = false): List<String> {
        val a = diffBase(context, ignoreSpace)
        a.add("-M")
        a.add("HEAD")
        if (path != null) {
            a.add("--")
            a.add(path)
        }
        return a
    }

    /** A file git does not know yet, shown as all added. Git exits with 1 when the file differs, which is normal. */
    fun diffUntracked(path: String, context: Int = 3): List<String> =
        diffBase(context, false) + listOf("--no-index", "--", "/dev/null", path)

    /** What one commit changed in [path] (or everywhere), against its first parent. */
    fun diffCommit(hash: String, path: String?, context: Int = 3, ignoreSpace: Boolean = false): List<String> {
        val a = arrayListOf("show", "--first-parent", "-m", "--no-color", "--no-ext-diff", "-U${context.coerceIn(0, 100)}", "-M", "--format=")
        if (ignoreSpace) a.add("-w")
        a.add(hash)
        if (path != null) {
            a.add("--")
            a.add(path)
        }
        return a
    }

    /** What changed between two commits (or any two names; an empty [to] is the work tree), in one file or everywhere. */
    fun diffBetween(from: String, to: String, path: String?, context: Int = 3, ignoreSpace: Boolean = false): List<String> {
        val a = diffBase(context, ignoreSpace)
        a.add("-M")
        a.add(from)
        // No second name compares with the files as they are now.
        if (to.isNotEmpty()) a.add(to)
        if (path != null) {
            a.add("--")
            a.add(path)
        }
        return a
    }

    /** What a stash holds, against the commit it was made on. */
    fun diffStash(ref: String, path: String?, context: Int = 3): List<String> {
        val a = diffBase(context, false)
        a.add("-M")
        a.add("$ref^1")
        a.add(ref)
        if (path != null) {
            a.add("--")
            a.add(path)
        }
        return a
    }

    /** The files git did not know yet that a stash holds: they are in a commit of their own, when there are any. */
    fun diffStashUntracked(ref: String, context: Int = 3): List<String> = diffCommit("$ref^3", null, context)

    /** Puts a patch on stdin into the index (or, with [reverse], takes it out of it). */
    fun applyToIndex(reverse: Boolean): List<String> =
        arrayListOf("apply", "--cached", "--recount", "--whitespace=nowarn").also { if (reverse) it.add("-R") }

    /** Puts a patch on stdin into the work tree in reverse: it throws those changes away. */
    fun discardPatch(): List<String> = listOf("apply", "-R", "--recount", "--whitespace=nowarn")

    // ------------------------------------------------------------------ staging and committing

    fun stage(paths: List<String>): List<String> = listOf("add", "--") + paths

    fun stageAll(): List<String> = listOf("add", "-A")

    fun unstage(paths: List<String>): List<String> = listOf("reset", "-q", "--") + paths

    fun unstageAll(): List<String> = listOf("reset", "-q")

    /** Puts the work tree copy of tracked files back to what the index has. */
    fun discard(paths: List<String>): List<String> = listOf("restore", "--") + paths

    fun discardAllTracked(): List<String> = listOf("restore", "--", ".")

    /** Puts a file back the way it was in [rev] (in the work tree and the index). */
    fun restoreFrom(rev: String, path: String): List<String> = listOf("checkout", rev, "--", path)

    /** Stops tracking files without deleting them. */
    fun untrack(paths: List<String>): List<String> = listOf("rm", "-r", "--cached", "--") + paths

    /** The branches a remote has, to see that its address and the login work. */
    fun lsRemote(remote: String): List<String> = listOf("ls-remote", "--heads", remote)

    /** Deletes files git does not know. Folders go too, with [dirs]. */
    fun removeUntracked(paths: List<String>, dirs: Boolean = false): List<String> =
        arrayListOf("clean", "-f").also { if (dirs) it.add("-d") }.also { it.add("--") }.also { it.addAll(paths) }

    fun cleanAll(): List<String> = listOf("clean", "-f", "-d")

    /** Takes one side of a conflict for a file: `ours` or `theirs`. */
    fun takeSide(side: String, path: String): List<String> = listOf("checkout", "--$side", "--", path)

    /** Writes a patch from stdin to the file in the work tree. */
    fun applyToWorkTree(): List<String> = listOf("apply", "--whitespace=nowarn")

    /** Settles a conflict by deleting the file. */
    fun removeFile(path: String): List<String> = listOf("rm", "-f", "--", path)

    /** Two lines: the way up to the top of the repository (`../../`), and where the folder is below it (`app/src/`). */
    fun place(): List<String> = listOf("rev-parse", "--show-cdup", "--show-prefix")

    /** A file as the last commit has it; [name] is looked for in the folder the command runs in. */
    fun showAtHead(name: String): List<String> = listOf("show", "HEAD:./$name")

    /** The message goes on stdin (see [GitRunOptions.stdin]). */
    fun commit(amend: Boolean = false, signoff: Boolean = false, allowEmpty: Boolean = false, all: Boolean = false): List<String> {
        val a = arrayListOf("commit", "-F", "-")
        if (amend) a.add("--amend")
        if (signoff) a.add("--signoff")
        if (allowEmpty) a.add("--allow-empty")
        if (all) a.add("--all")
        return a
    }

    fun amendKeepMessage(): List<String> = listOf("commit", "--amend", "--no-edit")

    fun lastMessage(): List<String> = listOf("log", "-1", "--format=%B")

    // ------------------------------------------------------------------ branches

    fun switchTo(name: String): List<String> = listOf("switch", name)

    /** A local branch that follows a remote one, and is switched to. */
    fun switchTrack(remoteBranch: String): List<String> = listOf("switch", "--track", remoteBranch)

    fun detach(target: String): List<String> = listOf("switch", "--detach", target)

    fun createBranch(name: String, start: String? = null, switchTo: Boolean = true): List<String> {
        val a = if (switchTo) arrayListOf("switch", "-c", name) else arrayListOf("branch", name)
        if (!start.isNullOrBlank()) a.add(start)
        return a
    }

    fun deleteBranch(name: String, force: Boolean): List<String> = listOf("branch", if (force) "-D" else "-d", name)

    fun deleteRemoteBranch(remote: String, branch: String): List<String> = listOf("push", "--progress", remote, "--delete", branch)

    fun renameBranch(old: String, new: String): List<String> = listOf("branch", "-m", old, new)

    fun setUpstream(branch: String, upstream: String): List<String> = listOf("branch", "--set-upstream-to=$upstream", branch)

    fun merge(branch: String, noFastForward: Boolean = false, squash: Boolean = false): List<String> {
        val a = arrayListOf("merge", "--no-edit")
        if (noFastForward) a.add("--no-ff")
        if (squash) a.add("--squash")
        a.add(branch)
        return a
    }

    fun rebase(onto: String): List<String> = listOf("rebase", onto)

    fun cherryPick(hash: String): List<String> = listOf("cherry-pick", hash)

    fun revert(hash: String): List<String> = listOf("revert", "--no-edit", hash)

    /** Continue, skip or abort what is in progress: [operation] is merge, rebase, cherry-pick or revert. */
    fun operation(operation: String, step: String): List<String> = listOf(operation, "--$step")

    /** [mode] is soft, mixed or hard. */
    fun reset(mode: String, target: String): List<String> = listOf("reset", "--$mode", target)

    // ------------------------------------------------------------------ stashes and tags

    fun stashPush(message: String, untracked: Boolean, keepIndex: Boolean = false): List<String> {
        val a = arrayListOf("stash", "push")
        if (untracked) a.add("-u")
        if (keepIndex) a.add("--keep-index")
        if (message.isNotBlank()) {
            a.add("-m")
            a.add(message)
        }
        return a
    }

    fun stashPop(ref: String): List<String> = listOf("stash", "pop", "--index", ref)

    fun stashApply(ref: String): List<String> = listOf("stash", "apply", "--index", ref)

    fun stashDrop(ref: String): List<String> = listOf("stash", "drop", ref)

    fun stashBranch(name: String, ref: String): List<String> = listOf("stash", "branch", name, ref)

    fun tag(name: String, target: String?, message: String?): List<String> {
        val a = arrayListOf("tag")
        if (!message.isNullOrBlank()) {
            a.add("-a")
            a.add(name)
            a.add("-m")
            a.add(message)
        } else {
            a.add(name)
        }
        if (!target.isNullOrBlank()) a.add(target)
        return a
    }

    fun deleteTag(name: String): List<String> = listOf("tag", "-d", name)

    fun pushTag(remote: String, name: String): List<String> = listOf("push", "--progress", remote, "refs/tags/$name")

    fun deleteRemoteTag(remote: String, name: String): List<String> = listOf("push", "--progress", remote, "--delete", "refs/tags/$name")

    // ------------------------------------------------------------------ remotes

    fun addRemote(name: String, url: String): List<String> = listOf("remote", "add", name, url)

    fun removeRemote(name: String): List<String> = listOf("remote", "remove", name)

    fun renameRemote(old: String, new: String): List<String> = listOf("remote", "rename", old, new)

    fun setRemoteUrl(name: String, url: String): List<String> = listOf("remote", "set-url", name, url)

    fun fetch(remote: String? = null, prune: Boolean = true, tags: Boolean = false): List<String> {
        val a = arrayListOf("fetch", "--progress")
        if (prune) a.add("--prune")
        if (tags) a.add("--tags")
        if (remote == null) a.add("--all") else a.add(remote)
        return a
    }

    /** [mode] is merge, rebase or ff-only. */
    fun pull(mode: String): List<String> = listOf(
        "pull", "--progress",
        when (mode) {
            "rebase" -> "--rebase"
            "ff-only" -> "--ff-only"
            else -> "--no-rebase"
        },
    )

    fun push(remote: String? = null, branch: String? = null, setUpstream: Boolean = false, force: Boolean = false, tags: Boolean = false): List<String> {
        val a = arrayListOf("push", "--progress")
        if (setUpstream) a.add("-u")
        if (force) a.add("--force-with-lease")
        if (tags) a.add("--tags")
        if (remote != null) a.add(remote)
        if (branch != null) a.add(branch)
        return a
    }

    fun clone(url: String, folder: String?): List<String> {
        val a = arrayListOf("clone", "--progress", "--", url)
        if (!folder.isNullOrBlank()) a.add(folder)
        return a
    }

    fun init(branch: String?): List<String> {
        val a = arrayListOf("init")
        if (!branch.isNullOrBlank()) {
            a.add("-b")
            a.add(branch)
        }
        return a
    }

    // ------------------------------------------------------------------ settings

    fun getConfig(key: String, global: Boolean = true): List<String> =
        arrayListOf("config").also { if (global) it.add("--global") }.also { it.addAll(listOf("--get", key)) }

    fun setConfig(key: String, value: String, global: Boolean = true): List<String> =
        arrayListOf("config").also { if (global) it.add("--global") }.also { it.addAll(listOf(key, value)) }

    fun unsetConfig(key: String, global: Boolean = true): List<String> =
        arrayListOf("config").also { if (global) it.add("--global") }.also { it.addAll(listOf("--unset", key)) }

    /** True for a name git accepts for a branch or a tag (see git-check-ref-format); a quick check before asking git. */
    fun validRefName(name: String): Boolean {
        if (name.isEmpty() || name.length > 200) return false
        if (name.startsWith("-") || name.startsWith("/") || name.endsWith("/") || name.endsWith(".") || name.endsWith(".lock")) return false
        if (".." in name || "//" in name || "@{" in name || name == "@") return false
        if (name.any { it <= ' ' || it == '~' || it == '^' || it == ':' || it == '?' || it == '*' || it == '[' || it == '\\' || it.code == 127 }) return false
        return name.split('/').none { it.startsWith(".") || it.endsWith(".lock") }
    }
}
