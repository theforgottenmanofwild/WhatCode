package com.whatcode.terminal

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class FsSaveTest {

    /** Stands in for the server: keeps what it was sent and fails the request numbered [failAt] with [code]. */
    private class Fake(val failAt: Int = -1, val code: String = "failed", val sizeOff: Int = 0) {
        val sent = ArrayList<Map<String, Any?>>()
        val file = ByteArrayOutputStream()
        var aborts = 0

        fun write(fields: Map<String, Any?>): FsResult<FsReply> {
            sent.add(fields)
            if (sent.size - 1 == failAt) return FsResult.Failed(FsFailure(code, ""))
            file.write(Base64.getDecoder().decode(fields["data"] as String))
            val body = mapOf("path" to "/f", "size" to file.size() + sizeOff, "modified" to 99L)
            return FsResult.Ok(FsReply(1, true, body, null))
        }

        fun save(text: String, cancelled: Boolean = false): FsResult<FsSaved> =
            FsSave.run(::write, { aborts++ }, text.toByteArray(), 42, "t", AtomicBoolean(cancelled), pieceSize = 4)
    }

    private fun code(r: FsResult<FsSaved>) = (r as FsResult.Failed).failure.code

    @Test
    fun theDataGoesInPiecesAndOnlyTheLastRequestCommits() {
        val fake = Fake()
        val r = fake.save("0123456789")
        assertEquals(99L, (r as FsResult.Ok).value.modified)
        assertArrayEquals("0123456789".toByteArray(), fake.file.toByteArray())
        assertEquals(listOf(0, 4, 8, 10), fake.sent.map { it["offset"] })
        assertEquals(listOf(null, null, null, true), fake.sent.map { it["commit"] })
        assertEquals(42L, fake.sent.last()["expect"])
        assertEquals(0, fake.aborts)
    }

    @Test
    fun anEmptyFileIsOneCommit() {
        val fake = Fake()
        fake.save("")
        assertEquals(1, fake.sent.size)
        assertEquals(true, fake.sent[0]["commit"])
    }

    @Test
    fun aFailedPieceThrowsThePartFileAwayAndNeverCommits() {
        val fake = Fake(failAt = 1, code = "denied")
        assertEquals("denied", code(fake.save("0123456789")))
        assertEquals(2, fake.sent.size)
        assertEquals(1, fake.aborts)
    }

    @Test
    fun aChangedFileIsReported() {
        assertEquals("changed", code(Fake(failAt = 1, code = "changed").save("abc")))
    }

    @Test
    fun anUncertainCommitIsLeftAlone() {
        val fake = Fake(failAt = 1, code = "unsure")
        assertEquals("unsure", code(fake.save("abc")))
        assertEquals(0, fake.aborts)
    }

    @Test
    fun cancellingSendsNothing() {
        val fake = Fake()
        assertEquals("cancelled", code(fake.save("abc", cancelled = true)))
        assertEquals(0, fake.sent.size)
    }

    @Test
    fun aWrongSizeAfterSavingIsAFailure() {
        assertEquals("failed", code(Fake(sizeOff = 1).save("abc")))
    }
}
