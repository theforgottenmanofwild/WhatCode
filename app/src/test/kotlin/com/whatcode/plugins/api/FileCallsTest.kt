package com.whatcode.plugins.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class FileCallsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var project: File
    private lateinit var outside: File
    private lateinit var closed: File

    @Before
    fun setUp() {
        project = folder.newFolder("project")
        outside = folder.newFolder("outside")
        closed = File(project, "kept").apply { mkdirs() }
        File(outside, "secret").writeText("s")
        File(project, "a.txt").writeText("hello")
        File(project, ".git").mkdirs()
        File(project, ".git/config").writeText("c")
    }

    private fun run(method: String, path: String, text: String? = null) =
        FileCalls.run(method, mapOf("path" to path, "text" to text), project.path, closed)

    private fun value(r: ApiResult) = (r as ApiResult.Ok).value

    private fun code(r: ApiResult) = (r as ApiResult.Err).code

    private fun link(name: String, to: File) = Files.createSymbolicLink(File(project, name).toPath(), to.toPath())

    @Test
    fun filesOfTheProjectAreReadWrittenListedAndDeleted() {
        assertEquals("hello", value(run("fs.read", "a.txt")))
        value(run("fs.write", "new/deep/b.txt", "x"))
        assertEquals("x", File(project, "new/deep/b.txt").readText())
        val names = (value(run("fs.list", "")) as List<*>).map { (it as Map<*, *>)["name"] }
        assertEquals(listOf("a.txt", "kept", "new"), names)
        assertEquals(true, value(run("fs.delete", "new/deep/b.txt")))
        assertEquals(false, value(run("fs.delete", "new/deep/b.txt")))
        assertEquals(ApiError.INVALID_ARGUMENT, code(run("fs.delete", "")))
        assertEquals(ApiError.INVALID_ARGUMENT, code(run("fs.delete", "new")))
    }

    @Test
    fun pathsCannotLeaveTheProject() {
        for (path in listOf("../outside/secret", "a/../../outside/secret", File(outside, "secret").path)) {
            assertEquals(path, ApiError.PERMISSION_DENIED, code(run("fs.read", path)))
            assertEquals(path, ApiError.PERMISSION_DENIED, code(run("fs.write", path, "x")))
        }
        assertEquals("s", File(outside, "secret").readText())
    }

    @Test
    fun linksAreFollowedToWhereTheyLead() {
        link("out", outside)
        link("file", File(outside, "secret"))
        link("dangling", File(outside, "made"))
        link("inner", File(project, "a.txt"))
        for (path in listOf("out/secret", "file", "dangling")) {
            assertEquals(path, ApiError.PERMISSION_DENIED, code(run("fs.read", path)))
            assertEquals(path, ApiError.PERMISSION_DENIED, code(run("fs.write", path, "x")))
        }
        assertEquals(ApiError.PERMISSION_DENIED, code(run("fs.list", "out")))
        assertEquals(ApiError.PERMISSION_DENIED, code(run("fs.delete", "out/secret")))
        assertEquals("s", File(outside, "secret").readText())
        assertFalse(File(outside, "made").exists())
        assertEquals("hello", value(run("fs.read", "inner")))
        // The link goes, not what it points to.
        assertEquals(true, value(run("fs.delete", "file")))
        assertTrue(File(outside, "secret").exists())
    }

    @Test
    fun gitAndTheFolderOfTheAppAreClosed() {
        link("g", File(project, ".git"))
        for (path in listOf(".git/config", ".GIT/config", "g/config", "kept/x")) {
            assertEquals(path, ApiError.PERMISSION_DENIED, code(run("fs.write", path, "x")))
        }
        assertEquals("c", File(project, ".git/config").readText())
    }

    @Test
    fun whatIsNotThereOrNotTextIsSaid() {
        assertEquals(ApiError.UNAVAILABLE, code(run("fs.read", "none")))
        File(project, "bin").writeBytes(byteArrayOf(-1, -2))
        assertEquals(ApiError.UNAVAILABLE, code(run("fs.read", "bin")))
        File(project, "big").writeBytes(ByteArray(FileCalls.MAX_READ + 1))
        assertEquals(ApiError.UNAVAILABLE, code(run("fs.read", "big")))
        assertEquals(ApiError.UNAVAILABLE, code(FileCalls.run("fs.read", mapOf("path" to "a.txt"), null, closed)))
    }
}
