package com.whatcode.plugins.web

import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.PluginTestData.manifest
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PluginBuilderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val built = manifest(extra = ""","source":{"kind":"build","build":"sh build.sh"}""")

    private fun source(script: String) = PluginTestData.zip(
        "todo-lens-1.2.0/plugin.json" to built,
        "todo-lens-1.2.0/src/main.js" to "// source\n",
        "todo-lens-1.2.0/build.sh" to script,
    )

    private class HostSpace(val dir: File) : BuildSpace {
        override val path: String get() = dir.absolutePath
        override fun write(name: String, bytes: ByteArray) = File(dir, name).writeBytes(bytes)
        override fun read(name: String, limit: Int) = File(dir, name).takeIf { it.isFile }?.readBytes()
        override fun delete() {
            dir.deleteRecursively()
        }
    }

    private val shell = BuildShell { script, folder, output ->
        val p = ProcessBuilder("sh", "-c", script).directory(File(folder)).redirectErrorStream(true).start()
        output(p.inputStream.readBytes().toString(Charsets.UTF_8))
        p.waitFor()
    }

    private val printed = StringBuilder()

    private fun build(script: String, command: String = "sh build.sh"): ByteArray {
        assumeTrue("no shell or tar here", runCatching { ProcessBuilder("sh", "-c", "tar --version").start().waitFor() == 0 }.getOrDefault(false))
        val space = HostSpace(tmp.newFolder())
        try {
            return PluginBuilder.build(source(script), command, space, shell) { printed.append(it) }
        } finally {
            assertFalse("the build folder is removed", space.dir.exists())
        }
    }

    @Test
    fun whatTheBuildLeavesInDistIsThePlugin() {
        val zip = build("echo building; mkdir dist; cp plugin.json dist/; cp src/main.js dist/main.js\n")
        assertTrue(printed.contains("building"))
        val staged = PluginStore(File(tmp.root, "plugins")).stage(zip.inputStream())
        assertNull(staged.error)
        assertNotNull(staged.staged)
        assertEquals("// source\n", File(staged.staged!!.dir, "main.js").readText())
    }

    @Test
    fun aFailedBuildSaysSo() {
        val e = assertThrows(IOException::class.java) { build("echo nope >&2; exit 3\n") }
        assertEquals("The build failed with exit code 3.", e.message)
        assertTrue(printed.contains("nope"))
    }

    @Test
    fun aBuildWithoutDistSaysSo() {
        assertEquals("The build left no dist/plugin.json.", assertThrows(IOException::class.java) { build("true\n") }.message)
    }

    @Test
    fun aStoppedBuildSaysSo() {
        val space = HostSpace(tmp.newFolder())
        val e = assertThrows(IOException::class.java) { PluginBuilder.build(source(""), "true", space, { _, _, _ -> null }) {} }
        assertEquals("The build was stopped.", e.message)
        assertFalse(space.dir.exists())
    }

    @Test
    fun theSourceIsKeptForReviewAndNothingIsInstalledFromIt() {
        val github = FakeGitHub()
        github.manifestAt("v1.2.0", built)
        github.sourceAt("v1.2.0", source("true\n"))
        val store = PluginStore(File(tmp.root, "plugins"))
        val staged = PluginFetch.stage(RepoClient(github), store, github.repo, RepoVersion("v1.2.0"), pin = true).staged!!
        assertTrue(staged.build)
        assertTrue(store.staged(staged.token)!!.pin)
        assertNotNull(store.source(staged.token))
        assertNull(store.commit(staged.token, emptySet()))
        assertFalse(store.hold(staged.token))
        assertTrue(store.list().isEmpty())
    }
}
