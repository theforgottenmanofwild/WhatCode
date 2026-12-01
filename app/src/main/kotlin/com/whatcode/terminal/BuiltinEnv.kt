package com.whatcode.terminal

import android.content.Context
import android.os.Build
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Acode-style built-in terminal environment: provisions Alpine Linux minirootfs into the app's private storage
 * and runs the bundled `libwcterm.so` server directly without requiring the external Termux app.
 */
object BuiltinEnv {

    /**
     * The newest stable series, whatever it is when the app is used: its folder always holds the current release.
     * [ALPINE_FALLBACK_VERSION] is the release that was current when this app was built, used only when the list of releases cannot be read.
     */
    private const val ALPINE_SERIES = "latest-stable"
    private const val ALPINE_FALLBACK_VERSION = "3.24.4"
    private const val ALPINE_MIRROR = "https://dl-cdn.alpinelinux.org/alpine"

    /** The oldest Alpine series this version of the app is made for: an older Linux is offered an update. */
    const val MINIMUM_SERIES = "3.24"

    /** `3.24` from `3.24.4`; null when the text is not a release. */
    fun seriesOf(release: String?): String? {
        val parts = release?.trim()?.split('.') ?: return null
        if (parts.size < 2 || parts[0].toIntOrNull() == null || parts[1].toIntOrNull() == null) return null
        return parts[0] + "." + parts[1]
    }

    /** True when [release] (the text of /etc/alpine-release) is from a series older than [minimum]. A text that cannot be read counts as old. */
    fun isOutdated(release: String?, minimum: String = MINIMUM_SERIES): Boolean {
        if (release == null) return false
        val have = seriesOf(release) ?: return true
        val want = minimum.split('.').map { it.toInt() }
        val got = have.split('.').map { it.toInt() }
        return got[0] < want[0] || (got[0] == want[0] && got[1] < want[1])
    }

    fun needsUpdate(context: Context): Boolean = isOutdated(installedRelease(context))

    fun rootfsDir(context: Context): File = File(context.filesDir, "alpine")
    fun homeDir(context: Context): File = File(context.filesDir, "home")
    fun binDir(context: Context): File = File(context.filesDir, "bin")
    fun tmpDir(context: Context): File = File(context.cacheDir, "proot-tmp")

    fun wctermBinary(context: Context): File = File(context.applicationInfo.nativeLibraryDir, "libwcterm.so")

    fun alpineArch(abis: Array<String> = Build.SUPPORTED_ABIS): String? {
        for (abi in abis) {
            when (abi) {
                "arm64-v8a" -> return "aarch64"
                "armeabi-v7a", "armeabi" -> return "armv7"
                "x86_64" -> return "x86_64"
                "x86" -> return "x86"
            }
        }
        return null
    }

    fun isInstalled(context: Context): Boolean =
        File(rootfsDir(context), "etc/alpine-release").isFile

    fun installedRelease(context: Context): String? =
        File(rootfsDir(context), "etc/alpine-release").takeIf { it.isFile }?.readText()?.trim()?.ifEmpty { null }

