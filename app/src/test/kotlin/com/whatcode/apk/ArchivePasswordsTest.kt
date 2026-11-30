package com.whatcode.apk

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchivePasswordsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @After
    fun clean() = ArchivePasswords.clear()

    @Test
    fun aPasswordIsKeptForTheFileItWasTypedFor() {
        val a = tmp.newFile("a.zip")
        val b = tmp.newFile("b.zip")
        assertNull(ArchivePasswords.get(a))
        ArchivePasswords.remember(a, "secret")
        assertEquals("secret", ArchivePasswords.get(a))
        assertNull(ArchivePasswords.get(b))
    }

    @Test
    fun aNewPasswordReplacesTheOldOneAndAnEmptyOneForgetsIt() {
        val a = tmp.newFile("a.7z")
        ArchivePasswords.remember(a, "one")
        ArchivePasswords.remember(a, "two")
        assertEquals("two", ArchivePasswords.get(a))
        ArchivePasswords.remember(a, "")
        assertNull(ArchivePasswords.get(a))
        ArchivePasswords.remember(a, "three")
        ArchivePasswords.forget(a)
        assertNull(ArchivePasswords.get(a))
    }

    @Test
    fun aPasswordIsNotUsedAfterTheArchiveChanged() {
        val a = tmp.newFile("a.zip")
        ArchivePasswords.remember(a, "secret")
        a.writeText("now it is a different file")
        assertNull(ArchivePasswords.get(a))
    }

    @Test
    fun onlyTheLatestUsedArchivesAreRemembered() {
        val files = (0 until ArchivePasswords.MAX_KNOWN + 4).map { tmp.newFile("f$it.zip") }
        files.forEach { ArchivePasswords.remember(it, "pw") }
        assertNull(ArchivePasswords.get(files.first()))
        assertEquals("pw", ArchivePasswords.get(files.last()))
    }
}
