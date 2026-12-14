package com.whatcode.settings

import com.whatcode.plugins.data.PluginSaved
import com.whatcode.settings.sync.SyncPlan
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupZipTest {

    private val json = SettingsBackup.toJson("1.0", mapOf("editor" to mapOf<String, Any?>("word_wrap" to true)))

    private fun plugin(value: String) = PluginSaved(mapOf("limit" to 2L), mapOf("k" to "\"$value\""))

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, text) in files) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray())
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun settingsAndPluginDataAreReadBack() {
        val bytes = BackupZip.write(json, mapOf("com.example.a" to plugin("x")))
        val backup = BackupZip.read(bytes).backup!!
        assertEquals(true, backup.sections["editor"]!!["word_wrap"])
        assertEquals("\"x\"", backup.plugins.getValue("com.example.a").data["k"])
        assertEquals(2L, backup.plugins.getValue("com.example.a").settings["limit"])
        assertEquals(0, backup.skipped)
        assertArrayEquals(bytes, BackupZip.write(json, mapOf("com.example.a" to plugin("x"))))
    }

    @Test
    fun thereIsNoFixedLimitOnSizeOrOnTheNumberOfPlugins() {
        val big = "x".repeat(60_000)
        val plugins = (1..150).associate { "com.example.p$it" to plugin(big) }
        val backup = BackupZip.read(BackupZip.write(json, plugins), limit = 64L * 1024 * 1024).backup!!
        assertEquals(150, backup.plugins.size)
    }

    @Test
    fun aPlainJsonBackupOfAnEarlierVersionIsStillRead() {
        val backup = BackupZip.read(json.toByteArray()).backup!!
        assertEquals(1, backup.count)
        assertTrue(backup.plugins.isEmpty())
    }

    @Test
    fun aFileThatUnpacksToTooMuchIsRefused() {
        val bytes = zip("junk" to "0".repeat(100_000), "settings.json" to json)
        assertTrue(BackupZip.read(bytes, limit = 10_000).error!!.contains("too big"))
        assertTrue(BackupZip.read(ByteArray(20_000) { ' '.code.toByte() }, limit = 10_000).error!!.contains("too big"))
    }

    @Test
    fun aCutOrForeignFileIsRefused() {
        val bytes = BackupZip.write(json, mapOf("com.example.a" to plugin("x")))
        for (bad in listOf(bytes.copyOf(bytes.size / 3), zip("a.txt" to "hello"), "PK".toByteArray(), ByteArray(0))) {
            val read = BackupZip.read(bad)
            assertNull(read.backup)
            assertNotNull(read.error)
        }
    }

    @Test
    fun entriesThatAreNotPluginDataAreCountedAndLeftOut() {
        val bytes = zip("plugins/../../x.json" to "{}", "plugins/com.example.a.json" to "[1]", "other" to "", "settings.json" to json)
        val backup = BackupZip.read(bytes).backup!!
        assertTrue(backup.plugins.isEmpty())
        assertEquals(3, backup.skipped)
    }

    @Test
    fun syncSeesAChangeInPluginDataButNotInDataADeviceKeeps() {
        fun read(value: String) = BackupZip.read(BackupZip.write(json, mapOf("com.example.a" to plugin(value)))).backup!!
        val mine = read("mine")
        val theirs = read("theirs")
        assertNotEquals(SyncPlan.digest(mine), SyncPlan.digest(theirs))
        val own = setOf("com.example.a")
        assertEquals(SyncPlan.digest(mine, own), SyncPlan.digest(theirs, own))
        assertEquals(setOf("com.example.a"), SyncPlan.toTake(theirs, mine).plugins.keys)
        assertTrue(SyncPlan.toTake(theirs, mine, own).plugins.isEmpty())
        // A plugin that saved nothing is no difference from one that is not there.
        val empty = BackupZip.read(BackupZip.write(json, mapOf("com.example.a" to PluginSaved(emptyMap(), emptyMap())))).backup!!
        assertEquals(SyncPlan.digest(BackupZip.read(json.toByteArray()).backup!!), SyncPlan.digest(empty))
    }
}
