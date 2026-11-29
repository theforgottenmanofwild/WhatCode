package com.whatcode.git

/** Reads what git prints into the models of GitModels. No Android here (unit tested). */
object GitParse {
    private const val NUL = '\u0000'
    private const val RS = '\u001e'
    private const val US = '\u001f'

    private val AHEAD_BEHIND = Regex("""\+(\d+) -(\d+)""")
    private val TRACK_AHEAD = Regex("""ahead (\d+)""")
    private val TRACK_BEHIND = Regex("""behind (\d+)""")
    private val STASH_SUBJECT = Regex("""^(?:WIP on|On) ([^:]+):\s?(.*)$""")
    private val NUMSTAT_BRACES = Regex("""^(.*)\{(.*) => (.*)\}(.*)$""")

    // ------------------------------------------------------------------ status

    /** `status --porcelain=v2 -z --branch`. */
    fun status(out: String): GitStatus {
        var branch: String? = null
        var oid: String? = null
        var upstream: String? = null
        var ahead = 0
        var behind = 0
        val changes = ArrayList<GitChange>()
        val parts = out.split(NUL)
        var i = 0
        while (i < parts.size) {
            val p = parts[i++]
            if (p.isEmpty()) continue
            when (p[0]) {
                '#' -> {
                    val rest = p.removePrefix("# ")
                    when {
                        rest.startsWith("branch.oid ") -> oid = rest.removePrefix("branch.oid ").takeIf { it != "(initial)" }
                        rest.startsWith("branch.head ") -> branch = rest.removePrefix("branch.head ").takeIf { it != "(detached)" }
                        rest.startsWith("branch.upstream ") -> upstream = rest.removePrefix("branch.upstream ")
                        rest.startsWith("branch.ab ") -> AHEAD_BEHIND.find(rest)?.let {
                            ahead = it.groupValues[1].toInt()
                            behind = it.groupValues[2].toInt()
                        }
                    }
                }
                '1' -> {
                    val f = p.split(' ', limit = 9)
                    if (f.size == 9 && f[1].length == 2) changes.add(GitChange(f[8], null, f[1][0], f[1][1]))
                }
                '2' -> {
                    val f = p.split(' ', limit = 10)
                    val orig = parts.getOrNull(i++)
                    if (f.size == 10 && f[1].length == 2) changes.add(GitChange(f[9], orig, f[1][0], f[1][1]))
                }
                'u' -> {
                    val f = p.split(' ', limit = 11)
                    if (f.size == 11 && f[1].length == 2) changes.add(GitChange(f[10], null, f[1][0], f[1][1], conflict = true))
                }
                '?' -> if (p.length > 2) changes.add(GitChange(p.substring(2), null, '.', '.', untracked = true))
            }
        }
        return GitStatus(branch, oid, upstream, ahead, behind, changes)
    }

    // ------------------------------------------------------------------ refs

    fun branches(out: String): List<GitBranch> {
        val list = ArrayList<GitBranch>()
        for (line in out.split('\n')) {
            if (line.isEmpty()) continue
            val f = line.split('\t', limit = 7)
            if (f.size < 7) continue
            val ref = f[1]
            val remote = ref.startsWith("refs/remotes/")
            val name = when {
                remote -> ref.removePrefix("refs/remotes/")
                ref.startsWith("refs/heads/") -> ref.removePrefix("refs/heads/")
                else -> continue
            }
            if (remote && name.endsWith("/HEAD")) continue
            val track = f[4]
            list.add(
                GitBranch(
                    name = name, remote = remote, current = f[0] == "*", sha = f[2], upstream = f[3].ifEmpty { null },
                    ahead = TRACK_AHEAD.find(track)?.groupValues?.get(1)?.toInt() ?: 0,
                    behind = TRACK_BEHIND.find(track)?.groupValues?.get(1)?.toInt() ?: 0,
                    gone = track.contains("gone"), time = f[5].toLongOrNull() ?: 0L, subject = f[6],
                ),
            )
        }
        return list
    }

