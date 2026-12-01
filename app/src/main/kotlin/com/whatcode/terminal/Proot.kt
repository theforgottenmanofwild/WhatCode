package com.whatcode.terminal

import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * How a program of the built-in Alpine Linux is started: Alpine's programs are linked for musl and look for their
 * loader and libraries at fixed places, so they cannot be run straight from the app's folder. proot runs them with
 * Alpine's folder as the root of the file system. The files are the ones the app ships as native libraries. No Android
 * here (unit tested).
 */
class Proot(
    /** The proot program. */
    private val program: File,
    /** The small program proot starts the first one with. */
    private val loader: File,
    /** Folders proot's own libraries are looked for in, first to last. */
    private val libraryDirs: List<File>,
    /** Alpine's folder, the root of what runs. */
    private val rootfs: File,
    /** The home folder of the person inside Alpine (/root there). */
    private val home: File,
    /** Where proot keeps its scratch files. */
    private val tmp: File,
) {
    /** What to run, and in which environment. */
    class Launch(val argv: List<String>, val env: Map<String, String>)

    /**
     * The command that runs [command] inside Alpine, starting in [cwd] (a path inside Alpine). [seccomp] false turns
     * proot's use of the kernel's filter off: slower, but it works where the filter is refused. [hostEnv] is what the
     * app's own environment must keep (the Android folders), [extraEnv] what is set inside Alpine.
     */
    fun launch(
        command: List<String>,
        cwd: String = "/root",
        seccomp: Boolean = true,
        hostEnv: Map<String, String> = emptyMap(),
        extraEnv: Map<String, String> = emptyMap(),
        /** Folders of the phone made visible inside Alpine at the same path, so a project is found where the app says it is. */
        binds: List<String> = emptyList(),
    ): Launch {
        val argv = ArrayList<String>()
        argv += program.absolutePath
        argv += listOf("--kill-on-exit", "--link2symlink", "-0")
        argv += listOf("-r", rootfs.absolutePath)
        argv += listOf("-b", "/dev", "-b", "/proc")
        argv += listOf("-b", "${home.absolutePath}:/root")
        for (b in binds.distinct()) if (b.startsWith("/") && ':' !in b && b != "/") argv += listOf("-b", b)
        argv += listOf("-w", cwd)
        argv += command
        val env = LinkedHashMap<String, String>()
        env.putAll(hostEnv)
        env["HOME"] = "/root"
        env["USER"] = "root"
        env["LOGNAME"] = "root"
        env["PATH"] = INNER_PATH
        env["LANG"] = "C.UTF-8"
        env["TERM"] = "xterm-256color"
        env["TMPDIR"] = "/tmp"
        env["PROOT_LOADER"] = loader.absolutePath
        env["PROOT_TMP_DIR"] = tmp.absolutePath
        env["LD_LIBRARY_PATH"] = libraryDirs.joinToString(":") { it.absolutePath }
        if (!seccomp) env["PROOT_NO_SECCOMP"] = "1"
        env.putAll(extraEnv)
        return Launch(argv, env)
    }

    companion object {
        const val INNER_PATH = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"

        /** The names proot's libraries are asked for by; the app ships them under `lib….so` names, so links bridge the two. */
        val LIBRARY_LINKS = mapOf("libtalloc.so.2" to "libtalloc.so")

        /**
         * Makes [linkDir] hold the names proot asks for, each a link to the library in [nativeDir], and returns it.
         * Links that are already right are left alone.
         */
        fun ensureLinks(nativeDir: File, linkDir: File): File {
            linkDir.mkdirs()
            for ((name, target) in LIBRARY_LINKS) {
                val link = linkDir.toPath().resolve(name)
                val want = File(nativeDir, target).toPath()
                if (Files.isSymbolicLink(link) && Files.readSymbolicLink(link) == want) continue
                try {
                    Files.deleteIfExists(link)
                    Files.createSymbolicLink(link, want)
                } catch (e: IOException) {
                    throw IOException("Could not link $name: ${e.message}")
                }
            }
            return linkDir
        }
    }
}
