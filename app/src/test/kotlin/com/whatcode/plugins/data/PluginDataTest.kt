package com.whatcode.plugins.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PluginDataTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** The data as a fresh process would read it. */
    private fun reread(dir: File): PluginData {
        val copy = folder.newFolder()
        val file = File(dir, PluginData.FILE)
        if (file.isFile) file.copyTo(File(copy, PluginData.FILE))
        return PluginData.of(copy)
    }

    @Test
    fun valuesAreKeptThroughAWriteAndARead() {
        val dir = folder.newFolder()
        val data = PluginData.of(dir)
        assertNull(data.set("a", mapOf("n" to 1L, "list" to listOf("x", true, null, 1.5))))
        assertNull(data.set("b", null))
        assertTrue(data.saveSetting("limit", 7))
        data.flush()
        val again = reread(dir)
        assertEquals(mapOf("n" to 1L, "list" to listOf("x", true, null, 1.5)), again.get("a"))
        assertTrue(again.has("b"))
        assertEquals(7L, again.savedSetting("limit"))
        assertEquals(data.snapshot().data, again.snapshot().data)
        assertEquals(data.usedBytes(), again.usedBytes())
    }

    @Test
    fun theSameObjectComesBackForTheSameFolder() {
        val dir = folder.newFolder()
        assertTrue(PluginData.of(dir) === PluginData.of(File(dir.path)))
    }

    @Test
    fun theLimitsAreHeld() {
        val data = PluginData.of(folder.newFolder())
        assertNotNull(data.set("", 1L))
        assertNotNull(data.set("a\nb", 1L))
        assertNotNull(data.set("k".repeat(PluginData.MAX_KEY_CHARS + 1), 1L))
        assertNotNull(data.set("big", "x".repeat(PluginData.MAX_VALUE_BYTES)))
        val chunk = "x".repeat(PluginData.MAX_VALUE_BYTES - 2)
        var kept = 0
        while (data.set("v$kept", chunk) == null) kept++
        assertTrue(kept in 3..4)
        assertTrue(data.usedBytes() <= PluginData.MAX_BYTES)
        // Writing a smaller value over one of them is still possible, and deleting frees its room.
        assertNull(data.set("v0", "small"))
        assertTrue(data.delete("v1"))
        assertNull(data.set("again", chunk))
    }

    @Test
    fun thereIsALimitOnTheNumberOfKeys() {
        val data = PluginData.of(folder.newFolder())
        repeat(PluginData.MAX_KEYS) { assertNull(data.set("k$it", 1L)) }
        assertNotNull(data.set("one more", 1L))
        assertNull(data.set("k0", 2L))
        assertEquals(PluginData.MAX_KEYS, data.clear())
        assertEquals(0, data.usedBytes())
    }

    @Test
    fun aDeeplyNestedValueIsRefusedAndOneAtTheLimitCanBeReadBack() {
        fun nested(levels: Int): Any? = (1..levels).fold<Int, Any?>(1L) { v, _ -> listOf(v) }
        val dir = folder.newFolder()
        val data = PluginData.of(dir)
        assertNotNull(data.set("deep", nested(PluginData.MAX_DEPTH + 1)))
        assertNull(data.set("fine", nested(PluginData.MAX_DEPTH)))
        data.flush()
        assertEquals(nested(PluginData.MAX_DEPTH), reread(dir).get("fine"))
    }

    @Test
    fun nothingLeftMeansNoFile() {
        val dir = folder.newFolder()
        val data = PluginData.of(dir)
        data.set("a", 1L)
        data.flush()
        assertTrue(File(dir, PluginData.FILE).isFile)
        data.delete("a")
        data.flush()
        assertFalse(File(dir, PluginData.FILE).exists())
    }

    @Test
    fun aForgottenObjectWritesNoMore() {
        val dir = folder.newFolder()
        val data = PluginData.of(dir)
        data.set("a", 1L)
        PluginData.forget(dir)
        data.flush()
        assertFalse(File(dir, PluginData.FILE).exists())
        assertNotNull(data.set("b", 1L))
    }

    @Test
    fun aDamagedFileReadsAsEmpty() {
        val dir = folder.newFolder()
        File(dir, PluginData.FILE).writeText("{ not json")
        assertEquals(emptyList<String>(), PluginData.of(dir).keys())
    }

    @Test
    fun aBackupEntryIsReadBackAndBadPartsAreLeftOut() {
        val saved = PluginSaved(mapOf("limit" to 5L, "on" to true), mapOf("a" to "[1,2]", "q\"k" to "\"v\""))
        val back = PluginDataFile.parse(PluginDataFile.write(saved))!!
        assertEquals(saved.settings, back.saved.settings)
        assertEquals(saved.data, back.saved.data)
        assertEquals(0, back.skipped)

        val bad = PluginDataFile.parse("""{"settings":{"ok":1,"1bad":1,"obj":{}},"data":{"ok":1,"big":"${"x".repeat(PluginData.MAX_VALUE_BYTES)}","a\nb":1}}""")!!
        assertEquals(setOf("ok"), bad.saved.settings.keys)
        assertEquals(setOf("ok"), bad.saved.data.keys)
        assertEquals(4, bad.skipped)
        assertNull(PluginDataFile.parse("[1]"))
        assertNull(PluginDataFile.parse("nonsense"))
    }

    @Test
    fun theFingerprintIgnoresOrderAndAPluginThatSavedNothing() {
        val a = PluginSaved(mapOf("x" to 1L, "y" to 2L), mapOf("k" to "1", "j" to "2"))
        val b = PluginSaved(mapOf("y" to 2L, "x" to 1L), mapOf("j" to "2", "k" to "1"))
        assertEquals(PluginDataFile.fingerprint("p", a), PluginDataFile.fingerprint("p", b))
        assertEquals("", PluginDataFile.fingerprint("p", PluginSaved(emptyMap(), emptyMap())))
    }
}