    fun tags(out: String): List<GitTag> {
        val list = ArrayList<GitTag>()
        for (line in out.split('\n')) {
            if (line.isEmpty()) continue
            val f = line.split('\t', limit = 6)
            if (f.size < 6) continue
            val annotated = f[1] == "tag"
            list.add(GitTag(f[0], annotated, if (annotated && f[3].isNotEmpty()) f[3] else f[2], f[4].toLongOrNull() ?: 0L, f[5]))
        }
        return list
    }

    /** `remote -v`: one entry per remote, with its fetch and push address. */
    fun remotes(out: String): List<GitRemote> {
        val fetch = LinkedHashMap<String, String>()
        val push = HashMap<String, String>()
        for (line in out.split('\n')) {
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val name = line.substring(0, tab)
            val rest = line.substring(tab + 1)
            val open = rest.lastIndexOf(" (")
            if (open < 0) continue
            val url = rest.substring(0, open)
            when (rest.substring(open + 2).removeSuffix(")")) {
                "fetch" -> fetch[name] = url
                "push" -> push[name] = url
            }
        }
        return fetch.map { (name, url) -> GitRemote(name, url, push[name] ?: url) }
    }

    fun stashes(out: String): List<GitStash> {
        val list = ArrayList<GitStash>()
        for (line in out.split('\n')) {
            if (line.isEmpty()) continue
            val f = line.split(US, limit = 3)
            if (f.size < 3) continue
            val index = f[0].substringAfter("{", "").substringBefore("}").toIntOrNull() ?: list.size
            val m = STASH_SUBJECT.find(f[1])
            list.add(GitStash(f[0], index, m?.groupValues?.get(2) ?: f[1], f[2].toLongOrNull() ?: 0L, m?.groupValues?.get(1) ?: ""))
        }
        return list
    }

    // ------------------------------------------------------------------ commits

    /**
     * What `%D` printed (`HEAD -> main, origin/main, tag: v1`) as refs. [remotes] are the names of the remotes, which
     * is the only way to tell `origin/main` from a local branch called `feature/x`.
     */
    fun refs(decoration: String, remotes: Set<String> = emptySet()): List<GitRef> {
        if (decoration.isBlank()) return emptyList()
        val out = ArrayList<GitRef>()
        for (raw in decoration.split(", ")) {
            val d = raw.trim()
            if (d.isEmpty()) continue
            when {
                d.startsWith("HEAD -> ") -> out.add(GitRef(d.removePrefix("HEAD -> "), RefKind.BRANCH, current = true))
                d == "HEAD" -> out.add(GitRef("HEAD", RefKind.HEAD, current = true))
                d.startsWith("tag: ") -> out.add(GitRef(d.removePrefix("tag: "), RefKind.TAG))
                d.substringBefore('/') in remotes && '/' in d -> out.add(GitRef(d, RefKind.REMOTE))
                else -> out.add(GitRef(d, RefKind.BRANCH))
            }
        }
        return out
    }

    private fun commitOf(f: List<String>, subject: String, remotes: Set<String>) = GitCommit(
        hash = f[0],
        parents = f[1].split(' ').filter { it.isNotEmpty() },
        author = f[2], email = f[3], time = f[4].toLongOrNull() ?: 0L,
        refs = refs(f[5], remotes), subject = subject,
    )

    /** The output of [GitCommands.log]. */
    fun log(out: String, remotes: Set<String> = emptySet()): List<GitCommit> {
        val list = ArrayList<GitCommit>()
        for (rec in out.split(RS)) {
            val text = rec.trim('\n', '\r')
            if (text.isEmpty()) continue
            val f = text.split(US, limit = 7)
            if (f.size < 7) continue
            list.add(commitOf(f, f[6], remotes))
        }
        return list
    }

