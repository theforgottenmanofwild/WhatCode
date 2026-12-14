package com.whatcode.plugins.registry

import java.io.IOException

/**
 * A small registry as the registry repository's own generator wrote it (src/test/resources/registry/data, made by
 * scripts/sample.mjs there, which also checks that the copy has not drifted), with a record of what was asked for.
 * Seven plugins in three files of entries; the last of them, com.g.old-helper, is marked stale.
 */
class SampleRegistry : RegistrySource {

    val asked = ArrayList<String>()

    /** Set to make every request fail as with no network. */
    var offline = false

    override fun get(path: String, maxBytes: Int): ByteArray {
        asked.add(path)
        if (offline) throw IOException("No network.")
        val bytes = text(path)?.toByteArray() ?: throw IOException("Not found.")
        if (bytes.size > maxBytes) throw IOException("The file is too large.")
        return bytes
    }

    companion object {
        fun text(path: String): String? =
            SampleRegistry::class.java.getResourceAsStream("/registry/data/$path")?.use { String(it.readBytes(), Charsets.UTF_8) }

        fun resource(path: String): String =
            SampleRegistry::class.java.getResourceAsStream(path)!!.use { String(it.readBytes(), Charsets.UTF_8) }
    }
}
