package com.whatcode.explorer

import android.content.Context
import com.whatcode.explorer.logic.ExplorerPaths
import com.whatcode.explorer.logic.ExplorerTrash
import java.io.File

/**
 * Where the Trash folders are: one on each storage volume (so deleting is a rename and never a copy) and the app's own
 * as the fallback (see [ExplorerTrash.rootFor]). The volumes are looked up once per call of [volumes], so a job that
 * trashes many items asks for them once.
 */
internal object TrashRoots {

    fun privateRoot(context: Context): File = File(context.filesDir, "trash")

    fun volumes(context: Context): List<File> = StorageRoots.list(context).map { File(it.path) }

    /** The trash folder for each file deleted, with the [volumes] looked up once. */
    fun resolver(context: Context): (File) -> File {
        val vols = volumes(context)
        val fallback = privateRoot(context)
        return { file -> ExplorerTrash.rootFor(file, vols, fallback) }
    }

    /** Every trash folder that exists. */
    fun all(context: Context): List<File> = ExplorerTrash.roots(volumes(context), privateRoot(context))

    /** True when [a] and [b] are on the same storage volume, so a move from one to the other is only a rename. */
    fun sameVolume(a: File, b: File, volumes: List<File>): Boolean {
        fun volumeOf(f: File): String? = volumes
            .map { ExplorerPaths.normalize(it.path) }
            .filter { ExplorerPaths.isInside(ExplorerPaths.normalize(f.absolutePath), it) }
            .maxByOrNull { it.length }
        val va = volumeOf(a)
        return va != null && va == volumeOf(b)
    }
}
