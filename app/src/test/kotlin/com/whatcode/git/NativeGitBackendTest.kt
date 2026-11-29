package com.whatcode.git

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NativeGitBackendTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun runOk(cwd: File, args: List<String>, opts: GitRunOptions = GitRunOptions()): GitOutput {
        val res = NativeGitBackend.run(cwd.absolutePath, args, opts)
        assertTrue("Expected Ok for $args, got $res", res is GitResult.Ok)
        val out = (res as GitResult.Ok).value
        assertEquals("Expected exit 0 for $args, err=${out.err}", 0, out.exit)
        return out
    }

    @Test
    fun probeAlwaysReportsInstalled() {
        val p = NativeGitBackend.probe()
        assertTrue(p.installed)
        assertFalse(p.canInstall)
        assertTrue(p.version.isNotBlank())
    }

    @Test
    fun fullLocalWorkflowParsesWithGitParseAndGitDiff() {
        val repo = tmp.newFolder("repo")
        val globalCfg = tmp.newFile("gitconfig")
        NativeGitBackend.globalConfigFile = globalCfg

        runOk(repo, GitCommands.init("main"))
        runOk(repo, GitCommands.setConfig("user.name", "Ada Lovelace", global = true))
        runOk(repo, GitCommands.setConfig("user.email", "ada@example.com", global = true))

        val cfgVal = runOk(repo, GitCommands.getConfig("user.name", global = true))
        assertEquals("Ada Lovelace", cfgVal.out.trim())

        val f = File(repo, "hello.txt")
        f.writeText("line 1\nline 2\n")

        // Untracked status
        val st1 = GitParse.status(runOk(repo, GitCommands.status()).out)
        assertEquals("main", st1.branch)
        assertEquals(1, st1.unstaged.size)
        assertTrue(st1.unstaged[0].untracked)
        assertEquals("hello.txt", st1.unstaged[0].path)

        // Stage & commit
        runOk(repo, GitCommands.stage(listOf("hello.txt")))
        val st2 = GitParse.status(runOk(repo, GitCommands.status()).out)
        assertEquals(1, st2.staged.size)
        runOk(repo, GitCommands.commit(), GitRunOptions(stdin = "Initial commit\n"))

        // Modify & diff
        f.writeText("line 1\nline 2 edited\nline 3\n")
        val diffFiles = GitDiff.parse(runOk(repo, GitCommands.diff(null, staged = false)).out)
        assertEquals(1, diffFiles.size)
        assertEquals("hello.txt", diffFiles[0].path)

        // Log & show
        val commits = GitParse.log(runOk(repo, GitCommands.log(10)).out, emptySet())
        assertEquals(1, commits.size)
        assertEquals("Initial commit", commits[0].subject)
        assertEquals("Ada Lovelace", commits[0].author)

        val detail = GitParse.show(runOk(repo, GitCommands.show(commits[0].hash)).out, emptySet())
        assertNotNull(detail)
        assertEquals(1, detail!!.files.size)
        val numstat = GitParse.withNumstat(detail.files, runOk(repo, GitCommands.showNumstat(commits[0].hash)).out)
        assertEquals(2, numstat[0].added)

        // Blame
        val blame = GitParse.blame(runOk(repo, GitCommands.blame("hello.txt")).out)
        assertEquals(2, blame.size)
        assertEquals("Ada Lovelace", blame[0].author)

        // Stash push & pop
        runOk(repo, GitCommands.stashPush("wip", untracked = false))
        val stashes = GitParse.stashes(runOk(repo, GitCommands.stashes()).out)
        assertEquals(1, stashes.size)
        runOk(repo, GitCommands.stashPop("stash@{0}"))
        assertTrue(f.readText().contains("line 2 edited"))

        // Branches & tags
        runOk(repo, GitCommands.createBranch("feature", switchTo = true))
        val branches = GitParse.branches(runOk(repo, GitCommands.branches()).out)
        assertEquals("feature", branches.firstOrNull { it.current }?.name)

        runOk(repo, GitCommands.tag("v1.0", null, "Release 1.0"))
        val tags = GitParse.tags(runOk(repo, GitCommands.tags()).out)
        assertEquals(1, tags.size)
        assertEquals("v1.0", tags[0].name)

        val opState = NativeGitBackend.state(repo.absolutePath)
        assertTrue(opState.repo)
        assertFalse(opState.any)
    }
}
