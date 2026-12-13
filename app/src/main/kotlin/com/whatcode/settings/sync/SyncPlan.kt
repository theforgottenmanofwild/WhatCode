package com.whatcode.settings.sync

import com.whatcode.settings.SettingsBackup
import java.security.MessageDigest

/**
 * The rules of settings sync: when two copies of the settings count as the same, and what to do when they are not.
 * Nothing here touches the device (unit tested).
 *
 * A pass looks at three things: the settings on this device, the settings in the sync file, and [Base], what both held
 * the last time they were made the same. Whichever side has moved since then is the newer one. When both have moved,
 * neither is thrown away: the person is asked.
 */
object SyncPlan {

    /** What to do in a pass. */
    enum class Action {
        /** Both sides are as they were. */
        NOTHING,

        /** Write this device's settings to the file. */
        PUSH,

        /** Take the settings of the file. */
        PULL,

        /** Both sides changed (or they met for the first time and differ): leave both as they are and ask. */
        CONFLICT,
    }

    /** The digests of this device's settings and of the file's, as they were when the last pass made them the same. */
    class Base(val local: String, val remote: String)

    /**
     * A short fingerprint of the settings a backup holds. Two backups that hold the same settings have the same one,
     * whichever version of the app wrote them, when, and in what order; the entries a newer app adds and this one
     * does not know are not in [backup] and so not in it either. The switch of settings sync itself does not count:
     * each device keeps its own.
     */
    fun digest(backup: SettingsBackup.Backup): String {
        val md = MessageDigest.getInstance("SHA-256")
        for (file in backup.sections.keys.sorted()) {
            if (file == SyncSettings.FILE) continue
            val values = backup.sections.getValue(file)
            for (key in values.keys.sorted()) {
                val v = values.getValue(key)
                md.update("$file\u0000$key\u0000${v.javaClass.simpleName}\u0000$v\u0001".toByteArray(Charsets.UTF_8))
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** [remote] is the digest of the file, or null when there is no file yet. */
    fun decide(local: String, remote: String?, base: Base?): Action {
        if (remote == null) return Action.PUSH
        if (local == remote) return Action.NOTHING
        // They differ and have never been made the same: there is no telling which one is newer.
        if (base == null) return Action.CONFLICT
        val localMoved = local != base.local
        val remoteMoved = remote != base.remote
        return when {
            localMoved && remoteMoved -> Action.CONFLICT
            remoteMoved -> Action.PULL
            localMoved -> Action.PUSH
            // They differ only in what one side cannot hold (a section an older app does not have), as they did last time.
            else -> Action.NOTHING
        }
    }
}
