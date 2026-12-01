package com.whatcode.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class ProotTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun proot() = Proot(
        File("/n/libproot.so"), File("/n/libproot-loader.so"), listOf(File("/links"), File("/n")),
        File("/data/alpine"), File("/data/home"), File("/cache/pt"),
    )

    @Test
    fun runsTheCommandWithAlpineAsTheRoot() {
        val l = proot().launch(listOf("/bin/sh", "-c", "echo hi"))
        assertEquals("/n/libproot.so", l.argv.first())
        val at = l.argv.indexOf("-r")
        assertEquals("/data/alpine", l.argv[at + 1])
        assertTrue("-0" in l.argv)
        assertTrue("--kill-on-exit" in l.argv)
        assertEquals(listOf("/bin/sh", "-c", "echo hi"), l.argv.takeLast(3))
    }

    @Test
    fun bindsTheHomeFolderAndStartsInTheGivenFolder() {
        val l = proot().launch(listOf("/bin/ls"), cwd = "/root/project")
        assertTrue(l.argv.zipWithNext().contains("-b" to "/data/home:/root"))
        assertEquals("/root/project", l.argv[l.argv.indexOf("-w") + 1])
    }

    @Test
    fun theEnvironmentPointsAtTheLoaderAndTheLibraries() {
        val l = proot().launch(listOf("/bin/ls"), hostEnv = mapOf("ANDROID_ROOT" to "/system"))
        assertEquals("/n/libproot-loader.so", l.env["PROOT_LOADER"])
        assertEquals("/cache/pt", l.env["PROOT_TMP_DIR"])
        assertEquals("/links:/n", l.env["LD_LIBRARY_PATH"])
        assertEquals("/system", l.env["ANDROID_ROOT"])
        assertEquals("/root", l.env["HOME"])
        assertEquals(Proot.INNER_PATH, l.env["PATH"])
        assertFalse("PROOT_NO_SECCOMP" in l.env)
    }

    @Test
    fun theKernelFilterCanBeTurnedOff() {
        assertEquals("1", proot().launch(listOf("/bin/ls"), seccomp = false).env["PROOT_NO_SECCOMP"])
    }

    @Test
    fun extraEnvironmentWinsOverTheDefaults() {
        assertEquals("en_US.UTF-8", proot().launch(listOf("/bin/ls"), extraEnv = mapOf("LANG" to "en_US.UTF-8")).env["LANG"])
    }

    @Test
    fun linksGiveTheLibraryTheNameProotAsksFor() {
        val native = tmp.newFolder("native")
        File(native, "libtalloc.so").writeText("x")
        val dir = Proot.ensureLinks(native, File(tmp.root, "links"))
        val link = File(dir, "libtalloc.so.2").toPath()
        assertTrue(Files.isSymbolicLink(link))
        assertEquals(File(native, "libtalloc.so").toPath(), Files.readSymbolicLink(link))
        // Called again, and after the app moved: the link follows.
        Proot.ensureLinks(native, dir)
        val moved = tmp.newFolder("moved")
        Proot.ensureLinks(moved, dir)
        assertEquals(File(moved, "libtalloc.so").toPath(), Files.readSymbolicLink(link))
    }
}
