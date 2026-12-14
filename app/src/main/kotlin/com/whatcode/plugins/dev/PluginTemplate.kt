package com.whatcode.plugins.dev

import java.io.File
import java.io.IOException

/**
 * The files a new plugin starts from: the template of the plugin SDK (plugin-sdk/template/) and the TypeScript
 * definitions (plugin-sdk/whatcode.d.ts) next to it, so that an editor that reads jsconfig.json finds them. They are
 * put into a folder of the developer's, and nothing that is already there is ever written over. No Android here (unit
 * tested); where the files are read from is the caller's business.
 */
object PluginTemplate {

    /** The name the definitions get inside a plugin's folder. */
    const val DEFINITIONS = "whatcode.d.ts"

    /** What putting the files in a folder came to: the names written, or why nothing was. */
    class Created(val written: List<String> = emptyList(), val error: String? = null)

    /** The template's [files] (by their path inside the template) with the [definitions] added, in a stable order. */
    fun files(template: Map<String, ByteArray>, definitions: ByteArray): LinkedHashMap<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        for (name in template.keys.sorted()) out[name] = template.getValue(name)
        out[DEFINITIONS] = definitions
        return out
    }

    /**
     * Writes [files] into [folder]. Either all of them are written or none: when a file of that name is already there,
     * nothing is touched and the answer says which; when writing fails half way, what was written is taken away again.
     */
    fun create(folder: File, files: Map<String, ByteArray>): Created {
        if (!folder.isDirectory) return Created(error = "There is no folder at ${folder.path}.")
        val taken = files.keys.filter { File(folder, it).exists() }
        if (taken.isNotEmpty()) {
            return Created(error = "The folder already has ${taken.joinToString(", ")}, so nothing was written.")
        }
        val written = ArrayList<File>()
        try {
            for ((name, bytes) in files) {
                val target = File(folder, name)
                // A name of the template is a plain relative path; one that leaves the folder is not written.
                if (target.canonicalFile.parentFile?.canonicalPath?.startsWith(folder.canonicalPath) != true) {
                    throw IOException("\"$name\" is not inside the folder")
                }
                target.parentFile?.mkdirs()
                target.writeBytes(bytes)
                written.add(target)
            }
        } catch (e: IOException) {
            written.forEach { it.delete() }
            return Created(error = "The files could not be written: ${e.message ?: e.javaClass.simpleName}")
        } catch (e: SecurityException) {
            written.forEach { it.delete() }
            return Created(error = "The files could not be written: the app may not change this folder.")
        }
        return Created(written = files.keys.toList())
    }
}
