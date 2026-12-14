package com.whatcode.plugins.web

import com.whatcode.lsp.InstallScripts
import com.whatcode.plugins.PluginZip
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A new, empty folder that both the app and the build's shell can reach. */
interface BuildSpace {
    /** The folder as the shell sees it. */
    val path: String

    fun write(name: String, bytes: ByteArray)

    /** The whole file, or null when there is none; throws when it is longer than [limit]. */
    fun read(name: String, limit: Int): ByteArray?

    /** Removes the folder. */
    fun delete()
}

/** Runs a shell script and returns its exit code, or null when it was stopped. What it prints goes to [output]. */
fun interface BuildShell {
    fun run(script: String, folder: String, output: (String) -> Unit): Int?
}

/**
 * Builds a plugin from its source in the terminal environment: the files go into a new folder, the plugin's own build
 * command runs there, and what it leaves in `dist/` comes back as a zip, which is then checked like any other.
 * No Android here (unit tested with the host's shell).
 */
object PluginBuilder {

    const val MAX_SOURCE_ZIP = 16 * 1024 * 1024
    private const val MAX_SOURCE_FILES = 2_000
    private const val MAX_SOURCE_BYTES = 32 * 1024 * 1024
    private const val MAX_RESULT = PluginZip.MAX_TOTAL_BYTES + 1024 * 1024
    private const val SOURCE = "source.tar"
    private const val RESULT = "result.tar"
    private const val NO_DIST = 97

    /** The source files of a downloaded repository, out of the one folder that holds them. */
    fun sourceFiles(zip: ByteArray): Map<String, ByteArray> {
        val all = PluginZip.unpack(zip.inputStream(), MAX_SOURCE_FILES, MAX_SOURCE_BYTES.toLong(), MAX_SOURCE_BYTES)
        val top = all.keys.map { it.substringBefore('/', "") }.toSet().singleOrNull()
        return if (top.isNullOrEmpty()) all else all.mapKeys { it.key.removePrefix("$top/") }
    }

    fun script(command: String, folder: String): String = listOf(
        "set -e",
        "cd " + InstallScripts.quote(folder),
        "mkdir src",
        "tar -xf $SOURCE -C src",
        "(",
        "cd src",
        command,
        ")",
        "if [ ! -f src/dist/plugin.json ]; then echo 'The build left no dist/plugin.json.'; exit $NO_DIST; fi",
        "tar -cf $RESULT -C src/dist .",
    ).joinToString("\n")

    /** The built plugin as a zip. Blocks until the build ends. */
    fun build(sourceZip: ByteArray, command: String, space: BuildSpace, shell: BuildShell, output: (String) -> Unit): ByteArray {
        try {
            space.write(SOURCE, Tar.write(sourceFiles(sourceZip)))
            val code = shell.run(script(command, space.path), space.path, output) ?: throw IOException("The build was stopped.")
            if (code == NO_DIST) throw IOException("The build left no dist/plugin.json.")
            if (code != 0) throw IOException("The build failed with exit code $code.")
            val tar = space.read(RESULT, MAX_RESULT) ?: throw IOException("The build left no result.")
            return zip(Tar.read(tar, PluginZip.MAX_FILES))
        } finally {
            runCatching { space.delete() }
        }
    }

    private fun zip(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
