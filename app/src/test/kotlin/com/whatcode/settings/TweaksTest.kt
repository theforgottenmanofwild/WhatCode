package com.whatcode.settings

import com.whatcode.explorer.logic.ExplorerTrash
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TweaksTest {

    @Test fun defaultsAreInRangeAndKeysAreUnique() {
        for (t in Tweaks.all) assertTrue(t.key, t.default in t.range && t.presets.all { it in t.range })
        assertEquals(Tweaks.all.size, Tweaks.all.map { it.key }.toSet().size)
    }

    @Test fun backupHoldsEveryTweak() {
        val section = SettingsBackup.section(Tweaks.FILE)!!
        for (t in Tweaks.all) assertTrue(t.key, section.kindOf(t.key) != null)
    }

    @Test fun purgesTrashByAgeThenBySize() {
        val dir = Files.createTempDirectory("trash").toFile()
        try {
            val root = File(dir, "bin")
            val day = 86_400_000L
            for ((name, at) in listOf("old" to 0L, "middle" to 8 * day, "new" to 9 * day)) {
                val file = File(dir, name).apply { writeBytes(ByteArray(700 * 1024)) }
                ExplorerTrash.moveToTrash(file, root, now = at)
            }
            assertEquals(0, ExplorerTrash.purge(listOf(root), 0, 0, now = 10 * day))
            assertEquals(1, ExplorerTrash.purge(listOf(root), 5, 0, now = 10 * day))
            assertEquals(1, ExplorerTrash.purge(listOf(root), 0, 1, now = 10 * day))
            assertEquals(listOf("new"), ExplorerTrash.list(root).map { it.name })
        } finally {
            dir.deleteRecursively()
        }
    }
}
