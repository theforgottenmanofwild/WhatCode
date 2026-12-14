package com.whatcode.settings.sync

import com.whatcode.lsp.LspServerSettings
import com.whatcode.lsp.LspSettings
import com.whatcode.plugins.data.PluginDataFile
import com.whatcode.remote.RemoteDevSettings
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
     * True for a setting that each device keeps to itself: the switch of settings sync, and what can make a program
     * run (the command of a language server on a server, and initialization options), so that whoever can write the
     * file cannot start anything through it.
     */
    fun staysHere(file: String, key: String): Boolean = when (file) {
        SyncSettings.FILE -> true
        RemoteDevSettings.FILE -> RemoteDevSettings.isCommandKey(key)
        LspSettings.FILE -> LspServerSettings.kindOf(key) == LspServerSettings.KeyKind.OPTIONS
        else -> false
    }

    /**
     * What to import from [theirs]: its settings, with those that stay on a device as they are in [mine]. [own] are the
     * plugins whose saved data each device keeps to itself, because they can run programs (see [SyncLocal.ownPlugins]).
     */
    fun toTake(theirs: SettingsBackup.Backup, mine: SettingsBackup.Backup?, own: Set<String> = emptySet()): SettingsBackup.Backup {
        var count = 0
        val sections = theirs.sections.filterKeys { it != SyncSettings.FILE }.mapValues { (file, values) ->
            val taken = values.filterKeys { !staysHere(file, it) }
            count += taken.size
            taken + mine?.sections?.get(file).orEmpty().filterKeys { staysHere(file, it) }
        }
        return SettingsBackup.Backup(sections, count, theirs.skipped, theirs.plugins.filterKeys { it !in own })
    }

    /**
     * A short fingerprint of the settings a backup holds. Two backups that hold the same settings have the same one,
     * whichever version of the app wrote them, when, and in what order; the entries a newer app adds and this one
     * does not know are not in [backup] and so not in it either. What [staysHere] does not count.
     */
    fun digest(backup: SettingsBackup.Backup, own: Set<String> = emptySet()): String {
        val md = MessageDigest.getInstance("SHA-256")
        for (file in backup.sections.keys.sorted()) {
            val values = backup.sections.getValue(file)
            for (key in values.keys.sorted()) {
                if (staysHere(file, key)) continue
                val v = values.getValue(key)
                md.update("$file\u0000$key\u0000${v.javaClass.simpleName}\u0000$v\u0001".toByteArray(Charsets.UTF_8))
            }
        }
        for (id in backup.plugins.keys.sorted()) {
            if (id !in own) md.update(PluginDataFile.fingerprint(id, backup.plugins.getValue(id)).toByteArray(Charsets.UTF_8))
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