    /** Resolves the latest minirootfs filename from Alpine's `latest-releases.yaml`, or returns the fallback name. */
    internal fun parseLatestMinirootfs(yaml: String, arch: String): String? {
        val prefix = "alpine-minirootfs-"
        val suffix = "-$arch.tar.gz"
        for (line in yaml.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("file:")) {
                val file = trimmed.removePrefix("file:").trim().trim('"', '\'')
                if (file.startsWith(prefix) && file.endsWith(suffix)) return file
            }
        }
        return null
    }

    /** The line shown while the minirootfs downloads: with a percentage when the size is known, else just the megabytes. */
    internal fun downloadProgressText(read: Long, total: Long): String {
        val mb = String.format(Locale.US, "%.1f", read / (1024.0 * 1024.0))
        if (total <= 0) return "Downloading Alpine Linux… $mb MB"
        val pct = ((read * 100) / total).toInt().coerceIn(0, 100)
        return "Downloading Alpine Linux… $pct% ($mb MB)"
    }

    /** Only one install runs at a time: the setup screen and the terminal service can both ask for it at once. */
    private val installLock = Any()

    /**
     * Downloads and extracts Alpine Linux minirootfs into [rootfsDir], preparing [homeDir] and DNS config. A second
     * caller waits for an install that is already running and then uses its result, unless [force] asks for a fresh one.
     */
    fun install(context: Context, force: Boolean = false, onProgress: (String) -> Unit = {}) = synchronized(installLock) {
        if (!force && isInstalled(context)) {
            onProgress("Alpine Linux ready.")
            return@synchronized
        }
        installNow(context, onProgress)
    }

    private fun installNow(context: Context, onProgress: (String) -> Unit) {
        val arch = alpineArch() ?: throw IOException("Unsupported device architecture: ${Build.SUPPORTED_ABIS.joinToString()}")
        val rootfs = rootfsDir(context)
        val home = homeDir(context)
        val tmp = tmpDir(context)
        home.mkdirs()
        tmp.mkdirs()
        binDir(context).mkdirs()

        onProgress("Checking latest Alpine Linux ($arch)…")
        val releasesBase = "$ALPINE_MIRROR/$ALPINE_SERIES/releases/$arch"
        val fileName = runCatching {
            val yaml = httpGetText("$releasesBase/latest-releases.yaml")
            parseLatestMinirootfs(yaml, arch)
        }.getOrNull() ?: "alpine-minirootfs-$ALPINE_FALLBACK_VERSION-$arch.tar.gz"

        val url = "$releasesBase/$fileName"
        onProgress("Downloading $fileName…")
        // A name of its own, so that nothing else writing to the cache can touch the file while it is read.
        val archive = File.createTempFile("alpine-", ".tar.gz", context.cacheDir)
        val staging = File(rootfs.parentFile, rootfs.name + ".part")
        try {
            downloadFile(url, archive) { read, total ->
                onProgress(downloadProgressText(read, total))
            }
            onProgress("Extracting Alpine Linux…")
            // Unpacked beside the old tree and swapped in only when complete, so a failed or stopped setup never
            // leaves a half-made Alpine that looks installed.
            TarExtractor.deleteTree(staging)
            staging.mkdirs()
            archive.inputStream().use { input ->
                TarExtractor.extractTarGz(input, staging)
            }
            if (!File(staging, "etc/alpine-release").isFile) {
                throw IOException("The Alpine Linux download is incomplete. Try again.")
            }
            configureEnvironment(staging, home)
            TarExtractor.deleteTree(rootfs)
            if (!staging.renameTo(rootfs)) throw IOException("Could not move Alpine Linux into place.")
            writeProfile(rootfs, home)
            onProgress("Alpine Linux ready.")
        } finally {
            archive.delete()
            runCatching { TarExtractor.deleteTree(staging) }
        }
    }

    /** Removes the extracted Alpine rootfs so it can be reinstalled cleanly. */
    fun uninstall(context: Context) = synchronized(installLock) {
        TarExtractor.deleteTree(rootfsDir(context))
    }

    private fun configureEnvironment(rootfs: File, home: File) {
        val etc = File(rootfs, "etc").apply { mkdirs() }
        val resolv = File(etc, "resolv.conf")
        // The archive may carry it as a link; write a real file in its place.
        resolv.delete()
        resolv.writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n")
    }

    /** The shell profile in [home], pointing at the final place of [rootfs]. */
    private fun writeProfile(rootfs: File, home: File) {
        val profile = File(home, ".profile")
        if (!profile.exists()) {
            profile.writeText(
                """
                export HOME="${home.absolutePath}"
                export ALPINE_ROOT="${rootfs.absolutePath}"
                export TERM="xterm-256color"
                export COLORTERM="truecolor"
                """.trimIndent() + "\n",
            )
        }
    }

    /** Starts the bundled `libwcterm.so` directly inside the app's process space. */
    fun startServer(context: Context, endpoint: Endpoint, keepSeconds: Int): Process {
        val bin = wctermBinary(context)
        if (!bin.isFile) {
            throw IOException("Built-in terminal server binary not found at ${bin.absolutePath}")
        }
        val home = homeDir(context).apply { mkdirs() }
        val tmp = tmpDir(context).apply { mkdirs() }
        val rootfs = rootfsDir(context)
        val log = File(context.cacheDir, "wcterm.log")

        val args = listOf(bin.absolutePath) + ServerFiles.startArguments(endpoint, keepSeconds)
        val pb = ProcessBuilder(args)
            .directory(home)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.to(log))

        val env = pb.environment()
        env["HOME"] = home.absolutePath
        env["TMPDIR"] = tmp.absolutePath
        env["ALPINE_ROOT"] = rootfs.absolutePath
        env["PREFIX"] = if (rootfs.isDirectory) rootfs.absolutePath else "/system"
        env["LANG"] = "en_US.UTF-8"
        env["TERM"] = "xterm-256color"
        env["COLORTERM"] = "truecolor"
        env["PATH"] = listOf(
            binDir(context).absolutePath,
            File(rootfs, "usr/local/bin").absolutePath,
            File(rootfs, "usr/bin").absolutePath,
            File(rootfs, "bin").absolutePath,
            "/system/bin",
            "/system/xbin",
        ).joinToString(":")

        return pb.start()
    }

    /** The native libraries the app ships for proot (see scripts/fetch-proot.sh). */
    fun prootFiles(context: Context): List<File> {
        val dir = File(context.applicationInfo.nativeLibraryDir)
        return PROOT_LIBS.map { File(dir, it) }
    }

    /** Where proot is started from: the links that give its libraries the names it asks for are made first. */
    fun proot(context: Context): Proot {
        val native = File(context.applicationInfo.nativeLibraryDir)
        val links = Proot.ensureLinks(native, File(context.filesDir, "prootlib"))
        return Proot(
            File(native, "libproot.so"), File(native, "libproot-loader.so"), listOf(links, native),
            rootfsDir(context), homeDir(context).apply { mkdirs() }, tmpDir(context).apply { mkdirs() },
        )
    }

    /** The part of the app's own environment that programs started from it keep (the Android folders). */
    fun hostEnv(): Map<String, String> =
        HOST_ENV.mapNotNull { name -> System.getenv(name)?.let { name to it } }.toMap()

    private val PROOT_LIBS = listOf("libproot.so", "libproot-loader.so", "libtalloc.so", "libandroid-shmem.so")
    private val HOST_ENV = listOf("ANDROID_ROOT", "ANDROID_DATA", "ANDROID_I18N_ROOT", "ANDROID_TZDATA_ROOT", "ANDROID_ART_ROOT")

    private fun httpGetText(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode} from $url")
            return conn.inputStream.bufferedReader().readText()
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadFile(url: String, dest: File, onBytes: (Long, Long) -> Unit) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode} downloading $url")
            val total = conn.contentLengthLong
            val buf = ByteArray(64 * 1024)
            var read = 0L
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        onBytes(read, total)
                    }
                }
            }
            if (total > 0 && read != total) {
                throw IOException("The download stopped early ($read of $total bytes). Check the connection and try again.")
            }
        } finally {
            conn.disconnect()
        }
    }
}