    /** The output of [GitCommands.show]: the commit, its whole message and the files it changed. */
    fun show(out: String, remotes: Set<String> = emptySet()): GitCommitDetail? {
        val a = out.indexOf(RS)
        val b = if (a >= 0) out.indexOf(RS, a + 1) else -1
        if (a < 0 || b < 0) return null
        val f = out.substring(a + 1, b).split(US, limit = 7)
        if (f.size < 7) return null
        val body = f[6].trim('\n', '\r', ' ')
        val commit = commitOf(f, body.lineSequence().firstOrNull().orEmpty(), remotes)
        return GitCommitDetail(commit, body, nameStatus(out.substring(b + 1)))
    }

    /** Lines like `M<TAB>path` and `R100<TAB>old<TAB>new`. */
    fun nameStatus(text: String): List<GitFileChange> {
        val list = ArrayList<GitFileChange>()
        for (line in text.split('\n')) {
            if (line.isBlank()) continue
            val f = line.split('\t')
            if (f.size < 2 || f[0].isEmpty()) continue
            val letter = f[0][0]
            if (!letter.isLetter()) continue
            if ((letter == 'R' || letter == 'C') && f.size >= 3) list.add(GitFileChange(letter, f[2], f[1]))
            else list.add(GitFileChange(letter, f[1], null))
        }
        return list
    }

    /** The path a `--numstat` name stands for: the new one when it is a rename (`a => b` or `d/{a => b}/f`). */
    fun numstatPath(name: String): String {
        val m = NUMSTAT_BRACES.find(name)
        if (m != null) return (m.groupValues[1] + m.groupValues[3] + m.groupValues[4]).replace("//", "/")
        return if (" => " in name) name.substringAfter(" => ") else name
    }

    /** [files] with the lines added and removed from `--numstat` output. Binary files keep -1. */
    fun withNumstat(files: List<GitFileChange>, numstat: String): List<GitFileChange> {
        val counts = HashMap<String, Pair<Int, Int>>()
        for (line in numstat.split('\n')) {
            val f = line.split('\t', limit = 3)
            if (f.size < 3) continue
            counts[numstatPath(f[2])] = (f[0].toIntOrNull() ?: -1) to (f[1].toIntOrNull() ?: -1)
        }
        return files.map { c ->
            val n = counts[c.path]
            if (n == null) c else GitFileChange(c.status, c.path, c.oldPath, n.first, n.second)
        }
    }

    fun reflog(out: String): List<GitReflogEntry> {
        val list = ArrayList<GitReflogEntry>()
        for (rec in out.split(RS)) {
            val text = rec.trim('\n', '\r')
            if (text.isEmpty()) continue
            val f = text.split(US, limit = 4)
            if (f.size < 4) continue
            list.add(GitReflogEntry(f[0], f[1], f[2], f[3].toLongOrNull() ?: 0L))
        }
        return list
    }

    // ------------------------------------------------------------------ blame

    private class BlameInfo(var author: String = "", var time: Long = 0L, var summary: String = "")

    private fun isSha(s: String): Boolean = s.length >= 40 && s.take(40).all { it in '0'..'9' || it in 'a'..'f' } && (s.length == 40 || s[40] == ' ')

    /** `blame --porcelain`. */
    fun blame(out: String): List<GitBlameLine> {
        val infos = HashMap<String, BlameInfo>()
        val lines = ArrayList<GitBlameLine>()
        var sha = ""
        var finalLine = 0
        var info = BlameInfo()
        for (line in out.split('\n')) {
            if (line.startsWith('\t')) {
                lines.add(GitBlameLine(finalLine, sha, info.author, info.time, info.summary, line.substring(1)))
                continue
            }
            if (isSha(line)) {
                val p = line.split(' ')
                sha = p[0]
                finalLine = p.getOrNull(2)?.toIntOrNull() ?: 0
                info = infos.getOrPut(sha) { BlameInfo() }
                continue
            }
            when {
                line.startsWith("author ") -> info.author = line.removePrefix("author ")
                line.startsWith("author-time ") -> info.time = line.removePrefix("author-time ").toLongOrNull() ?: 0L
                line.startsWith("summary ") -> info.summary = line.removePrefix("summary ")
            }
        }
        return lines
    }
}
