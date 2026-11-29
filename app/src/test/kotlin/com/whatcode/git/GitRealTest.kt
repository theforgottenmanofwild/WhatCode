package com.whatcode.git

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Runs the real git (when the machine has one) to see that the command lines, parsers and patches work together. */
class GitRealTest {
    private lateinit var dir: File

    private class Out(val code: Int, val out: String, val err: String)

    private fun git(args: List<String>, stdin: String = ""): Out {
        val p = ProcessBuilder(listOf("git") + args).directory(dir).redirectErrorStream(false).start()
        if (stdin.isNotEmpty()) p.outputStream.use { it.write(stdin.toByteArray()) } else p.outputStream.close()
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        val err = p.errorStream.readBytes().toString(Charsets.UTF_8)
        return Out(p.waitFor(), out, err)
    }

    @Before
    fun setUp() {
        val ok = runCatching { ProcessBuilder("git", "--version").start().waitFor() == 0 }.getOrDefault(false)
        assumeTrue("git is not installed here", ok)
        dir = Files.createTempDirectory("wc-git").toFile()
        dir.deleteOnExit()
        git(GitCommands.init("main"))
        git(listOf("config", "user.email", "t@example.com"))
        git(listOf("config", "user.name", "Tester"))
        git(listOf("config", "commit.gpgsign", "false"))
    }

    private fun write(name: String, text: String) {
        val f = File(dir, name)
        f.parentFile.mkdirs()
        f.writeText(text)
    }

    private fun commit(msg: String): Out = git(GitCommands.commit(), msg)

    @Test
    fun statusLogAndShow() {
        write("a.txt", "one\ntwo\nthree\n")
        git(GitCommands.stageAll())
        assertEquals(0, commit("First commit\n\nWith a body").code)
        write("a.txt", "one\nTWO\nthree\n")
        write("dir with space/b.txt", "new\n")
        val st = GitParse.status(git(GitCommands.status()).out)
        assertEquals("main", st.branch)
        assertEquals(2, st.changes.size)
        assertTrue(st.changes.any { it.path == "dir with space/b.txt" && it.untracked })
        assertTrue(st.changes.any { it.path == "a.txt" && it.unstaged })

        val log = GitParse.log(git(GitCommands.log(10)).out)
        assertEquals(1, log.size)
        assertEquals("First commit", log[0].subject)
        assertTrue(log[0].refs.any { it.name == "main" && it.current })

        val detail = GitParse.show(git(GitCommands.show(log[0].hash)).out)!!
        assertTrue(detail.body.contains("With a body"))
        assertEquals("a.txt", detail.files[0].path)

        val rl = GitParse.reflog(git(GitCommands.reflog(10)).out)
        assertEquals(1, rl.size)
        assertTrue(rl[0].message.startsWith("commit"))
    }

    @Test
    fun stageOneHunkAndSomeLines() {
        val base = (1..30).joinToString("\n") { "line $it" } + "\n"
        write("f.txt", base)
        git(GitCommands.stageAll())
        commit("base")
        // Two distant edits: a hunk each, and the first one has a removal plus two additions.
        val edited = base.replace("line 3\n", "line 3 changed\nextra a\nextra b\n").replace("line 28\n", "line 28 changed\n")
        write("f.txt", edited)

        val files = GitDiff.parse(git(GitCommands.diff("f.txt", staged = false)).out)
        assertEquals(1, files.size)
        val f = files[0]
        assertEquals(2, f.hunks.size)

        // Stage only the second hunk.
        var r = git(GitCommands.applyToIndex(false), GitDiff.patchForHunk(f, f.hunks[1]))
        assertEquals(r.err, 0, r.code)
        var staged = GitDiff.parse(git(GitCommands.diff("f.txt", staged = true)).out)[0]
        assertEquals(1, staged.hunks.size)
        assertTrue(staged.hunks[0].lines.any { it.added && it.text == "line 28 changed" })

        // In the first hunk stage only the added "extra a" line.
        val first = f.hunks[0]
        val idx = first.lines.indexOfFirst { it.added && it.text == "extra a" }
        val p = GitDiff.patchForLines(f, first, setOf(idx), reverse = false)!!
        r = git(GitCommands.applyToIndex(false), p)
        assertEquals(r.err, 0, r.code)
        staged = GitDiff.parse(git(GitCommands.diff("f.txt", staged = true)).out)[0]
        val addedTexts = staged.hunks.flatMap { h -> h.lines.filter { it.added }.map { it.text } }.toSet()
        assertTrue(addedTexts.contains("extra a"))
        assertTrue(!addedTexts.contains("extra b"))
        assertTrue(!addedTexts.contains("line 3 changed"))

        // Unstage that line again from the staged diff, then discard the second hunk from the work tree.
        val sf = GitDiff.parse(git(GitCommands.diff("f.txt", staged = true)).out)[0]
        val sh = sf.hunks.first { h -> h.lines.any { it.text == "extra a" } }
        val si = sh.lines.indexOfFirst { it.text == "extra a" }
        r = git(GitCommands.applyToIndex(true), GitDiff.patchForLines(sf, sh, setOf(si), reverse = true)!!)
        assertEquals(r.err, 0, r.code)
        val after = GitDiff.parse(git(GitCommands.diff("f.txt", staged = true)).out)[0]
        assertTrue(after.hunks.flatMap { it.lines }.none { it.text == "extra a" })

        val work = GitDiff.parse(git(GitCommands.diff("f.txt", staged = false)).out)[0]
        // The second hunk is staged already, so the work tree diff has the first one: throw it away.
        val firstWork = work.hunks[0]
        r = git(GitCommands.discardPatch(), GitDiff.patchForHunk(work, firstWork))
        assertEquals(r.err, 0, r.code)
        assertTrue(!File(dir, "f.txt").readText().contains("extra a"))
    }

