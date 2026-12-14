package com.whatcode.plugins.web

import java.io.File
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TarTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val long = "a-folder-with-a-long-name/".repeat(5) + "file.js"
    private val files = linkedMapOf(
        "plugin.json" to "{}".toByteArray(), "lib/empty.js" to ByteArray(0), "big.bin" to ByteArray(1500) { it.toByte() }, long to "x".toByteArray(),
    )

    private fun tar(folder: File, vararg args: String) {
        val p = ProcessBuilder(listOf("tar") + args).directory(folder).redirectErrorStream(true).start()
        val said = p.inputStream.readBytes().toString(Charsets.UTF_8)
        assertEquals(said, 0, p.waitFor())
    }

    private fun assumeTar() =
        assumeTrue("tar is not installed here", runCatching { ProcessBuilder("tar", "--version").start().waitFor() == 0 }.getOrDefault(false))

    private fun same(read: Map<String, ByteArray>) {
        assertEquals(files.keys.sorted(), read.keys.sorted())
        for ((name, bytes) in files) assertArrayEquals(name, bytes, read[name])
    }

    @Test
    fun whatIsWrittenIsReadBack() = same(Tar.read(Tar.write(files), 100))

    @Test
    fun theSystemsTarUnpacksWhatIsWritten() {
        assumeTar()
        val dir = tmp.newFolder("out")
        File(dir, "a.tar").writeBytes(Tar.write(files))
        tar(dir, "-xf", "a.tar")
        for ((name, bytes) in files) assertArrayEquals(name, bytes, File(dir, name).readBytes())
    }

    @Test
    fun whatTheSystemsTarMakesIsReadWithoutItsLinks() {
        assumeTar()
        val dir = tmp.newFolder("in")
        for ((name, bytes) in files) File(dir, name).apply { parentFile?.mkdirs() }.writeBytes(bytes)
        java.nio.file.Files.createSymbolicLink(File(dir, "link").toPath(), File("/etc/hosts").toPath())
        val out = File(tmp.root, "b.tar")
        tar(dir, "-cf", out.absolutePath, ".")
        same(Tar.read(out.readBytes(), 100))
    }

    @Test
    fun tooManyFilesAndDamageAreRefused() {
        assertThrows(IOException::class.java) { Tar.read(Tar.write(files), 2) }
        // Cut off in the middle of big.bin.
        val damaged = Tar.write(files).copyOf(2500)
        assertThrows(IOException::class.java) { Tar.read(damaged, 100) }
        assertThrows(IOException::class.java) { Tar.read(ByteArray(1024) { 'z'.code.toByte() }, 100) }
    }
}
