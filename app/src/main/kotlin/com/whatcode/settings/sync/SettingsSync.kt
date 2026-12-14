package com.whatcode.settings.sync

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.hosting.savedValues
import com.whatcode.plugins.PluginHub
import com.whatcode.settings.BackupZip
import com.whatcode.settings.SettingsBackup
import com.whatcode.settings.SettingsBackupStore
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs settings sync in the background. Nothing happens while it is off or no place is chosen. A pass runs when the app
 * comes to the front (at most once a minute) and when a screen is left with settings that changed since the last pass;
 * the page of settings sync has buttons for a pass at once and for settling a conflict. One pass runs at a time and none
 * on the screen's thread.
 */
object SettingsSync {

    private const val MIN_GAP_MS = 60_000L

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "settings-sync").apply { isDaemon = true } }
    private val ui = Handler(Looper.getMainLooper())
    private val waiting = AtomicBoolean(false)
    private val wantsLook = AtomicBoolean(false)

    @Volatile private var lastLook = 0L

    /** Called on the screen's thread after a pass ends; the page of settings sync sets it while it is showing. */
    @Volatile var onResult: (() -> Unit)? = null

    fun settings(context: Context) = SyncSettings(savedValues(context, SyncSettings.FILE))

    /** The app came to the front: look at the file, at most once a minute. */
    fun onAppShown(context: Context) = request(context, look = true)

    /** A screen was left: write the changes if there are some, and do not even look at the file if there are none. */
    fun onScreenLeft(context: Context) = request(context, look = false)

    /** A pass now, for the buttons of the page; [force] settles a conflict. [done] gets the result on the screen's thread. */
    fun syncNow(context: Context, force: Force = Force.NONE, done: ((SyncResult) -> Unit)? = null) {
        val app = context.applicationContext
        worker.execute { pass(app, settings(app), force, onlyIfChanged = false, done = done) }
    }

    private fun request(context: Context, look: Boolean) {
        val app = context.applicationContext
        val s = settings(app)
        if (!s.enabled || s.place == null) return
        // A conflict or an unusable file stays so until the person acts, so leaving a screen is not a reason to look again.
        if (!look && (s.lastOutcome == Outcome.CONFLICT || s.lastOutcome == Outcome.BLOCKED)) return
        if (look) {
            val now = SystemClock.elapsedRealtime()
            if (lastLook != 0L && now - lastLook < MIN_GAP_MS) return
            lastLook = now
            // A pass that is already waiting to save changes then looks at the file as well.
            wantsLook.set(true)
        }
        if (!waiting.compareAndSet(false, true)) return
        worker.execute {
            waiting.set(false)
            pass(app, s, Force.NONE, onlyIfChanged = !wantsLook.getAndSet(false), done = null)
        }
    }

    private fun pass(app: Context, s: SyncSettings, force: Force, onlyIfChanged: Boolean, done: ((SyncResult) -> Unit)?) {
        val place = s.place
        val result = if (place == null) {
            SyncResult(Outcome.FAILED, "Choose a folder or a file first.")
        } else {
            val local = object : SyncLocal {
                override fun export() = SettingsBackupStore.export(app, version(app))
                override fun import(backup: SettingsBackup.Backup) = SettingsBackupStore.import(app, backup, fromSync = true)
                override fun ownPlugins() = PluginHub.store(app).list()
                    .filter { it.manifest.runsPrograms }
                    .map { it.manifest.id }
                    .toSet()
            }
            if (onlyIfChanged) {
                val mine = BackupZip.read(local.export()).backup?.let { SyncPlan.digest(it, local.ownPlugins()) }
                if (mine != null && mine == s.base?.local) return
            }
            SyncEngine(local, SafTarget(app, place), s).run(force)
        }
        val news = s.lastOutcome != result.outcome || s.lastWords != result.words
        s.saveResult(result.outcome, result.words, System.currentTimeMillis())
        result.error?.let { ErrorLog.log(app, "Settings sync", it) }
        ui.post {
            tell(app, result, news)
            done?.invoke(result)
            onResult?.invoke()
        }
    }

    /** A short message for what the person did not ask for and should know: new settings, a conflict, or a failure. */
    private fun tell(app: Context, result: SyncResult, news: Boolean) {
        val words = when (result.outcome) {
            Outcome.RECEIVED -> "Settings updated from the sync file. Some changes show after the app restarts."
            Outcome.CONFLICT -> "Settings sync: this device and the file both changed. Open Settings > Settings sync."
            Outcome.BLOCKED, Outcome.FAILED -> "Settings sync: ${result.words}"
            Outcome.SENT, Outcome.IN_SYNC -> return
        }
        // A conflict or a failure that stays the same is said once, not at every start.
        if (result.outcome != Outcome.RECEIVED && !news) return
        Toast.makeText(app, words, Toast.LENGTH_LONG).show()
    }

    private fun version(app: Context): String = try {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "unknown"
    } catch (_: Exception) {
        "unknown"
    }
}
