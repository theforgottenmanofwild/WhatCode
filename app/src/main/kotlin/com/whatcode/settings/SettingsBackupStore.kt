package com.whatcode.settings

import android.content.Context
import com.whatcode.hosting.savedValues
import com.whatcode.plugins.PluginHub
import com.whatcode.plugins.api.AppSettingsStore
import com.whatcode.remote.KeystoreLock
import com.whatcode.remote.RemoteStore

/**
 * Connects [SettingsBackup] to the settings saved on the device: [export] makes the file of a backup, [exportText] only
 * the JSON text of the app's settings (for the clipboard), and [import] replaces what is saved with what a backup holds.
 */
object SettingsBackupStore {

    /** The zip of the settings and of what plugins saved, written by the app version [version]. */
    fun export(context: Context, version: String): ByteArray =
        BackupZip.write(exportText(context, version), PluginHub.store(context).saved())

    /** The JSON text of every saved setting that a backup holds, written by the app version [version]. */
    fun exportText(context: Context, version: String): String {
        val saved = LinkedHashMap<String, Map<String, Any?>>()
        for (section in SettingsBackup.SECTIONS) {
            val prefs = context.getSharedPreferences(section.file, Context.MODE_PRIVATE)
            saved[section.file] = prefs.all.filterKeys { section.kindOf(it) != null }
        }
        return SettingsBackup.toJson(version, saved)
    }

    /**
     * Puts the settings of [backup] in place of the saved ones. For each section the backup has, the settings of that
     * section are cleared first, so a setting the backup does not mention goes back to its default; sections it does
     * not have are left as they are. So are the plugins it does not have; see [com.whatcode.plugins.PluginStore.restore].
     * A connection that comes back with another address loses its saved password. The screens read the new settings the
     * next time they are shown.
     */
    fun import(context: Context, backup: SettingsBackup.Backup, fromSync: Boolean = false) {
        val remote = RemoteStore(savedValues(context, RemoteStore.FILE), savedValues(context, RemoteStore.PRIVATE_FILE), KeystoreLock())
        val connections = remote.connections()
        for ((file, values) in backup.sections) {
            val section = SettingsBackup.section(file) ?: continue
            val prefs = context.getSharedPreferences(file, Context.MODE_PRIVATE)
            val edit = prefs.edit()
            for (key in prefs.all.keys) if (section.kindOf(key) != null) edit.remove(key)
            for ((key, value) in values) {
                when (value) {
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is String -> edit.putString(key, value)
                }
            }
            edit.commit()
        }
        if (RemoteStore.FILE in backup.sections) remote.forgetMoved(connections)
        PluginHub.store(context).restore(backup.plugins, fromSync)
        PluginHub.dataRestored(backup.plugins.keys)
    }
}

/**
 * The saved settings as plugins with the permission reach them; [changed] is told after a write. A connection that a
 * plugin moves to another address loses its saved password, as after an import.
 */
class SavedAppSettings(private val context: Context, private val changed: () -> Unit) : AppSettingsStore {

    override fun read(file: String): Map<String, Any?> = context.getSharedPreferences(file, Context.MODE_PRIVATE).all

    @Synchronized
    override fun write(file: String, key: String, value: Any?) {
        val remote =
            if (file != RemoteStore.FILE) null
            else RemoteStore(savedValues(context, RemoteStore.FILE), savedValues(context, RemoteStore.PRIVATE_FILE), KeystoreLock())
        val connections = remote?.connections()
        val edit = context.getSharedPreferences(file, Context.MODE_PRIVATE).edit()
        when (value) {
            null -> edit.remove(key)
            is Boolean -> edit.putBoolean(key, value)
            is Int -> edit.putInt(key, value)
            is String -> edit.putString(key, value)
        }
        edit.commit()
        if (connections != null) remote.forgetMoved(connections)
        changed()
    }
}
