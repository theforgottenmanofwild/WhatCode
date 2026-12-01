package com.whatcode.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EnvCheckTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var rootfs: File
    private lateinit var shipped: List<File>
    private val seen = ArrayList<Pair<List<String>, Map<String, String>>>()

    private class Fake(val answer: (List<String>, Map<String, String>) -> CommandRunner.Outcome) : CommandRunner {
        override fun run(argv: List<String>, env: Map<String, String>, timeoutMs: Long) = answer(argv, env)
    }

    private fun ok(text: String = "") = CommandRunner.Outcome(0, text, 1200)
    private fun failed(code: Int = 1, text: String = "") = CommandRunner.Outcome(code, text, 300)

    @Before
    fun setUp() {
        rootfs = tmp.newFolder("alpine")
        for (p in listOf("etc/alpine-release", "bin/busybox", "sbin/apk")) File(rootfs, p).apply { parentFile.mkdirs(); writeText("x") }
        shipped = listOf("libproot.so", "libproot-loader.so").map { tmp.newFile(it) }
    }

    private fun check(answer: (List<String>, Map<String, String>) -> CommandRunner.Outcome): EnvCheck {
        val proot = Proot(File("/n/libproot.so"), File("/n/loader"), listOf(File("/n")), rootfs, File("/h"), File("/t"))
        val runner = Fake { argv, env ->
            seen += argv to env
            answer(argv, env)
        }
        return EnvCheck(proot, rootfs, shipped, emptyMap(), runner)
    }

    /** What a phone where everything works would print. */
    private fun healthy(argv: List<String>, env: Map<String, String>): CommandRunner.Outcome {
        if (argv.first() == File(rootfs, "bin/busybox").absolutePath) return failed(126, "not found")
        val c = argv.drop(argv.indexOf("-w") + 2)
        return when {
            c == listOf("/bin/busybox", "echo", "proot-ok") -> ok("proot-ok")
            c.take(2) == listOf("/sbin/apk", "--version") -> ok("apk-tools 2.14.4")
            c.firstOrNull() == "/usr/bin/jq" -> ok("jq-1.7.1")
            c.firstOrNull() == "/usr/bin/node" -> ok("v20.15.1")
            c.firstOrNull() == "/usr/bin/pip" && "--version" in c -> ok("pip 24.0")
            else -> ok()
        }
    }

    @Test
    fun missingFilesStopTheCheckAtOnce() {
        File(rootfs, "sbin/apk").delete()
        val steps = check { a, e -> healthy(a, e) }.basic { }
        assertEquals(1, steps.size)
        assertEquals(EnvCheck.Status.FAIL, steps[0].status)
        assertTrue("sbin/apk" in steps[0].detail)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun aHealthyPhonePassesEveryQuickStep() {
        val steps = check { a, e -> healthy(a, e) }.basic { }
        assertEquals(7, steps.size)
        assertTrue(steps.none { it.status == EnvCheck.Status.FAIL })
        assertEquals(EnvCheck.Status.INFO, steps[1].status)
        assertTrue("proot is needed" in steps[1].detail)
    }

    @Test
    fun anAlpineProgramThatStartsWithoutProotIsReported() {
        val steps = check { a, e -> if (a.first().endsWith("busybox")) ok("direct") else healthy(a, e) }.basic { }
        assertTrue("may not be needed" in steps[1].detail)
    }

    @Test
    fun theFilterIsTurnedOffWhenOnlyThatWorks() {
        val steps = check { a, e ->
            if ("PROOT_NO_SECCOMP" !in e && a.first() == "/n/libproot.so") failed(159, "Bad system call") else healthy(a, e)
        }.basic { }
        assertEquals(EnvCheck.Status.FAIL, steps[2].status)
        assertEquals(EnvCheck.Status.PASS, steps[3].status)
        // Every later step runs without the filter.
        val later = seen.filter { it.first.first() == "/n/libproot.so" }.drop(2)
        assertTrue(later.isNotEmpty() && later.all { it.second["PROOT_NO_SECCOMP"] == "1" })
    }

    @Test
    fun theCheckEndsWhenProotDoesNotStartEitherWay() {
        val steps = check { a, e -> if (a.first() == "/n/libproot.so") failed(1, "boom") else healthy(a, e) }.basic { }
        assertEquals(listOf("Files are in place", "Alpine program started without proot", "proot starts an Alpine program", "proot starts it with the filter off"), steps.map { it.title })
        assertEquals(EnvCheck.Status.FAIL, steps.last().status)
        assertTrue("boom" in steps.last().detail)
    }

    @Test
    fun aTimeOutIsSaidInWords() {
        val steps = check { a, e ->
            if (a.contains("update")) CommandRunner.Outcome(null, "", 9000) else healthy(a, e)
        }.basic { }
        val update = steps.first { it.title == "Package index downloads" }
        assertEquals(EnvCheck.Status.FAIL, update.status)
        assertTrue("did not finish in time" in update.detail)
    }

    @Test
    fun theFullCheckStopsWhenTheInstallFails() {
        val steps = check { a, e -> if ("nodejs" in a) failed(1, "ERROR: unable to select packages") else healthy(a, e) }.full { }
        assertEquals(1, steps.size)
        assertTrue("unable to select" in steps[0].detail)
    }

    @Test
    fun theFullCheckAsksForNodeNpmAndPip() {
        val steps = check { a, e -> healthy(a, e) }.full { }
        assertEquals(listOf("node runs", "npm runs", "npm reaches the registry", "pip runs", "pip downloads a package"), steps.drop(1).map { it.title })
        assertTrue(steps.all { it.status == EnvCheck.Status.PASS })
    }

    @Test
    fun theReportListsTheFactsAndEachStep() {
        val text = EnvCheck.report(
            listOf("Android" to "15"),
            listOf(EnvCheck.Step("A", EnvCheck.Status.PASS, "fine"), EnvCheck.Step("B", EnvCheck.Status.FAIL, "exit code 1\nlast line")),
        )
        assertEquals("Android: 15\n\n[PASS] A\n       fine\n[FAIL] B\n       exit code 1\n       last line", text)
    }
}
