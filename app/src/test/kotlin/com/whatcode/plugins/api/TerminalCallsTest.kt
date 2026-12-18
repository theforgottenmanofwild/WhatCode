package com.whatcode.plugins.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class TerminalCallsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val closed get() = File(folder.root, "kept").also { it.mkdirs() }
    private val project get() = File(folder.root, "project").also { it.mkdirs() }

    private fun plan(args: Any?, listed: Set<String> = setOf("git", "sh"), root: File? = project) =
        TerminalCalls.plan(args, root?.path, closed) { it in listed }

    private fun error(p: TerminalCalls.Planned) = p.error?.code

    @Test
    fun aProgramMustBeOnTheListAndBeJustAName() {
        assertNotNull(plan(mapOf("program" to "git", "args" to listOf("status"))).plan)
        assertEquals(ApiError.PERMISSION_DENIED, error(plan(mapOf("program" to "rm"))))
        assertEquals(ApiError.INVALID_ARGUMENT, error(plan(mapOf("program" to "/bin/sh"), setOf("/bin/sh"))))
        assertEquals(ApiError.INVALID_ARGUMENT, error(plan(mapOf("program" to "*"), setOf("*"))))
        assertEquals(ApiError.INVALID_ARGUMENT, error(plan(mapOf("program" to "git status"), setOf("git status"))))
        assertEquals(ApiError.INVALID_ARGUMENT, error(plan(mapOf("args" to listOf("x")))))
    }

    @Test
    fun argumentsAreWordsAndAreLimited() {
        assertEquals(ApiError.INVALID_ARGUMENT, error(plan(mapOf("program" to "git", "args" to "status"))))
        assertEquals(ApiError.INVALID_ARGUMENT, error(plan(mapOf("program" to "git", "args" to listOf(1L)))))
        assertEquals(ApiError.INVALID_ARGUMENT, error(plan(mapOf("program" to "git", "args" to listOf("a\u0000b")))))
        assertEquals(ApiError.INVALID_ARGUMENT, error(plan(mapOf("program" to "git", "args" to List(101) { "a" }))))
        assertEquals(ApiError.INVALID_ARGUMENT, error(plan(mapOf("program" to "git", "args" to List(3) { "x".repeat(3_000) }))))
        assertEquals(ApiError.INVALID_ARGUMENT, error(plan(mapOf("program" to "git", "timeoutMs" to 5L))))
        assertEquals(ApiError.INVALID_ARGUMENT, error(plan(mapOf("program" to "git", "timeoutMs" to 9_999_999L))))
        assertEquals(60_000L, plan(mapOf("program" to "git")).plan!!.timeoutMs)
    }

    @Test
    fun theFullCommandIsInTheQuestionAndNothingIsHiddenInIt() {
        val p = plan(mapOf("program" to "sh", "args" to listOf("-c", "echo hi; rm -rf ~"))).plan!!
        assertTrue(p.confirm.contains("$ sh -c 'echo hi; rm -rf ~'"))
        assertEquals(listOf("sh", "-c", "echo hi; rm -rf ~"), p.argv)
        // A new line inside a word cannot pass for a second command, and a mark that flips the text is written out.
        val spoof = plan(mapOf("program" to "sh", "args" to listOf("a'b\n$ safe\u202Ex"))).plan!!
        assertTrue(spoof.confirm.contains("$ sh $'a\\'b\\n$ safe\\u202ex'"))
        assertEquals(1, spoof.confirm.lines().count { it.startsWith("$ ") })
        assertTrue(spoof.confirm.contains("anything you can do"))
    }

    @Test
    fun itRunsInTheProjectOrAFolderInsideItAndNowhereElse() {
        val root = project
        File(root, "sub").mkdirs()
        File(root, ".git").mkdirs()
        File(root, "a.txt").writeText("x")
        val outside = folder.newFolder("outside")
        Files.createSymbolicLink(File(root, "link").toPath(), outside.toPath())
        val real = root.toPath().toRealPath().toString()
        assertEquals(real, plan(mapOf("program" to "git")).plan!!.cwd)
        assertEquals("$real/sub", plan(mapOf("program" to "git", "cwd" to "sub")).plan!!.cwd)
        assertEquals(ApiError.PERMISSION_DENIED, error(plan(mapOf("program" to "git", "cwd" to ".."))))
        assertEquals(ApiError.PERMISSION_DENIED, error(plan(mapOf("program" to "git", "cwd" to "/"))))
        assertEquals(ApiError.PERMISSION_DENIED, error(plan(mapOf("program" to "git", "cwd" to ".git"))))
        assertEquals(ApiError.PERMISSION_DENIED, error(plan(mapOf("program" to "git", "cwd" to "link/x"))))
        assertNull(plan(mapOf("program" to "git", "cwd" to "link")).plan)
        assertEquals(ApiError.INVALID_ARGUMENT, error(plan(mapOf("program" to "git", "cwd" to "a.txt"))))
        assertEquals(ApiError.UNAVAILABLE, error(plan(mapOf("program" to "git"), root = null)))
    }

    @Test
    fun theAnswerSaysHowItEnded() {
        val ok = TerminalCalls.shape(TermRun(0, "hi", truncated = true)) as ApiResult.Ok
        assertEquals(mapOf("exit" to 0L, "output" to "hi", "truncated" to true, "timedOut" to false), ok.value)
        val stopped = TerminalCalls.shape(TermRun(null, "", timedOut = true)) as ApiResult.Ok
        assertNull((stopped.value as Map<*, *>)["exit"])
        assertEquals(ApiError.UNAVAILABLE, (TerminalCalls.shape(TermRun(null, "", failed = "no server")) as ApiResult.Err).code)
    }
}
