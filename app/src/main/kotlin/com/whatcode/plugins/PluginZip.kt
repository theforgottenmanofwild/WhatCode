package com.whatcode.plugins

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/** The files of a plugin that was read from a zip, with its manifest. */
class PluginPackage(val manifest: PluginManifest, val files: Map<String, ByteArray>)

/** A plugin package, or why the zip cannot be used. */
class ReadPackage(val pack: PluginPackage?, val error: String? = null)

/**
 * Reads a plugin from a zip file. The zip comes from outside the app, so nothing in it is trusted: its size, its
 * number of files and the length of every file are capped by what is actually read (not by what the zip says), names
 * that lead out of the plugin's folder are refused, and nothing is written until the whole zip has been checked.
 * `plugin.json` may be at the top of the zip or inside the one folder that holds everything, as a downloaded
 * repository is. No Android here (unit tested).
 */
object PluginZip {

    const val MAX_FILES = 500
    const val MAX_FILE_BYTES = 4 * 1024 * 1024
    const val MAX_TOTAL_BYTES = 8 * 1024 * 1024
    private const val MAX_NAME = 200
    private const val MAX_DEPTH = 12

    /** What is wrong with a package, in words for the person. */
    internal class Bad(message: String) : java.io.IOException(message)

    fun read(input: InputStream): ReadPackage = try {
        ReadPackage(packOf(unpack(input, MAX_FILES, MAX_TOTAL_BYTES.toLong(), MAX_FILE_BYTES)))
    } catch (e: Bad) {
        ReadPackage(null, e.message)
    } catch (e: java.util.zip.ZipException) {
        ReadPackage(null, "This is not a zip file that can be read.")
    } catch (e: java.io.IOException) {
        ReadPackage(null, "The file could not be read: ${e.message ?: e.javaClass.simpleName}")
    }

    /**
     * The files of a zip by their checked names, within the limits given. Also used for the source of a plugin that
     * is built on the device, which may be larger than a plugin itself.
     */
    internal fun unpack(input: InputStream, maxFiles: Int, maxTotal: Long, maxFile: Int): LinkedHashMap<String, ByteArray> {
        val files = LinkedHashMap<String, ByteArray>()
        val seen = HashSet<String>()
        var total = 0L
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (entry.isDirectory) continue
                if (name.startsWith("__MACOSX/") || name.substringAfterLast('/') == ".DS_Store") continue
                val path = clean(name)
                if (!seen.add(path.lowercase())) throw Bad("The zip holds \"$path\" twice, or two files whose names differ only in capital letters.")
                if (files.size >= maxFiles) throw Bad("The zip holds more than $maxFiles files.")
                val out = ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val n = zip.read(chunk)
                    if (n < 0) break
                    if (out.size() + n > maxFile) throw Bad("\"$path\" is larger than ${maxFile / (1024 * 1024)} MB.")
                    total += n
                    if (total > maxTotal) throw Bad("The zip holds more than ${maxTotal / (1024 * 1024)} MB of files.")
                    out.write(chunk, 0, n)
                }
                files[path] = out.toByteArray()
            }
        }
        if (files.isEmpty()) throw Bad("The zip has no files in it.")
        return files
    }

    /** A name from the zip as a path inside the plugin, or a refusal. */
    private fun clean(name: String): String {
        if (name.length > MAX_NAME) throw Bad("A file name in the zip is longer than $MAX_NAME characters.")
        if (name.contains('\\') || name.contains('\u0000') || name.startsWith("/") || name.any { it < ' ' }) {
            throw Bad("The zip holds a file name that is not allowed.")
        }
        val parts = name.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) throw Bad("The zip holds a file name that leads out of the plugin's folder: \"${name.take(60)}\".")
        if (parts.size > MAX_DEPTH) throw Bad("The zip holds folders nested more than $MAX_DEPTH deep.")
        return name
    }

    /**
     * The package that [all] (files by their paths) make, or a refusal: the manifest is read and checked, and the file
     * it names as its main one must be there. Also used for a plugin that is read from a folder.
     */
    internal fun packOf(all: LinkedHashMap<String, ByteArray>): PluginPackage {
        val folder = when {
            all.containsKey(PluginManifestFile.NAME) -> ""
            else -> {
                val tops = all.keys.map { it.substringBefore('/', "") }.toSet()
                val only = tops.singleOrNull()
                if (only != null && only.isNotEmpty() && all.containsKey("$only/${PluginManifestFile.NAME}")) "$only/" else null
            }
        } ?: throw Bad("The zip has no ${PluginManifestFile.NAME} at its top.")
        val files = LinkedHashMap<String, ByteArray>()
        for ((path, bytes) in all) {
            if (!path.startsWith(folder)) throw Bad("\"$path\" is outside the folder that holds ${PluginManifestFile.NAME}.")
            files[path.removePrefix(folder)] = bytes
        }
        val manifestBytes = files.getValue(PluginManifestFile.NAME)
        if (manifestBytes.size > PluginManifestFile.MAX_BYTES) throw Bad("${PluginManifestFile.NAME} is longer than ${PluginManifestFile.MAX_BYTES / 1024} KB.")
        val text = try {
            Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(manifestBytes)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            throw Bad("${PluginManifestFile.NAME} is not UTF-8 text.")
        }
        val parsed = PluginManifestFile.parse(text)
        val manifest = parsed.manifest ?: throw Bad("${PluginManifestFile.NAME}: ${parsed.error}")
        if (!files.containsKey(manifest.main.removePrefix("./"))) throw Bad("${PluginManifestFile.NAME} names \"${manifest.main}\" as its main file, and the zip has none.")
        return PluginPackage(manifest, files)
    }
}
