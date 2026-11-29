package com.whatcode.terminal

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.files.JobProgress
import com.whatcode.files.SharedFiles
import com.whatcode.ui.AppTheme
import com.whatcode.ui.BusyDialog
import com.whatcode.update.UpdateController
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The guided setup: install Termux, allow the permission, pass the checks. Every step asks first, help only shows
 * when a check fails, and nothing is forced. The screen that owns it passes on [onResume] and [onPermissionResult].
 */
class TerminalSetup(private val activity: Activity) {

    private val handler = Handler(Looper.getMainLooper())
    private var then: (() -> Unit)? = null
    private var waitingForInstall = false
    private var downloading = false
    private var installBox: AlertDialog? = null

    private fun alive() = !activity.isFinishing && !activity.isDestroyed
    private fun toast(msg: String) = Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()
    private fun AlertDialog.Builder.themed(): AlertDialog = show().also { AppTheme.styleDialog(it, activity) }

    /** The question asked once the first screen is up. */
    fun askWanted(onYes: () -> Unit) {
        val settings = TerminalHub.settings
        AppTheme.dialogBuilder(activity)
            .setTitle("Do you want a terminal in WhatCode?")
            .setMessage("It uses a built-in Alpine Linux environment right inside WhatCode. You can also switch to Termux in Settings.")
            .setPositiveButton("Yes") { _, _ ->
                settings.ask = com.whatcode.settings.TerminalSettings.Ask.YES
                onYes()
            }
            .setNegativeButton("Not now") { _, _ -> settings.ask = com.whatcode.settings.TerminalSettings.Ask.LATER }
            .setNeutralButton("Never ask again") { _, _ -> settings.ask = com.whatcode.settings.TerminalSettings.Ask.NEVER }
            .setOnCancelListener { settings.ask = com.whatcode.settings.TerminalSettings.Ask.LATER }
            .themed()
    }

    /** Runs whatever is still missing, then [ready]. */
    fun run(ready: () -> Unit) {
        then = ready
        if (TerminalHub.settings.backend == com.whatcode.settings.TerminalSettings.Backend.BUILTIN) {
            runBuiltin()
            return
        }
        val bridge = TerminalHub.bridge
        when {
            !bridge.installed() -> offerDownload()
            !bridge.permissionGranted() -> requestPermission()
            else -> TerminalHub.ensureServer { failed ->
                if (!alive()) return@ensureServer
                if (failed == null) finish() else showHelp(failed)
            }
        }
    }

    private fun runBuiltin() {
        if (BuiltinEnv.isInstalled(activity)) {
            TerminalHub.ensureServer { failed ->
                if (!alive()) return@ensureServer
                if (failed == null) finish() else showHelp(failed)
            }
            return
        }
        if (downloading) return
        downloading = true
        val cancelled = AtomicBoolean(false)
        val progress = JobProgress()
        progress.current = "Preparing built-in Alpine Linux…"
        val box = BusyDialog(activity, handler, "Setting up terminal") { cancelled.set(true) }.withHide()
        box.watch(progress)
        box.start()
        Thread {
            var failure: String? = null
            try {
                BuiltinEnv.install(activity) { msg ->
                    if (!cancelled.get()) progress.current = msg
                }
            } catch (e: Exception) {
                failure = e.message ?: "Failed to set up Alpine Linux"
            }
            handler.post {
                downloading = false
                box.end()
                if (!alive() || cancelled.get()) return@post
                if (failure != null) {
                    showHelp(CheckOutcome.Failed(TermuxProblem.RUN_FAILED, failure))
                } else {
                    TerminalHub.ensureServer { failed ->
                        if (!alive()) return@ensureServer
                        if (failed == null) finish() else showHelp(failed)
                    }
                }
            }
        }.start()
    }

    private fun finish() {
        val ready = then
        then = null
        ready?.invoke()
    }

    fun requestPermission() = activity.requestPermissions(arrayOf(TermuxBridge.PERMISSION), REQUEST)

    fun onPermissionResult(requestCode: Int) {
        if (requestCode != REQUEST) return
        if (TerminalHub.bridge.permissionGranted()) {
            then?.let { run(it) }
        } else {
            showHelp(CheckOutcome.Failed(TermuxProblem.NO_PERMISSION))
        }
    }

    fun onResume() {
        if (waitingForInstall && TerminalHub.bridge.installed()) {
            waitingForInstall = false
            installBox?.dismiss()
            installBox = null
            toast("Termux is installed. Open it once so it can finish setting up.")
            then?.let { run(it) }
        }
    }

