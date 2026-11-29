package com.whatcode.git

import java.io.File
import java.nio.file.Files

/**
 * Where git runs for a folder. The app runs git itself (JGit) for folders it can open, which is any folder on the
 * phone's storage once it has all-files access. Folders it cannot open, such as those in Termux's own storage, go to
 * the terminal server in Termux, which can.
 */
object GitAccess {

    /** True when the app itself can list the folder at [path]. */
    fun appCanReach(path: String): Boolean = try {
        val dir = File(path)
        dir.isDirectory && Files.newDirectoryStream(dir.toPath()).use { true }
    } catch (_: Exception) {
        false
    } catch (_: Error) {
        false
    }

    /** True for a folder inside Termux's private storage, which only Termux can open. */
    fun inTermux(path: String): Boolean =
        TERMUX_ROOTS.any { path == it || path.startsWith("$it/") }

    private val TERMUX_ROOTS = listOf("/data/data/com.termux", "/data/user/0/com.termux")
}
