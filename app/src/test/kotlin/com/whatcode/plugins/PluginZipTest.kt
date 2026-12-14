package com.whatcode.plugins

import com.whatcode.plugins.PluginTestData.manifest
import com.whatcode.plugins.PluginTestData.pluginZip
import com.whatcode.plugins.PluginTestData.stream
import com.whatcode.plugins.PluginTestData.zip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginZipTest {

    private fun error(bytes: ByteArray): String {
        val r = PluginZip.read(stream(bytes))
        assertNull("it should not be accepted", r.pack)
        return r.error!!
    }

    @Test
    fun aPluginAtTheTopOfTheZipIsRead() {
        val r = PluginZip.read(stream(pluginZip()))
        assertNull(r.error)
        assertEquals("com.example.todo-lens", r.pack!!.manifest.id)
        assertEquals(setOf("plugin.json", "main.js"), r.pack!!.files.keys)
    }

    @Test
    fun aPluginInsideTheOneFolderOfADownloadedRepositoryIsRead() {
        val r = PluginZip.read(stream(pluginZip(prefix = "todo-lens-main/")))
        assertEquals(setOf("plugin.json", "main.js"), r.pack!!.files.keys)
    }

    @Test
    fun noManifestMeansNoPlugin() {
        assertTrue(error(zip("main.js" to "x")).contains("plugin.json"))
        assertTrue(error(zip("a/plugin.json" to manifest(), "b/main.js" to "x")).contains("plugin.json"))
    }

    @Test
    fun theMainFileMustBeThere() {
        assertTrue(error(zip("plugin.json" to manifest())).contains("main file"))
    }

    @Test
    fun aBadManifestIsReportedWithItsReason() {
        val e = error(zip("plugin.json" to manifest(id = "nope"), "main.js" to "x"))
        assertTrue(e, e.startsWith("plugin.json: ") && e.contains("\"id\""))
    }

    @Test
    fun namesThatLeadOutOfThePluginAreRefused() {
        for (bad in listOf("../evil.js", "a/../../evil.js", "/etc/evil.js", "a\\b.js", "a//b.js", "./x.js")) {
            val e = error(zip("plugin.json" to manifest(), "main.js" to "x", bad to "x"))
            assertTrue("$bad: $e", e.contains("not allowed") || e.contains("leads out"))
        }
    }

    @Test
    fun theSameFileTwiceOrWithOtherCapitalsIsRefused() {
        assertTrue(error(zip("plugin.json" to manifest(), "main.js" to "x", "Main.js" to "y")).contains("twice"))
    }

    @Test
    fun junkThatArchiversAddIsLeftOut() {
        val r = PluginZip.read(stream(zip("plugin.json" to manifest(), "main.js" to "x", "__MACOSX/._main.js" to "x", "lib/.DS_Store" to "x")))
        assertEquals(setOf("plugin.json", "main.js"), r.pack!!.files.keys)
    }

    @Test
    fun aFileThatIsTooLargeIsStoppedWhileItIsRead() {
        val big = "x".repeat(PluginZip.MAX_FILE_BYTES + 1)
        assertTrue(error(zip("plugin.json" to manifest(), "main.js" to big)).contains("larger than"))
    }

    @Test
    fun aZipThatIsTooLargeInAllIsStopped() {
        val part = "x".repeat(PluginZip.MAX_FILE_BYTES - 1)
        val e = error(zip("plugin.json" to manifest(), "main.js" to part, "a.js" to part, "b.js" to part))
        assertTrue(e, e.contains("MB of files"))
    }

    @Test
    fun aZipWithTooManyFilesIsStopped() {
        val many = (0..PluginZip.MAX_FILES).map { "f$it.txt" to "" }.toTypedArray()
        assertTrue(error(zip("plugin.json" to manifest(), "main.js" to "x", *many)).contains("more than ${PluginZip.MAX_FILES} files"))
    }

    @Test
    fun somethingThatIsNotAZipIsSaidSo() {
        assertTrue(error("hello".toByteArray()).contains("no files") || error("hello".toByteArray()).contains("zip"))
        assertTrue(error(ByteArray(0)).isNotBlank())
    }

    @Test
    fun aManifestThatIsNotUtf8IsRefused() {
        val bytes = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { z ->
                z.putNextEntry(java.util.zip.ZipEntry("plugin.json"))
                z.write(byteArrayOf(0x7B, 0xC3.toByte(), 0x28, 0x7D))
                z.closeEntry()
                z.putNextEntry(java.util.zip.ZipEntry("main.js"))
                z.write(1)
                z.closeEntry()
            }
        }.toByteArray()
        assertNotNull(error(bytes))
        assertTrue(error(bytes).contains("UTF-8"))
    }
}
