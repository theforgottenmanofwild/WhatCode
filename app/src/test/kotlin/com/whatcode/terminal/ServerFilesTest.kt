package com.whatcode.terminal

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerFilesTest {

    private val assets = listOf("src/main/assets", "app/src/main/assets").map { File(it, ServerFiles.DIR) }.first { it.isDirectory }

    @Test
    fun everyArchitectureShipsAProgramThatMatchesItsChecksum() {
        for (arch in ServerFiles.ARCHES) {
            val program = File(assets, "$arch/wcterm")
            assertTrue("$arch is missing", program.isFile && program.length() > 0)
            val expected = File(assets, "$arch/wcterm.sha256").readText().trim().substringBefore(' ')
            assertEquals(arch, expected, ServerFiles.sha256(program.readBytes()))
        }
        assertTrue(File(assets, "VERSION").readText().trim().isNotEmpty())
    }

    @Test
    fun unameNamesTheFolder() {
        assertEquals("aarch64", ServerFiles.arch("aarch64"))
        assertEquals("arm", ServerFiles.arch("armv7l"))
        assertEquals("arm", ServerFiles.arch("armv8l"))
        assertEquals("i686", ServerFiles.arch("i686"))
        assertEquals("x86_64", ServerFiles.arch("x86_64"))
        assertNull(ServerFiles.arch("riscv64"))
    }

    @Test
    fun theProgramIsCopiedOnlyWhenTheAppShipsANewerOne() {
        assertTrue(ServerFiles.needsCopy(null, "1"))
        assertTrue(ServerFiles.needsCopy("1", "2"))
        assertTrue(ServerFiles.needsCopy("9", "10"))
        assertFalse(ServerFiles.needsCopy("2", "2"))
        assertFalse(ServerFiles.needsCopy("3", "2"))
    }

    @Test
    fun theInstallScriptChecksTheSumBeforeThePrograMovesIn() {
        val script = ServerFiles.installScript("http://127.0.0.1:1/x", "7")
        assertTrue(script.indexOf("sha256sum") in 0 until script.indexOf("mv -f wcterm.new wcterm"))
        assertTrue(script.contains("chmod 700 wcterm.new"))
        assertTrue(script.contains("echo \"7\" > wcterm.version"))
    }

    private fun fetch(url: String): Pair<Int, ByteArray> {
        val c = URL(url).openConnection() as HttpURLConnection
        val code = c.responseCode
        return code to (if (code == 200) c.inputStream.readBytes() else ByteArray(0))
    }

    @Test
    fun theOneShotServerHandsOutBothFilesAndCloses() {
        val program = ByteArray(100_000) { (it % 251).toByte() }
        val server = OneShotServer(program)
        var done = false
        val thread = Thread { done = server.serve(5000) }.apply { start() }
        assertEquals(404, fetch(server.baseUrl.substringBeforeLast('/') + "/wrong/wcterm").first)
        assertArrayEquals(program, fetch("${server.baseUrl}/wcterm").second)
        val sum = fetch("${server.baseUrl}/wcterm.sha256").second.toString(Charsets.UTF_8)
        assertTrue(sum.startsWith(ServerFiles.sha256(program)))
        thread.join(5000)
        assertTrue(done)
        assertTrue(runCatching { fetch("${server.baseUrl}/wcterm") }.isFailure)
    }

    @Test
    fun theOneShotServerGivesUpWhenNothingAsks() {
        assertFalse(OneShotServer(ByteArray(1)).serve(100))
    }

    @Test
    fun tokensAreLongAndDifferent() {
        val a = ServerFiles.newToken()
        assertTrue(a.length >= 32)
        assertFalse(a == ServerFiles.newToken())
    }
}