    @Test
    fun blameAndBranches() {
        write("b.txt", "x\ny\n")
        git(GitCommands.stageAll())
        commit("add b")
        write("b.txt", "x\ny\nz\n")
        val bl = GitParse.blame(git(GitCommands.blame("b.txt")).out)
        assertEquals(3, bl.size)
        assertEquals("Tester", bl[0].author)
        assertEquals("add b", bl[0].summary)
        assertTrue(bl[2].uncommitted)

        git(GitCommands.createBranch("feature/x"))
        val br = GitParse.branches(git(GitCommands.branches()).out)
        assertEquals(2, br.size)
        assertTrue(br.first { it.current }.name == "feature/x")
    }

    @Test
    fun untrackedDiffAndConflicts() {
        write("c.txt", "base\n")
        git(GitCommands.stageAll())
        commit("base")
        write("new.txt", "hello\nworld\n")
        val d = git(GitCommands.diffUntracked("new.txt"))
        assertEquals(1, d.code) // git exits with 1 when the files differ
        val f = GitDiff.parse(d.out)[0]
        assertTrue(f.isNew)
        assertEquals("new.txt", f.path)
        assertEquals(2, f.added)

        git(GitCommands.createBranch("other"))
        write("c.txt", "other side\n")
        git(GitCommands.stageAll())
        commit("other")
        git(GitCommands.switchTo("main"))
        write("c.txt", "main side\n")
        git(GitCommands.stageAll())
        commit("main")
        val m = git(GitCommands.merge("other"))
        assertTrue(m.code != 0)
        val st = GitParse.status(git(GitCommands.status()).out)
        assertEquals(1, st.conflicts.size)
        val text = File(dir, "c.txt").readText()
        assertTrue(GitConflicts.hasMarkers(text))
        val resolved = GitConflicts.resolveAll(text, ConflictChoice.THEIRS)
        assertEquals("other side\n", resolved)
    }

    @Test
    fun aConflictIsSettledByRewritingTheFileWithAPatch() {
        // A name with a space, Windows line endings and no newline at the end are the awkward cases.
        for ((n, base) in listOf("plain.txt" to "a\nbase\nz\n", "dir with space/w.txt" to "a\r\nbase\r\nz")) {
            write(n, base)
            git(GitCommands.stageAll())
            commit("base $n")
            git(GitCommands.createBranch("other-${n.length}"))
            write(n, base.replace("base", "theirs"))
            git(GitCommands.stageAll())
            commit("theirs")
            git(GitCommands.switchTo("main"))
            write(n, base.replace("base", "ours"))
            git(GitCommands.stageAll())
            commit("ours")
            assertTrue(git(GitCommands.merge("other-${n.length}")).code != 0)

            val diff = GitDiff.parse(git(GitCommands.diffUntracked(n, 0)).out)[0]
            val read = GitConflicts.textOf(diff)!!
            assertEquals(File(dir, n).readText(), read)
            val settled = GitConflicts.resolveOne(read, 0, ConflictChoice.BOTH)
            val r = git(GitCommands.applyToWorkTree(), GitConflicts.rewritePatch(n, read, settled))
            assertEquals(r.err, 0, r.code)
            assertEquals(settled, File(dir, n).readText())
            // A patch made from what the file no longer holds is refused and changes nothing.
            assertTrue(git(GitCommands.applyToWorkTree(), GitConflicts.rewritePatch(n, read, "lost\n")).code != 0)
            assertEquals(settled, File(dir, n).readText())

            git(GitCommands.stage(listOf(n)))
            assertEquals(0, commit("merged").code)
        }
    }

    @Test
    fun theTopOfTheRepositoryIsFoundFromAFolderInIt() {
        write("app/src/a.txt", "x\n")
        git(GitCommands.stageAll())
        commit("a")
        val sub = File(dir, "app/src")
        val p = ProcessBuilder(listOf("git") + GitCommands.place()).directory(sub).start()
        val place = GitPlace.of(sub.path, p.inputStream.readBytes().toString(Charsets.UTF_8))
        assertEquals(dir.path, place.top)
        assertEquals("app/src/", place.below)
        assertEquals("a.txt", place.fromFolder("app/src/a.txt"))
        assertEquals(null, place.fromFolder("other.txt"))
        val top = GitPlace.of(dir.path, git(GitCommands.place()).out)
        assertEquals(dir.path, top.top)
        assertEquals("", top.below)

        val show = ProcessBuilder(listOf("git") + GitCommands.showAtHead("a.txt")).directory(sub).start()
        assertEquals("x\n", show.inputStream.readBytes().toString(Charsets.UTF_8))
    }
}
