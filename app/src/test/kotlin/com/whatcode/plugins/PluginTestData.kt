package com.whatcode.plugins

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Plugin manifests and zips for the tests of this folder. */
object PluginTestData {

    fun manifest(
        id: String = "com.example.todo-lens",
        version: String = "1.2.0",
        permissions: String = """[{"name":"editor.read","scope":"open","mode":"strict","reason":"Finds TODO comments"}]""",
        activation: String = """["onStartup"]""",
        extra: String = "",
    ): String = """
        {"id":"$id","name":"Todo Lens","version":"$version","api":1,"main":"main.js",
         "activation":$activation,"permissions":$permissions$extra}
    """.trimIndent()

    fun parsed(text: String): PluginManifest {
        val p = PluginManifestFile.parse(text)
        check(p.manifest != null) { p.error ?: "no manifest" }
        return p.manifest
    }

    fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, text) in files) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray())
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    fun pluginZip(manifest: String = manifest(), prefix: String = ""): ByteArray =
        zip("${prefix}plugin.json" to manifest, "${prefix}main.js" to "// a plugin\n")

    fun stream(bytes: ByteArray) = ByteArrayInputStream(bytes)
}
