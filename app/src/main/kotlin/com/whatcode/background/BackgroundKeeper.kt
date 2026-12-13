package com.whatcode.background

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.whatcode.ErrorLog
import com.whatcode.processes.AppProcesses
import com.whatcode.settings.ValueStore
import com.whatcode.terminal.terminalSettings
import java.util.concurrent.Executors

/**
 * Decides when the foreground service runs and keeps the record of what is running. While the editor screen is shown it
 * looks every few seconds at what the app runs; the service then keeps the process alive after the screen is left.
 * Looking is done on a worker thread, as the list may ask the terminal server.
 */
object BackgroundKeeper {

    private const val EVERY_MS = 3000L

    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor { Thread(it, "background-keeper").apply { isDaemon = true } }

    private const val PREFS = "background_state"
    private const val ASKED = "asked_notifications"
    private const val REQ_NOTIFICATIONS = 4102

    @Volatile private var app: Context? = null
    /** The editor screen while it is shown, to ask for the notification permission from. Main thread only. */
    private var screen: Activity? = null
    private var watching = false
    @Volatile private var lastRecorded: Load? = null
    @Volatile private var letGo = false

    /** Set once the check for a stop of the last run has read the record; until then nothing is written over it. */
    @Volatile var recoveryChecked = false
    /** What was seen at the last look; the service shows it at once when it starts. */
    @Volatile var lastLoad: Load = Load()
        private set

    private val tick = object : Runnable {
        override fun run() {
            if (!watching) return
            look()
            main.postDelayed(this, EVERY_MS)
        }
    }

    fun state(context: Context): BackgroundState {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return BackgroundState(object : ValueStore {
            override fun get(key: String): Any? = prefs.all[key]
            override fun put(key: String, value: Any?) {
                val e = prefs.edit()
                when (value) {
                    null -> e.remove(key)
                    is Int -> e.putInt(key, value)
                    else -> e.putString(key, value.toString())
                }
                e.apply()
            }
        })
    }

    /** The editor screen is shown: start looking. Main thread. */
    fun watch(activity: Activity) {
        app = activity.applicationContext
        screen = activity
        letGo = false
        // Without this the list has no terminal sessions or server jobs in it.
        AppProcesses.init(activity)
        if (watching) return
        watching = true
        main.post(tick)
    }

    /** The editor screen is left: stop looking from here; the service, if it runs, goes on looking. Main thread. */
    fun unwatch() {
        watching = false
        screen = null
        main.removeCallbacks(tick)
    }

    /**
     * Looks now rather than at the next turn: a task of the app has just started or ended, possibly on a screen that
     * [watch] does not cover (the Git screen). Any thread. Does nothing before the editor screen was first shown.
     */
    fun poke() {
        if (app != null) look()
    }

    /** The person pressed Stop on the notification: do not start the service again until the screen is shown again. */
    fun letGo() {
        letGo = true
    }

    /** Remembers the command that Run started, for a restart. Any thread. */
    fun noteRun(context: Context, dir: String, command: String) {
        runCatching { state(context).noteRun(RunCommand(dir, command)) }
    }

    /** Counts what is running, on the calling thread: not for the main thread. */
    fun measure(context: Context): Load {
        val load = BackgroundLogic.load(AppProcesses.registry.snapshot())
        lastLoad = load
        // The record of the last run is read first by the "was stopped" check; writing before that would erase it.
        if (recoveryChecked && load != lastRecorded) {
            lastRecorded = load
            runCatching { state(context).record(load, System.currentTimeMillis()) }
        }
        return load
    }

    private fun look() {
        val context = app ?: return
        work.execute {
            try {
                val load = measure(context)
                val wanted = terminalSettings(context).keepAlive && !load.isEmpty && !letGo
                if (wanted) main.post {
                    askForNotifications()
                    start(context)
                }
            } catch (e: Exception) {
                ErrorLog.log(context, "Looking at what runs in the background", e)
            }
        }
    }

    /** Android 13 and later show the notification only when allowed to; asked once, when it is first needed. */
    private fun askForNotifications() {
        val activity = screen ?: return
        if (Build.VERSION.SDK_INT < 33) return
        if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(ASKED, false)) return
        prefs.edit().putBoolean(ASKED, true).apply()
        activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
    }

    private fun start(context: Context) {
        if (BackgroundService.running) return
        try {
            context.startForegroundService(Intent(context, BackgroundService::class.java))
        } catch (e: Exception) {
            // Android refuses to start it while the app is not shown; the next look from the screen tries again.
            ErrorLog.log(context, "Starting the background service", e)
        }
    }
}
