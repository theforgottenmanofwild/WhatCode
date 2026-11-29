package com.whatcode.git

/** One path that git reports in `status`. [x] is the letter for the index, [y] the one for the work tree ('.' for none). */
class GitChange(
    val path: String,
    /** Where a renamed or copied file came from. */
    val origPath: String?,
    val x: Char,
    val y: Char,
    val untracked: Boolean = false,
    val conflict: Boolean = false,
) {
    val staged: Boolean get() = !untracked && !conflict && x != '.'
    val unstaged: Boolean get() = !untracked && !conflict && y != '.'

    /** The name without its folder. */
    val name: String get() = path.substringAfterLast('/')

    /** The folder, or "". */
    val folder: String get() = if ('/' in path) path.substringBeforeLast('/') else ""

    /** The letter shown for the staged side. */
    val stagedLetter: Char get() = x

    /** The letter shown for the side that is not staged: U for a file git does not know yet, C for a conflict. */
    val workLetter: Char get() = if (untracked) 'U' else if (conflict) 'C' else y
}

/** The summary `status` gives: the branch, how it stands to its upstream and every path that differs. */
class GitStatus(
    /** The branch name, or null when HEAD is detached. */
    val branch: String?,
    /** The commit HEAD is on, or null in a repository with no commit yet. */
    val oid: String?,
    val upstream: String?,
    val ahead: Int,
    val behind: Int,
    val changes: List<GitChange>,
) {
    val detached: Boolean get() = branch == null
    val staged: List<GitChange> get() = changes.filter { it.staged }
    val unstaged: List<GitChange> get() = changes.filter { it.unstaged || it.untracked }
    val conflicts: List<GitChange> get() = changes.filter { it.conflict }
    val clean: Boolean get() = changes.isEmpty()

    /** The branch for a title: its name, or the start of the commit when HEAD is detached. */
    fun title(): String = branch ?: ("detached at " + (oid?.take(7) ?: "nothing"))
}

/** One branch of the repository, local or remote. */
class GitBranch(
    /** `main`, or `origin/main` for a remote one. */
    val name: String,
    val remote: Boolean,
    val current: Boolean,
    val sha: String,
    val upstream: String?,
    val ahead: Int,
    val behind: Int,
    /** The upstream branch was deleted on the remote. */
    val gone: Boolean,
    /** Seconds since 1970 of its last commit. */
    val time: Long,
    val subject: String,
) {
    /** For a remote branch, the part after the remote's name. */
    val shortName: String get() = if (remote) name.substringAfter('/') else name
    val remoteName: String get() = if (remote) name.substringBefore('/') else ""
}

enum class RefKind { HEAD, BRANCH, REMOTE, TAG }

/** A name that points at a commit, as `log` decorates it. */
class GitRef(val name: String, val kind: RefKind, val current: Boolean = false)

class GitCommit(
    val hash: String,
    val parents: List<String>,
    val author: String,
    val email: String,
    /** Seconds since 1970. */
    val time: Long,
    val refs: List<GitRef>,
    val subject: String,
) {
    val short: String get() = hash.take(7)
    val isMerge: Boolean get() = parents.size > 1
}

/** A file a commit or a stash changed. [status] is A, M, D, R, C or T. */
class GitFileChange(val status: Char, val path: String, val oldPath: String?, val added: Int = -1, val removed: Int = -1)

class GitCommitDetail(val commit: GitCommit, val body: String, val files: List<GitFileChange>)

class GitStash(
    /** `stash@{0}`. */
    val ref: String,
    val index: Int,
    val message: String,
    val time: Long,
    /** The branch it was made on, or "". */
    val branch: String,
)

class GitTag(val name: String, val annotated: Boolean, val sha: String, val time: Long, val subject: String)

class GitRemote(val name: String, val fetchUrl: String, val pushUrl: String)

/** One step of the reflog: where HEAD was and what moved it (`commit: fix`, `checkout: moving from a to b`). */
class GitReflogEntry(val hash: String, val ref: String, val message: String, val time: Long) {
    val short: String get() = hash.take(7)
}

/** One line of a file with the commit that last changed it. */
class GitBlameLine(val line: Int, val sha: String, val author: String, val time: Long, val summary: String, val text: String) {
    val short: String get() = sha.take(7)
    val uncommitted: Boolean get() = sha.all { it == '0' }
}
