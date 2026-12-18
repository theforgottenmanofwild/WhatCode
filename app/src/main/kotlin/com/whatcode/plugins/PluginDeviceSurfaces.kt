package com.whatcode.plugins

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.whatcode.MainActivity
import com.whatcode.git.GitHub
import com.whatcode.git.GitResult
import com.whatcode.git.GitRunOptions
import com.whatcode.plugins.api.ClipboardSurface
import com.whatcode.plugins.api.GitCalls
import com.whatcode.plugins.api.GitRun
import com.whatcode.plugins.api.GitSurface
import com.whatcode.plugins.api.NotifySurface

/** The phone's clipboard, as plain text only. Used on the screen's thread. */
class PluginClipboard(private val activity: Activity) : ClipboardSurface {
    private val manager get() = activity.getSystemService(ClipboardManager::class.java)

    override val canRead: Boolean get() = activity.hasWindowFocus()

    override fun read(): String? = manager.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()

    override fun write(text: String): Boolean = try {
        manager.setPrimaryClip(ClipData.newPlainText("WhatCode plugin", text))
        true
    } catch (e: RuntimeException) {
        false
    }
}

/** Git as the app's own screens run it, with no login handed over. */
object PluginGit : GitSurface {
    override fun run(cwd: String, args: List<String>, stdin: String, done: (GitRun) -> Unit) {
        GitHub.client.run(cwd, args, GitRunOptions(stdin = stdin, maxBytes = if (args.first() == "diff") GitCalls.MAX_DIFF + 1 else 0)) { r ->
            done(
                when (r) {
                    is GitResult.Ok -> GitRun(r.value.exit, r.value.out, r.value.err)
                    is GitResult.Failed -> GitRun(-1, "", "", r.failure.words())
                },
            )
        }
    }
}

/** The notifications of plugins. [ask] asks the person to let the app show notifications. */
class PluginNotify(private val context: Context, private val ask: () -> Unit) : NotifySurface {
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    private fun tag(plugin: String, key: String) = "$plugin $key"

    override fun post(plugin: String, pluginName: String, key: String, title: String, text: String): String? {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ask()
            return "WhatCode is not allowed to show notifications."
        }
        if (!manager.areNotificationsEnabled()) return "Notifications are switched off for WhatCode."
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Plugins", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_more)
            .setContentTitle("$pluginName: $title")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(tag(plugin, key), ID, notification)
        return null
    }

    override fun cancel(plugin: String, key: String) = manager.cancel(tag(plugin, key), ID)

    private companion object {
        const val CHANNEL = "plugins"
        const val ID = 42
    }
}
