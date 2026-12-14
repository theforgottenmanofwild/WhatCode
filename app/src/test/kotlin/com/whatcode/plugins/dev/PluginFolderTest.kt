package com.whatcode.plugins.dev

import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.PluginZip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files

/** Reading a plugin straight from a folder: what is taken, what is left out and what is refused. */
class PluginFolderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun plugin(vararg extra: Pair<String, String>): File {
        val dir = tmp.newFolder()
        File(dir, "plugin.json").writeText(PluginTestData.manifest())
        File(dir, "main.js").writeText("// a plugin\n")
        for ((name, text) in extra) File(dir, name).also { it.parentFile?.mkdirs() }.writeText(text)
        return dir
    }

    @Test
    fun aFolderWithAManifestAndItsMainFileIsAPackage() {
        val read = PluginFolder.read(plugin("ui/main.html" to "<p>hi</p>"))
        assertNull(read.error)
        val pack = read.pack!!
        assertEquals("com.example.todo-lens", pack.manifest.id)
        assertEquals(listOf("main.js", "plugin.json", "ui/main.html"), pack.files.keys.sorted())
        assertEquals("<p>hi</p>", String(pack.files.getValue("ui/main.html")))
    }

    @Test
    fun whatIsNotPartOfAPluginIsLeftOut() {
        val read = PluginFolder.read(
            plugin(".git/config" to "x", ".hidden" to "x", "node_modules/lib/index.js" to "x", "src/.cache/a.js" to "x", "src/a.js" to "x"),
        )
        assertEquals(listOf("main.js", "plugin.json", "src/a.js"), read.pack!!.files.keys.sorted())
    }

    @Test
    fun theSameFilesGiveTheSamePackageWhateverOrderTheyAreListedIn() {
        val a = PluginFolder.read(plugin("b.js" to "1", "a.js" to "2")).pack!!
        assertEquals(a.files.keys.toList(), a.files.keys.sorted())
    }

    @Test
    fun ignoredNamesAreTheOnesThatStartWithADotAndNodeModules() {
        assertTrue(PluginFolder.ignored(".git/HEAD"))
        assertTrue(PluginFolder.ignored("a/.env"))
        assertTrue(PluginFolder.ignored("node_modules/x.js"))
        assertTrue(PluginFolder.ignored("src/node_modules/x.js"))
        assertFalse(PluginFolder.ignored("main.js"))
        assertFalse(PluginFolder.ignored("src/my.node_modules.js"))
    }

    @Test
    fun aFolderThatIsNotThereOrHasNoManifestIsRefusedInWords() {
        assertTrue(PluginFolder.read(File(tmp.root, "nothing")).error!!.contains("no folder"))
        val empty = tmp.newFolder()
        assertTrue(PluginFolder.read(empty).error!!.contains("plugin.json"))
        val file = tmp.newFile()
        assertNotNull(PluginFolder.read(file).error)
    }

    @Test
    fun aManifestInAFolderBelowIsNotLookedForThere() {
        val dir = tmp.newFolder()
        File(dir, "inner").mkdirs()
        File(dir, "inner/plugin.json").writeText(PluginTestData.manifest())
        File(dir, "inner/main.js").writeText("//")
        assertTrue(PluginFolder.read(dir).error!!.contains("plugin.json"))
    }

    @Test
    fun aManifestThatCannotBeUsedOrAMissingMainFileIsRefused() {
        val broken = plugin()
        File(broken, "plugin.json").writeText("{ not json")
        assertNull(PluginFolder.read(broken).pack)
        assertNotNull(PluginFolder.read(broken).error)

        val noMain = plugin()
        File(noMain, "main.js").delete()
        val read = PluginFolder.read(noMain)
        assertNull(read.pack)
        assertTrue(read.error!!, read.error!!.contains("main.js"))
    }

    @Test
    fun aLinkIsNotFollowed() {
        val outside = tmp.newFile("secret.txt").also { it.writeText("secret") }
        val dir = plugin()
        try {
            Files.createSymbolicLink(File(dir, "link.txt").toPath(), outside.toPath())
            Files.createSymbolicLink(File(dir, "linked").toPath(), tmp.newFolder().toPath())
        } catch (e: Exception) {
            assumeTrue("Links cannot be made here.", false)
        }
        assertEquals(listOf("main.js", "plugin.json"), PluginFolder.read(dir).pack!!.files.keys.sorted())
    }

    @Test
    fun aHugeFileIsRefusedBeforeItIsRead() {
        val dir = plugin()
        RandomAccessFile(File(dir, "big.bin"), "rw").use { it.setLength(PluginZip.MAX_FILE_BYTES + 1L) }
        val error = PluginFolder.read(dir).error!!
        assertTrue(error, error.contains("big.bin") && error.contains("larger"))
    }

    @Test
    fun tooManyFilesAreRefused() {
        val dir = plugin()
        repeat(PluginZip.MAX_FILES) { File(dir, "f$it.txt").writeText("x") }
        assertTrue(PluginFolder.read(dir).error!!.contains("more than ${PluginZip.MAX_FILES} files"))
    }

    @Test
    fun foldersNestedTooDeepAreRefused() {
        val deep = (1..14).joinToString("/") { "d$it" } + "/a.js"
        assertTrue(PluginFolder.read(plugin(deep to "x")).error!!.contains("nested"))
    }

    @Test
    fun readingNeverWritesAnything() {
        val dir = plugin("a.js" to "x")
        val before = dir.walkTopDown().map { it.relativeTo(dir).path to it.lastModified() }.toSet()
        PluginFolder.read(dir)
        assertEquals(before, dir.walkTopDown().map { it.relativeTo(dir).path to it.lastModified() }.toSet())
    }
}
