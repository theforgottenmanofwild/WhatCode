package com.whatcode.settings.sync

import com.whatcode.settings.SettingsBackup
import java.io.IOException

/** How a pass ended. */
enum class Outcome {
    /** The two sides were the same, or nothing on either had moved. */
    IN_SYNC,

    /** This device's settings were written to the file. */
    SENT,

    /** The file's settings were taken. */
    RECEIVED,

    /** Both sides changed; nothing was touched. */
    CONFLICT,

    /** The file is not one that can be used, and it was left as it is. */
    BLOCKED,

    /** Something went wrong; nothing was changed (or, for a write that failed half way, only the file). */
    FAILED,
}

/** What a pass did, in words for the person. [error] is set when something unexpected went wrong and is worth logging. */
class SyncResult(val outcome: Outcome, val words: String, val error: Throwable? = null)

/** The settings of this device. */
interface SyncLocal {
    /** The JSON text of a backup of the settings as they are now. */
    fun export(): String

    /** Puts the settings of [backup] in place of the ones here. */
    fun import(backup: SettingsBackup.Backup)
}

/** The place the sync file is kept. Both calls may throw [IOException] with words for the person. */
interface SyncTarget {
    /** The text of the file, or null when there is no file yet. */
    fun read(): String?

    /** Writes [text] as the whole file, making the file when there is none. */
    fun write(text: String)
}

/** What a pass was told to do whatever the rules say, for the buttons that settle a conflict. */
enum class Force { NONE, SEND, RECEIVE }

/**
 * One pass of settings sync: reads the file, compares it with the settings here and does what [SyncPlan] says. It
 * never overwrites a file that is not a WhatCode settings backup unless it is told to ([Force.SEND]), and it never
 * chooses between two sides that both changed. No Android here (unit tested).
 */
class SyncEngine(private val local: SyncLocal, private val target: SyncTarget, private val settings: SyncSettings) {

    fun run(force: Force = Force.NONE): SyncResult {
        return try {
            pass(force)
        } catch (e: IOException) {
            SyncResult(Outcome.FAILED, e.message?.takeIf { it.isNotEmpty() } ?: "The file could not be reached.")
        } catch (e: Exception) {
            SyncResult(Outcome.FAILED, "Settings sync failed: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    private fun pass(force: Force): SyncResult {
        val mine = local.export()
        val mineBackup = SettingsBackup.parse(mine).backup ?: return SyncResult(Outcome.FAILED, "Your settings could not be read to be saved.")
        val mineDigest = SyncPlan.digest(mineBackup)

        val text = target.read()
        var remote: SettingsBackup.Backup? = null
        var unusable: String? = null
        if (text != null && text.isNotBlank()) {
            val parsed = SettingsBackup.parse(text)
            remote = parsed.backup
            if (remote == null) unusable = parsed.error ?: "It is not a settings backup."
        }

        when (force) {
            Force.SEND -> return send(mine, mineDigest)
            Force.RECEIVE -> {
                return if (remote == null) SyncResult(Outcome.BLOCKED, "There is no settings file to take. ${unusable.orEmpty()}".trim()) else receive(remote)
            }
            Force.NONE -> {}
        }
        if (unusable != null) {
            return SyncResult(Outcome.BLOCKED, "The file is not a WhatCode settings file, so it was left as it is. $unusable")
        }

        val remoteDigest = remote?.let(SyncPlan::digest)
        if (remoteDigest == mineDigest) {
            settings.base = SyncPlan.Base(mineDigest, mineDigest)
            return SyncResult(Outcome.IN_SYNC, "The settings here and in the file are the same.")
        }
        return when (SyncPlan.decide(mineDigest, remoteDigest, settings.base)) {
            SyncPlan.Action.NOTHING -> SyncResult(Outcome.IN_SYNC, "Nothing has changed.")
            SyncPlan.Action.PUSH -> send(mine, mineDigest)
            SyncPlan.Action.PULL -> receive(remote ?: return SyncResult(Outcome.FAILED, "The file could not be read."))
            SyncPlan.Action.CONFLICT -> SyncResult(
                Outcome.CONFLICT,
                "The settings here and in the file are different, and both have changed since they were last the same. Nothing was changed.",
            )
        }
    }

    private fun send(text: String, digest: String): SyncResult {
        target.write(text)
        settings.base = SyncPlan.Base(digest, digest)
        return SyncResult(Outcome.SENT, "Saved your settings to the file.")
    }

    private fun receive(remote: SettingsBackup.Backup): SyncResult {
        // The switch of settings sync stays as it is here, or another device could turn it off through the file.
        val sections = remote.sections.filterKeys { it != SyncSettings.FILE }
        val count = sections.values.sumOf { it.size }
        local.import(SettingsBackup.Backup(sections, count, remote.skipped))
        // What is here now may differ from the file (a section the file does not have is left alone), and that is not a change.
        val after = SettingsBackup.parse(local.export()).backup?.let(SyncPlan::digest) ?: SyncPlan.digest(remote)
        settings.base = SyncPlan.Base(after, SyncPlan.digest(remote))
        val skipped = if (remote.skipped == 0) "" else " ${remote.skipped} entries in it are not settings of this version and were ignored."
        return SyncResult(Outcome.RECEIVED, "Took $count settings from the file.$skipped")
    }
}
