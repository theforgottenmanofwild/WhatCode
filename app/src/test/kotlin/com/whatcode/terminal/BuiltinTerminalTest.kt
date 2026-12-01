package com.whatcode.terminal

import com.whatcode.settings.TerminalSettings
import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream

class BuiltinTerminalTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class MapStore : ValueStore {
        private val map = HashMap<String, Any?>()
        override fun get(key: String): Any? = map[key]
        override fun put(key: String, value: Any?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    @Test
    fun terminalSettingsDefaultsToBuiltinBackend() {
        val settings = TerminalSettings(MapStore())
        assertEquals(TerminalSettings.Backend.BUILTIN, settings.backend)
        settings.backend = TerminalSettings.Backend.TERMUX
        assertEquals(TerminalSettings.Backend.TERMUX, settings.backend)
        settings.reset()
        assertEquals(TerminalSettings.Backend.BUILTIN, settings.backend)
    }

    @Test
    fun parsesLatestAlpineMinirootfsFromYaml() {
        val yaml = """
            - branch: v3.20
              arch: aarch64
              file: alpine-standard-3.20.3-aarch64.iso
            - branch: v3.20
              arch: aarch64
              file: alpine-minirootfs-3.20.3-aarch64.tar.gz
        """.trimIndent()
        assertEquals("alpine-minirootfs-3.20.3-aarch64.tar.gz", BuiltinEnv.parseLatestMinirootfs(yaml, "aarch64"))
    }

    @Test
    fun downloadProgressTextKeepsThePercentSignAndBracket() {
        assertEquals("Downloading Alpine Linux… 50% (1.0 MB)", BuiltinEnv.downloadProgressText(1024 * 1024, 2 * 1024 * 1024))
        assertEquals("Downloading Alpine Linux… 100% (3.5 MB)", BuiltinEnv.downloadProgressText(3_670_016, 1_000_000))
        assertEquals("Downloading Alpine Linux… 2.0 MB", BuiltinEnv.downloadProgressText(2 * 1024 * 1024, -1))
    }

    @Test
    fun mapsAllAndroidAbisToAlpineArches() {
        assertEquals("aarch64", BuiltinEnv.alpineArch(arrayOf("arm64-v8a")))
        assertEquals("armv7", BuiltinEnv.alpineArch(arrayOf("armeabi-v7a")))
        assertEquals("x86_64", BuiltinEnv.alpineArch(arrayOf("x86_64")))
        assertEquals("x86", BuiltinEnv.alpineArch(arrayOf("x86")))
    }

    @Test
    fun extractsTarGzRegularFilesAndDirectories() {
        val tarBytes = buildSingleFileTarGz("etc/alpine-release", "3.20.3\n".toByteArray())
        val dest = tmp.newFolder("rootfs")
        TarExtractor.extractTarGz(ByteArrayInputStream(tarBytes), dest)
        val release = File(dest, "etc/alpine-release")
        assertTrue(release.isFile)
        assertEquals("3.20.3\n", release.readText())
    }

    private fun buildSingleFileTarGz(name: String, content: ByteArray): ByteArray {
        val header = ByteArray(512)
        name.toByteArray().copyInto(header, 0)
        "0000644\u0000".toByteArray().copyInto(header, 100)
        "0000000\u0000".toByteArray().copyInto(header, 108)
        "0000000\u0000".toByteArray().copyInto(header, 116)
        "%011o\u0000".format(content.size).toByteArray().copyInto(header, 124)
        "00000000000\u0000".toByteArray().copyInto(header, 136)
        "        ".toByteArray().copyInto(header, 148)
        header[156] = '0'.code.toByte()
        "ustar\u000000".toByteArray().copyInto(header, 257)
        val sum = header.sumOf { it.toInt() and 0xFF }
        "%06o\u0000 ".format(sum).toByteArray().copyInto(header, 148)

        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gz ->
            gz.write(header)
            gz.write(content)
            val rem = content.size % 512
            if (rem != 0) gz.write(ByteArray(512 - rem))
            gz.write(ByteArray(1024))
        }
        return baos.toByteArray()
    }

    @Test
    fun seriesIsTheFirstTwoNumbers() {
        assertEquals("3.24", BuiltinEnv.seriesOf("3.24.4"))
        assertEquals("3.20", BuiltinEnv.seriesOf(" 3.20.3\n"))
        assertEquals(null, BuiltinEnv.seriesOf("edge"))
        assertEquals(null, BuiltinEnv.seriesOf(null))
    }

    @Test
    fun anOlderSeriesNeedsAnUpdate() {
        assertTrue(BuiltinEnv.isOutdated("3.20.3"))
        assertTrue(BuiltinEnv.isOutdated("3.23.9"))
        assertTrue(BuiltinEnv.isOutdated("2.99.0"))
        assertTrue(!BuiltinEnv.isOutdated("3.24.0"))
        assertTrue(!BuiltinEnv.isOutdated("3.24.4"))
        assertTrue(!BuiltinEnv.isOutdated("3.25.1"))
        assertTrue(!BuiltinEnv.isOutdated("4.0.0"))
    }

    @Test
    fun nothingInstalledIsNotOutdatedAndAnUnreadableTextIs() {
        assertTrue(!BuiltinEnv.isOutdated(null))
        assertTrue(BuiltinEnv.isOutdated("edge"))
    }
}
