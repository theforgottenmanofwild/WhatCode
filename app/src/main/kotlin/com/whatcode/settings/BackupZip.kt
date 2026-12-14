package com.whatcode.settings

import com.whatcode.plugins.PluginManifestFile
import com.whatcode.plugins.data.PluginDataFile
import com.whatcode.plugins.data.PluginSaved
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The file of a settings backup and of settings sync: a zip with `plugins/<id>.json` for what each plugin saved (see
 * [PluginDataFile]) and `settings.json` for the app's settings (see [SettingsBackup]). `settings.json` is written last,
 * so that a file cut short is refused rather than taken as a backup with fewer plugins. A file that is only the JSON
 * text, as older versions wrote it, is still read. No Android here (unit tested).
 */
object BackupZip {

    const val SETTINGS = "settings.json"
    private const val PLUGINS = "plugins/"
    private const val SUFFIX = ".json"

    /** 1 January 2000, so that the same settings make the same file. */
    private const val TIME = 946_684_800_000L

    private const val NOT_A_BACKUP = "This is not a ${SettingsBackup.APP} settings backup."
    private const val DAMAGED = "The file is damaged or not complete."
    private const val TOO_BIG = "The file is too big to be read on this device."

    fun write(settingsJson: String, plugins: Map<String, PluginSaved>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name).apply { time = TIME })
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            for (id in plugins.keys.sorted()) put("$PLUGINS$id$SUFFIX", PluginDataFile.write(plugins.getValue(id)))
            put(SETTINGS, settingsJson)
        }
        return out.toByteArray()
    }

    fun read(bytes: ByteArray, limit: Long = SettingsBackup.readLimit()): SettingsBackup.Parsed =
        read(ByteArrayInputStream(bytes), limit)

    /** Reads a zip or a plain JSON backup from [input], giving up after [limit] unpacked bytes. */
    @Throws(IOException::class)
    fun read(input: InputStream, limit: Long = SettingsBackup.readLimit()): SettingsBackup.Parsed {
        val source = PushbackInputStream(input, 2)
        val first = source.read()
        if (first < 0) return refused(NOT_A_BACKUP)
        val second = source.read()
        if (second >= 0) source.unread(second)
        source.unread(first)
        val budget = Budget(limit)
        return try {
            if (first == 'P'.code && second == 'K'.code) readZip(source, budget)
            else SettingsBackup.parse(String(budget.readAll(source), Charsets.UTF_8), limit)
        } catch (e: TooBig) {
            refused(TOO_BIG)
        }
    }

    private fun readZip(source: InputStream, budget: Budget): SettingsBackup.Parsed {
        var settings: String? = null
        val plugins = LinkedHashMap<String, PluginSaved>()
        var skipped = 0
        try {
            val zip = ZipInputStream(source)
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                // What is not known is still read through, so that it counts against the limit.
                val bytes = budget.readAll(zip)
                if (name == SETTINGS) {
                    settings = String(bytes, Charsets.UTF_8)
                    continue
                }
                val id = name.removePrefix(PLUGINS).removeSuffix(SUFFIX)
                val parsed =
                    if (name == "$PLUGINS$id$SUFFIX" && PluginManifestFile.validId(id)) PluginDataFile.parse(String(bytes, Charsets.UTF_8)) else null
                if (parsed == null) {
                    skipped++
                } else {
                    plugins[id] = parsed.saved
                    skipped += parsed.skipped
                }
            }
        } catch (e: IOException) {
            return refused(DAMAGED)
        } catch (e: IllegalArgumentException) {
            // A name in the zip that is not valid text.
            return refused(DAMAGED)
        }
        val text = settings ?: return refused(DAMAGED)
        val parsed = SettingsBackup.parse(text, budget.limit)
        val backup = parsed.backup ?: return parsed
        return SettingsBackup.Parsed(SettingsBackup.Backup(backup.sections, backup.count, backup.skipped + skipped, plugins), null)
    }

    private fun refused(why: String) = SettingsBackup.Parsed(null, why)

    private class TooBig : RuntimeException()

    /** What may still be read of a file. */
    private class Budget(val limit: Long) {
        private var left = limit

        fun readAll(input: InputStream): ByteArray {
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) return out.toByteArray()
                left -= n
                if (left < 0) throw TooBig()
                out.write(chunk, 0, n)
            }
        }
    }
}
