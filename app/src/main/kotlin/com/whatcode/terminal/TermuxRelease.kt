package com.whatcode.terminal

import com.whatcode.settings.SettingsBackup
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** The latest Termux on GitHub, and which of its files is for this phone. No Android here. */
object TermuxRelease {
    const val LATEST_URL = "https://api.github.com/repos/termux/termux-app/releases/latest"

    data class Asset(val name: String, val url: String, val size: Long, val sha256: String?)
    data class Release(val version: String, val assets: List<Asset>)

    fun parse(json: String): Release {
        val root = SettingsBackup.Json.parse(json.trim()) as? Map<*, *> ?: throw IllegalArgumentException("Not a release")
        val version = root["tag_name"] as? String ?: throw IllegalArgumentException("The release has no version")
        val assets = (root["assets"] as? List<*>).orEmpty().mapNotNull { raw ->
            val a = raw as? Map<*, *> ?: return@mapNotNull null
            val name = a["name"] as? String ?: return@mapNotNull null
            val url = a["browser_download_url"] as? String ?: return@mapNotNull null
            if (!url.startsWith("https://")) return@mapNotNull null
            val digest = (a["digest"] as? String)?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
            Asset(name, url, a["size"] as? Long ?: 0L, digest)
        }
        return Release(version, assets)
    }

    /** The APK for the first of the phone's [abis] the release has, else the universal one, else null. */
    fun pick(release: Release, abis: List<String>): Asset? {
        val apks = release.assets.filter { it.name.endsWith(".apk") }
        fun find(ending: String) = apks.firstOrNull { it.name.endsWith("_$ending.apk") }
        for (abi in abis) {
            val names = when (abi) {
                "x86", "i686" -> listOf("x86", "i686")
                "arm64-v8a", "armeabi-v7a", "x86_64" -> listOf(abi)
                else -> emptyList()
            }
            for (n in names) find(n)?.let { return it }
        }
        return find("universal")
    }

    /**
     * Copies [input] to [target] through a part file, reporting the bytes done. The target only appears when the whole
     * file arrived and matches [sha256] (when one is known).
     */
    fun save(input: InputStream, target: File, size: Long, sha256: String?, cancelled: () -> Boolean, progress: (Long) -> Unit) {
        val part = File(target.parentFile, target.name + ".part")
        target.parentFile?.mkdirs()
        target.delete()
        val digest = MessageDigest.getInstance("SHA-256")
        var done = 0L
        try {
            part.outputStream().use { out ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    if (cancelled()) throw IOException("Download cancelled")
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    digest.update(buffer, 0, n)
                    done += n
                    progress(n.toLong())
                }
            }
            if (done == 0L || (size > 0 && done != size)) throw IOException("The download is incomplete")
            if (sha256 != null && !hex(digest.digest()).equals(sha256, ignoreCase = true)) {
                throw IOException("The download is corrupted (checksum mismatch)")
            }
            if (!part.renameTo(target)) throw IOException("Couldn't save the download")
        } finally {
            part.delete()
        }
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}
