package com.whatcode.git

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitParseTest {
    private val RS = "\u001e"
    private val US = "\u001f"

    @Test
    fun statusBranchAndChanges() {
        val out = "# branch.oid abc123\u0000# branch.head main\u0000# branch.upstream origin/main\u0000# branch.ab +2 -1\u0000" +
            "1 M. N... 100644 100644 100644 aaa bbb staged.txt\u0000" +
            "1 .M N... 100644 100644 100644 aaa bbb work dir/changed.txt\u0000" +
            "2 R. N... 100644 100644 100644 aaa bbb R100 new.txt\u0000old.txt\u0000" +
            "u UU N... 100644 100644 100644 100644 a b c both.txt\u0000" +
            "? new/file.txt\u0000"
        val s = GitParse.status(out)
        assertEquals("main", s.branch)
        assertEquals("origin/main", s.upstream)
        assertEquals(2, s.ahead)
        assertEquals(1, s.behind)
        assertEquals(5, s.changes.size)
        assertEquals(2, s.staged.size)
        assertEquals("old.txt", s.changes[2].origPath)
        assertEquals("new.txt", s.changes[2].path)
        assertEquals("work dir/changed.txt", s.unstaged[0].path)
        assertEquals(1, s.conflicts.size)
        assertEquals('C', s.conflicts[0].workLetter)
        assertEquals('U', s.changes[4].workLetter)
        assertFalse(s.clean)
    }

    @Test
    fun statusInitialAndDetached() {
        val s = GitParse.status("# branch.oid (initial)\u0000# branch.head (detached)\u0000")
        assertNull(s.oid)
        assertTrue(s.detached)
        assertTrue(s.clean)
        assertEquals("detached at nothing", s.title())
    }

    @Test
    fun branchesParse() {
        val out = "*\trefs/heads/main\tabc1234\torigin/main\t[ahead 2, behind 1]\t1700000000\tFix thing\n" +
            " \trefs/heads/feature/x\tdef5678\t\t\t1690000000\tWork\n" +
            " \trefs/remotes/origin/HEAD\tabc1234\t\t\t1700000000\tFix thing\n" +
            " \trefs/remotes/origin/main\tabc1234\t\t\t1700000000\tFix thing\n" +
            " \trefs/heads/old\t1112223\torigin/old\t[gone]\t1600000000\tOld\n"
        val b = GitParse.branches(out)
        assertEquals(4, b.size)
        assertTrue(b[0].current)
        assertEquals(2, b[0].ahead)
        assertEquals(1, b[0].behind)
        assertEquals("feature/x", b[1].name)
        assertTrue(b[2].remote)
        assertEquals("main", b[2].shortName)
        assertEquals("origin", b[2].remoteName)
        assertTrue(b[3].gone)
    }

    @Test
    fun logAndRefs() {
        val out = "${RS}aaa${US}bbb ccc${US}Ann${US}a@x${US}1700000000${US}HEAD -> main, origin/main, tag: v1, feature/x${US}Merge it\n" +
            "${RS}bbb${US}${US}Bob${US}b@x${US}1600000000${US}${US}Root | pipe"
        val log = GitParse.log(out, setOf("origin"))
        assertEquals(2, log.size)
        assertEquals(listOf("bbb", "ccc"), log[0].parents)
        assertTrue(log[0].isMerge)
        val refs = log[0].refs
        assertEquals(4, refs.size)
        assertTrue(refs[0].current && refs[0].kind == RefKind.BRANCH)
        assertEquals(RefKind.REMOTE, refs[1].kind)
        assertEquals(RefKind.TAG, refs[2].kind)
        assertEquals(RefKind.BRANCH, refs[3].kind)
        assertEquals("Root | pipe", log[1].subject)
        assertTrue(log[1].parents.isEmpty())
    }

    @Test
    fun showDetailWithFiles() {
        val out = "${RS}aaa${US}bbb${US}Ann${US}a@x${US}1700000000${US}HEAD -> main${US}Subject line\n\nBody text\nmore${RS}\n\nM\tsrc/a.kt\nA\tb.txt\nR087\told.txt\tnew.txt\n"
        val d = GitParse.show(out)!!
        assertEquals("Subject line", d.commit.subject)
        assertTrue(d.body.endsWith("more"))
        assertEquals(3, d.files.size)
        assertEquals('R', d.files[2].status)
        assertEquals("old.txt", d.files[2].oldPath)
        assertEquals("new.txt", d.files[2].path)
    }

    @Test
    fun numstatMerges() {
        val files = listOf(GitFileChange('M', "a.kt", null), GitFileChange('R', "dir/new.txt", "dir/old.txt"), GitFileChange('A', "bin.png", null))
        val merged = GitParse.withNumstat(files, "3\t1\ta.kt\n0\t0\tdir/{old.txt => new.txt}\n-\t-\tbin.png\n")
        assertEquals(3, merged[0].added)
        assertEquals(1, merged[0].removed)
        assertEquals(0, merged[1].added)
        assertEquals(-1, merged[2].added)
        assertEquals("dir/new.txt", GitParse.numstatPath("dir/{old.txt => new.txt}"))
        assertEquals("b", GitParse.numstatPath("a => b"))
    }

    @Test
    fun stashesTagsRemotesReflog() {
        val st = GitParse.stashes("stash@{0}${US}On main: my work${US}1700000000\nstash@{1}${US}WIP on dev: abc fix${US}1600000000\n")
        assertEquals("my work", st[0].message)
        assertEquals("main", st[0].branch)
        assertEquals(1, st[1].index)
        assertEquals("abc fix", st[1].message)

        val tags = GitParse.tags("v1\ttag\tabc\tdef\t1700000000\tRelease\nlight\tcommit\t999\t\t1600000000\tmsg\n")
        assertTrue(tags[0].annotated)
        assertEquals("def", tags[0].sha)
        assertEquals("999", tags[1].sha)

        val r = GitParse.remotes("origin\thttps://x/y.git (fetch)\norigin\thttps://x/y.git (push)\nup\tgit@h:a/b (fetch)\n")
        assertEquals(2, r.size)
        assertEquals("https://x/y.git", r[0].pushUrl)
        assertEquals("git@h:a/b", r[1].pushUrl)

        val log = GitParse.reflog("${RS}abc${US}HEAD@{0}${US}commit: fix${US}1700000000\n${RS}def${US}HEAD@{1}${US}checkout: moving from a to b${US}1690000000\n")
        assertEquals(2, log.size)
        assertEquals("checkout: moving from a to b", log[1].message)
    }

    @Test
    fun blameContinuationLines() {
        val sha1 = "a".repeat(40)
        val sha2 = "0".repeat(40)
        val out = "$sha1 1 1 2\nauthor Ann\nauthor-time 1700000000\nsummary First\nfilename f.txt\n\tline one\n" +
            "$sha1 2 2\n\tline two\n" +
            "$sha2 3 3 1\nauthor Not Committed Yet\nauthor-time 1700000100\nsummary Version of f.txt\nfilename f.txt\n\tline three\n"
        val b = GitParse.blame(out)
        assertEquals(3, b.size)
        assertEquals("Ann", b[1].author)
        assertEquals("line two", b[1].text)
        assertEquals(2, b[1].line)
        assertTrue(b[2].uncommitted)
    }
}
