package com.whatcode.background

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.whatcode.ErrorLog
import com.whatcode.MainActivity
import com.whatcode.terminal.terminalSettings
import java.util.concurrent.Executors

/**
 * Keeps the app's process alive while terminal sessions, preview servers or long jobs run, with a notification that
 * says what is being kept. It ends itself a few seconds after the last of them has ended. It starts nothing and holds
 * nothing of its own: [BackgroundKeeper] decides when it runs.
 */
class BackgroundService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor { Thread(it, "background-service").apply { isDaemon = true } }
    private var shownText = ""
    private var emptyLooks = 0

    private val poll = object : Runnable {
        override fun run() {
            work.execute {
                val load = try {
                    BackgroundKeeper.measure(applicationContext)
                } catch (e: Exception) {
                    ErrorLog.log(applicationContext, "Looking at what runs in the background", e)
                    BackgroundKeeper.lastLoad
                }
                main.post { updated(load) }
            }
            main.postDelayed(this, POLL_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            BackgroundKeeper.letGo()
            end()
            return START_NOT_STICKY
        }
        if (!running) {
            running = true
            emptyLooks = 0
            shownText = BackgroundLogic.summary(BackgroundKeeper.lastLoad)
            val n = notification(shownText)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, n)
            }
            main.postDelayed(poll, POLL_MS)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        work.shutdown()
        super.onDestroy()
    }

    private fun updated(load: Load) {
        if (!running) return
        if (!terminalSettings(this).keepAlive) {
            end()
            return
        }
        if (load.isEmpty) {
            // One empty look can be a session between two states; end after two in a row.
            if (++emptyLooks >= 2) end()
            return
        }
        emptyLooks = 0
        val text = BackgroundLogic.summary(load)
        if (text != shownText) {
            shownText = text
            runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text)) }
        }
    }

    private fun end() {
        running = false
        main.removeCallbacks(poll)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(text: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Running in the background", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while terminal sessions, servers or jobs are kept running after you leave the app."
                setShowBadge(false)
            }
        )
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, BackgroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("WhatCode is running")
            .setContentText("Keeping $text")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(null, "Stop keeping alive", stop).build())
            .build()
    }

    companion object {
        private const val CHANNEL = "background"
        private const val NOTIFICATION_ID = 41
        private const val POLL_MS = 5000L
        const val ACTION_STOP = "com.whatcode.background.STOP"

        /** True while the service is up. */
        @Volatile var running = false
            private set
    }
}
