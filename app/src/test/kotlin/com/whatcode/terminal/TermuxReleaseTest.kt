package com.whatcode.terminal

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxReleaseTest {

    private fun asset(abi: String, digest: String = "null") =
        """{"name":"termux-app_v0.118.3+github-debug_$abi.apk","size":3,"digest":$digest,
            "browser_download_url":"https://example.com/$abi.apk","uploader":{"id":1}}"""

    private val release = TermuxRelease.parse(
        """{"tag_name":"v0.118.3","draft":false,"assets":[
            ${asset("arm64-v8a", "\"sha256:abc\"")}, ${asset("armeabi-v7a")}, ${asset("x86_64")}, ${asset("x86")},
            ${asset("universal")}, {"name":"sums.txt","browser_download_url":"https://example.com/sums.txt"}]}""",
    )

    private fun picked(vararg abis: String) = TermuxRelease.pick(release, abis.toList())?.url?.substringAfterLast('/')

    @Test
    fun theReleaseIsRead() {
        assertEquals("v0.118.3", release.version)
        assertEquals(6, release.assets.size)
        assertEquals("abc", release.assets[0].sha256)
        assertNull(release.assets[1].sha256)
    }

    @Test
    fun theFirstSupportedAbiWins() {
        assertEquals("arm64-v8a.apk", picked("arm64-v8a", "armeabi-v7a"))
        assertEquals("armeabi-v7a.apk", picked("armeabi-v7a", "armeabi"))
        assertEquals("x86_64.apk", picked("x86_64", "x86"))
        assertEquals("x86.apk", picked("x86"))
        assertEquals("universal.apk", picked("riscv64"))
    }

    @Test
    fun noFittingFileGivesNothing() {
        assertNull(TermuxRelease.pick(TermuxRelease.Release("1", emptyList()), listOf("arm64-v8a")))
    }

    @Test
    fun somethingElseIsNotARelease() {
        assertThrows(IllegalArgumentException::class.java) { TermuxRelease.parse("""{"message":"rate limited"}""") }
    }

    private fun save(target: File, sum: String?, size: Long = 3, cancelled: Boolean = false) =
        TermuxRelease.save("abc".byteInputStream(), target, size, sum, { cancelled }) {}

    private val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test
    fun aMatchingFileIsSaved() = withFolder { target ->
        save(target, abc)
        assertEquals("abc", target.readText())
    }

    @Test
    fun aMismatchIsRefusedAndNothingIsLeft() = withFolder { target ->
        assertThrows(IOException::class.java) { save(target, "00") }
        assertFalse(target.exists())
        assertTrue(target.parentFile!!.list()!!.isEmpty())
    }

    @Test
    fun aShortOrCancelledDownloadIsRefused() = withFolder { target ->
        assertThrows(IOException::class.java) { save(target, null, size = 9) }
        assertThrows(IOException::class.java) { save(target, null, cancelled = true) }
        assertFalse(target.exists())
    }

    private fun withFolder(test: (File) -> Unit) {
        val dir = kotlin.io.path.createTempDirectory("termux").toFile()
        try {
            test(File(dir, "termux.apk"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