    /** What failed, in plain words, with the way to fix it. */
    fun showHelp(failed: CheckOutcome.Failed) {
        if (!alive()) return
        if (TerminalHub.settings.backend == com.whatcode.settings.TerminalSettings.Backend.BUILTIN) {
            val detail = failed.detail.ifBlank { failed.problem.explanation }
            AppTheme.dialogBuilder(activity)
                .setTitle("Built-in terminal")
                .setMessage(detail)
                .setPositiveButton("Retry") { _, _ -> then?.let { run(it) } ?: run {} }
                .setNeutralButton("Switch to Termux") { _, _ ->
                    TerminalHub.switchBackend(com.whatcode.settings.TerminalSettings.Backend.TERMUX) {
                        then?.let { run(it) } ?: run {}
                    }
                }
                .setNegativeButton("Close", null)
                .themed()
            return
        }
        val needsCommand = failed.problem == TermuxProblem.EXTERNAL_APPS_OFF || failed.problem == TermuxProblem.NO_ANSWER
        val message = buildString {
            append(failed.problem.explanation)
            if (failed.detail.isNotBlank() && !needsCommand) append("\n\n").append(failed.detail.take(600))
            if (needsCommand) {
                append("\n\nOpen Termux, paste this command, press Enter, then come back and check again:\n\n")
                append(ServerFiles.SETUP_COMMAND)
            }
            if (failed.problem == TermuxProblem.NO_PERMISSION) {
                append("\n\nAllow \"Run commands in Termux environment\" in this app's permissions.")
            }
        }
        val builder = AppTheme.dialogBuilder(activity)
            .setTitle("Terminal setup")
            .setMessage(message)
            .setPositiveButton("Check again") { _, _ -> then?.let { run(it) } ?: run {} }
            .setNegativeButton("Close", null)
        when {
            needsCommand -> builder.setNeutralButton("Copy command and open Termux") { _, _ ->
                copyCommand()
                openTermux()
            }
            failed.problem == TermuxProblem.NO_PERMISSION -> builder.setNeutralButton("App permissions") { _, _ ->
                activity.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))
                )
            }
            failed.problem == TermuxProblem.NOT_INSTALLED -> builder.setNeutralButton("Download Termux") { _, _ -> offerDownload() }
            else -> builder.setNeutralButton("Open Termux") { _, _ -> openTermux() }
        }
        builder.themed()
    }

    fun copyCommand() {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Termux command", ServerFiles.SETUP_COMMAND))
    }

    fun openTermux() {
        if (!TerminalHub.bridge.openApp()) toast("Termux is not installed")
    }

    // ------------------------------------------------------------------ getting Termux

    fun offerDownload() {
        val ready = apk()
        if (ready.isFile) return offerInstall(ready)
        AppTheme.dialogBuilder(activity)
            .setTitle("Termux is needed")
            .setMessage(
                "Can WhatCode download the latest Termux for your phone from GitHub?\n\n" +
                    "The Play Store build of Termux is outdated and will not work.",
            )
            .setPositiveButton("Yes") { _, _ -> download() }
            .setNegativeButton("No", null)
            .themed()
    }

    private fun apk() = File(activity.cacheDir, "termux/termux.apk")

    private fun download() {
        if (downloading) return
        downloading = true
        val cancelled = AtomicBoolean(false)
        val progress = JobProgress()
        progress.current = "Looking for the latest release"
        val box = BusyDialog(activity, handler, "Downloading Termux") { cancelled.set(true) }.withHide()
        box.watch(progress)
        box.start()
        Thread {
            var failure: String? = null
            val target = apk()
            try {
                val release = open(TermuxRelease.LATEST_URL).let { c ->
                    try {
                        if (c.responseCode != 200) throw IOException("GitHub answered HTTP ${c.responseCode}")
                        TermuxRelease.parse(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
                    } finally {
                        c.disconnect()
                    }
                }
                val asset = TermuxRelease.pick(release, Build.SUPPORTED_ABIS.toList())
                    ?: throw IOException("The release has no APK for this phone")
                progress.current = asset.name
                progress.setTotal(asset.size)
                val c = open(asset.url)
                try {
                    if (c.responseCode != 200) throw IOException("Download failed (HTTP ${c.responseCode})")
                    c.inputStream.use { input ->
                        TermuxRelease.save(input, target, asset.size, asset.sha256, { cancelled.get() }) { progress.add(it) }
                    }
                } finally {
                    c.disconnect()
                }
            } catch (e: Exception) {
                failure = e.message ?: "The download failed"
            }
            handler.post {
                downloading = false
                box.end()
                if (!alive() || cancelled.get()) return@post
                val why = failure
                if (why == null) offerInstall(target) else toast(why)
            }
        }.start()
    }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "WhatCode")
    }

    private fun offerInstall(file: File) {
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        body.addView(TextView(activity).apply {
            text = "The download is ready. Android asks you to confirm the install."
            textSize = 14f
            setTextColor(AppTheme.palette(activity).text)
        })
        val palette = AppTheme.palette(activity)
        val install = Button(activity).apply {
            text = "Install"
            isAllCaps = false
            textSize = 16f
            setTextColor(palette.onAccent)
            AppTheme.button(activity, this, palette, true)
        }
        body.addView(install, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(16) })
        installBox = AppTheme.dialogBuilder(activity).setTitle("Install Termux").setView(body)
            .setNegativeButton("Close", null).themed()
        // The box stays open, so Install can be tapped again after allowing installs.
        install.setOnClickListener {
            if (!activity.packageManager.canRequestPackageInstalls()) {
                UpdateController.promptInstallPermission(
                    activity, "Allow WhatCode to install unknown apps so that it can open the Termux installer.",
                )
                return@setOnClickListener
            }
            waitingForInstall = true
            try {
                activity.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(SharedFiles.uriFor(activity, file), "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
            } catch (_: ActivityNotFoundException) {
                toast("This phone has no installer for the file")
            }
        }
    }

    private companion object {
        const val REQUEST = 7301
    }
}
