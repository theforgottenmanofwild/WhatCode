package com.whatcode.terminal

import com.whatcode.settings.SettingsBackup
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FsProtocolTest {

    private fun reply(text: String): FsReply = FsProtocol.parse(text)!!

    @Test
    fun theAddressCarriesTheSecretEncoded() {
        assertEquals("/fs?token=a%2Bb%3Dc", FsProtocol.path("a+b=c"))
    }

    @Test
    fun aListRequestHasAnIdAnOpAndAPath() {
        val m = SettingsBackup.Json.parse(FsProtocol.request(7, "list", "/data/x")) as Map<*, *>
        assertEquals(7L, (m["id"] as Number).toLong())
        assertEquals("list", m["op"])
        assertEquals("/data/x", m["path"])
        assertFalse(m.containsKey("offset"))
    }

    @Test
    fun anInfoRequestHasNoPath() {
        val m = SettingsBackup.Json.parse(FsProtocol.request(1, "info")) as Map<*, *>
        assertFalse(m.containsKey("path"))
    }

    @Test
    fun aReadRequestHasTheOffsetAndOnlyAskedForLength() {
        val plain = SettingsBackup.Json.parse(FsProtocol.request(2, "read", "/f", offset = 10)) as Map<*, *>
        assertEquals(10L, (plain["offset"] as Number).toLong())
        assertFalse(plain.containsKey("length"))
        val sized = SettingsBackup.Json.parse(FsProtocol.request(3, "read", "/f", offset = 0, length = 4096)) as Map<*, *>
        assertEquals(4096L, (sized["length"] as Number).toLong())
    }

    @Test
    fun somethingThatIsNotAnAnswerIsNull() {
        assertNull(FsProtocol.parse("not json"))
        assertNull(FsProtocol.parse("[1,2]"))
        assertNull(FsProtocol.parse("{\"ok\":true}"))
    }

    @Test
    fun aFailureKeepsTheCodeAndTheMessage() {
        val r = reply("{\"id\":4,\"ok\":false,\"code\":\"denied\",\"error\":\"permission denied\"}")
        assertFalse(r.ok)
        assertEquals(4L, r.id)
        assertEquals("denied", r.failure!!.code)
        assertEquals("Termux does not let WhatCode do this.", r.failure!!.words())
    }

    @Test
    fun aFailureWithoutACodeIsAGeneralOne() {
        val f = reply("{\"id\":5,\"ok\":false,\"error\":\"boom\"}").failure!!
        assertEquals("failed", f.code)
        assertEquals("boom", f.words())
    }

    @Test
    fun aListingHasItsEntriesAndKnowsLinksToFolders() {
        val r = reply(
            "{\"id\":1,\"ok\":true,\"path\":\"/home\",\"truncated\":true,\"entries\":[" +
                "{\"name\":\"a.txt\",\"kind\":\"file\",\"size\":12,\"modified\":1000,\"mode\":\"rw-r--r--\",\"uid\":10501}," +
                "{\"name\":\"src\",\"kind\":\"dir\",\"size\":0,\"modified\":2000,\"mode\":\"rwxr-xr-x\",\"uid\":10501}," +
                "{\"name\":\"d\",\"kind\":\"link\",\"target\":\"src\",\"targetKind\":\"dir\",\"mode\":\"rwxrwxrwx\"}," +
                "{\"name\":\"f\",\"kind\":\"link\",\"target\":\"a.txt\",\"targetKind\":\"file\"}," +
                "{\"name\":\"gone\",\"kind\":\"link\",\"target\":\"nope\",\"targetKind\":\"missing\"}," +
                "{\"kind\":\"file\"}]}",
        )
        val l = FsProtocol.listing(r)!!
        assertEquals("/home", l.path)
        assertTrue(l.truncated)
        // The one with no name is left out.
        assertEquals(5, l.entries.size)
        val (file, dir, dirLink, fileLink, broken) = l.entries
        assertTrue(file.isFile && !file.isDir)
        assertEquals(12L, file.size)
        assertEquals(10501, file.uid)
        assertTrue(dir.isDir && !dir.isFile)
        assertTrue(dirLink.isLink && dirLink.isDir && !dirLink.isFile)
        assertEquals("src", dirLink.target)
        assertTrue(fileLink.isLink && fileLink.isFile && !fileLink.isDir)
        assertTrue(broken.isLink && !broken.isDir && !broken.isFile)
    }

    @Test
    fun aListingWithoutEntriesIsNotUnderstood() {
        assertNull(FsProtocol.listing(reply("{\"id\":1,\"ok\":true,\"path\":\"/x\"}")))
        assertNull(FsProtocol.listing(reply("{\"id\":1,\"ok\":true,\"entries\":[]}")))
    }

    @Test
    fun aChunkIsDecodedFromBase64() {
        val data = "héllo\u0000world".toByteArray()
        val text = Base64.getEncoder().encodeToString(data)
        val c = FsProtocol.chunk(reply("{\"id\":2,\"ok\":true,\"path\":\"/f\",\"size\":100,\"offset\":20,\"eof\":false,\"data\":\"$text\"}"))!!
        assertEquals("/f", c.path)
        assertEquals(100L, c.size)
        assertEquals(20L, c.offset)
        assertEquals(data.size, c.length)
        assertFalse(c.eof)
        assertTrue(data.contentEquals(c.data))
    }

    @Test
    fun aChunkThatIsNotBase64IsNotUnderstood() {
        assertNull(FsProtocol.chunk(reply("{\"id\":2,\"ok\":true,\"path\":\"/f\",\"size\":1,\"offset\":0,\"eof\":true,\"data\":\"!!!\"}")))
    }

    @Test
    fun theInfoNamesTheStartingPlaces() {
        val i = FsProtocol.info(reply("{\"id\":1,\"ok\":true,\"home\":\"/h\",\"prefix\":\"/p\",\"tmp\":\"/t\",\"version\":\"2\"}"))!!
        assertEquals("/h", i.home)
        assertEquals("/p", i.prefix)
        assertEquals("/t", i.tmp)
        assertEquals("2", i.version)
        assertNotNull(FsProtocol.info(reply("{\"id\":1,\"ok\":true,\"home\":\"/h\"}")))
        assertNull(FsProtocol.info(reply("{\"id\":1,\"ok\":true}")))
    }

    @Test
    fun everyFailureCodeHasWordsForTheScreen() {
        for (code in listOf("missing", "denied", "notdir", "loop", "isdir", "special", "offline", "old", "protocol", "cancelled", "exists", "protected", "inside", "intrash", "changed", "unsure")) {
            assertTrue(code, FsFailure(code, "").words().endsWith("."))
        }
        assertEquals("The request failed.", FsFailure("other", "").words())
    }

    @Test
    fun theFieldsOfAChangeAreAddedToTheRequest() {
        val text = FsProtocol.request(9, "move", "/a", fields = mapOf("dest" to "/b", "clash" to FsClash.KEEP_BOTH.word))
        val m = SettingsBackup.Json.parse(text) as Map<*, *>
        assertEquals("/b", m["dest"])
        assertEquals("keepboth", m["clash"])
    }

    @Test
    fun onlyRequestsThatChangeNothingRealAreRepeated() {
        for (op in listOf("info", "list", "stat", "read", "chmod", "abort", "trashlist")) {
            assertTrue(op, FsProtocol.safeToRepeat(op, emptyMap()))
        }
        for (op in listOf("create", "move", "copy", "delete", "trash", "restore", "trashdelete", "write")) {
            assertFalse(op, FsProtocol.safeToRepeat(op, emptyMap()))
        }
        assertTrue(FsProtocol.safeToRepeat("write", mapOf("upload" to "t")))
        assertFalse(FsProtocol.safeToRepeat("write", mapOf("upload" to "t", "commit" to true)))
    }

    @Test
    fun anOldServerThatDoesNotKnowARequestIsCalledOld() {
        val f = reply("{\"id\":1,\"ok\":false,\"code\":\"bad\",\"error\":\"Unknown request\"}").failure!!
        assertEquals("old", f.code)
    }

    @Test
    fun theTrashAnswersAreRead() {
        val item = "{\"id\":\"x1\",\"name\":\"a\",\"original\":\"/h/a\",\"deleted\":5,\"dir\":true}"
        val one = FsProtocol.trashed(reply("{\"id\":1,\"ok\":true,\"item\":$item}"))!!
        assertEquals("x1", one.id)
        assertEquals("/h/a", one.original)
        assertTrue(one.isDir)
        val all = FsProtocol.trash(reply("{\"id\":1,\"ok\":true,\"root\":\"/h/t\",\"items\":[$item,{}]}"))!!
        assertEquals("/h/t", all.root)
        assertEquals(1, all.items.size)
    }

    @Test
    fun aSavedAnswerNeedsTheSizeAndTheTime() {
        val s = FsProtocol.saved(reply("{\"id\":1,\"ok\":true,\"path\":\"/f\",\"size\":3,\"modified\":77}"))!!
        assertEquals(3L, s.size)
        assertEquals(77L, s.modified)
        assertNull(FsProtocol.saved(reply("{\"id\":1,\"ok\":true,\"path\":\"/f\"}")))
    }
}
