package com.whatcode.plugins

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.os.Build
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.ApiError
import com.whatcode.plugins.api.ApiResult
import com.whatcode.plugins.api.ClipboardSurface
import com.whatcode.plugins.api.EditorSurface
import com.whatcode.plugins.api.NavigateSurface
import com.whatcode.plugins.api.PluginApp
import com.whatcode.plugins.api.PluginDialog
import com.whatcode.ui.AppTheme

/** What the running plugins ask of the screen with the editor. Plugin threads call it; it works on the screen's thread. */
class PluginScreenBridge(
    private val activity: Activity,
    private val fileNow: () -> ActiveFile?,
    private val surfaceNow: () -> EditorSurface?,
    private val folderNow: () -> String?,
    private val navigateNow: () -> NavigateSurface? = { null },
) : PluginApp {

    /** The questions on screen, each with how to say that it was never answered. */
    private val open = LinkedHashMap<AlertDialog, () -> Unit>()

    override fun activeFile(reply: (ActiveFile?) -> Unit) {
        activity.runOnUiThread {
            var file: ActiveFile? = null
            if (!activity.isDestroyed) {
                try {
                    file = fileNow()
                } catch (e: Exception) {
                    ErrorLog.log(activity, "Read the file for a plugin", e)
                }
            }
            reply(file)
        }
    }

    override fun editor(work: (EditorSurface?) -> Unit) {
        activity.runOnUiThread { work(if (activity.isDestroyed) null else surfaceNow()) }
    }

    override fun navigate(work: (NavigateSurface?) -> Unit) {
        activity.runOnUiThread { work(if (activity.isDestroyed) null else navigateNow()) }
    }

    override fun projectFolder(reply: (String?) -> Unit) {
        activity.runOnUiThread { reply(if (activity.isDestroyed) null else folderNow()) }
    }

    override fun clipboard(work: (ClipboardSurface?) -> Unit) {
        activity.runOnUiThread { work(if (activity.isDestroyed) null else PluginClipboard(activity)) }
    }

    private var askedForNotifications = false

    /** Asks once for this screen; the plugin's call has already been told that it could not be shown. */
    fun askNotifications() {
        activity.runOnUiThread {
            if (Build.VERSION.SDK_INT >= 33 && !askedForNotifications && !activity.isDestroyed) {
                askedForNotifications = true
                activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            }
        }
    }

    private var toast: Toast? = null

    override fun dialog(plugin: PluginManifest, dialog: PluginDialog, reply: (ApiResult) -> Unit) {
        activity.runOnUiThread {
            if (activity.isDestroyed || activity.isFinishing) {
                reply(gone())
                return@runOnUiThread
            }
            try {
                show(plugin.name, dialog, reply)
            } catch (e: Exception) {
                ErrorLog.log(activity, "Show a question of a plugin", e)
                reply(gone())
            }
        }
    }

    private fun gone() = ApiResult.Err(ApiError.UNAVAILABLE, "There is no screen to show that on.")

    /** The plugin's name heads every one, so that none passes for a question of the app's. */
    private fun show(name: String, wanted: PluginDialog, reply: (ApiResult) -> Unit) {
        if (wanted is PluginDialog.Toast) {
            toast?.cancel()
            toast = Toast.makeText(activity, "$name: ${wanted.text}", Toast.LENGTH_SHORT).also { it.show() }
            reply(ApiResult.Ok())
            return
        }
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val builder = AppTheme.dialogBuilder(activity).setTitle("Plugin: $name")
        var answer: Any? = null
        fun body(text: String, extra: View? = null) {
            val box = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, pad / 2, pad, 0)
                addView(TextView(activity).apply {
                    this.text = text
                    textSize = 15f
                    setTextColor(AppTheme.palette(activity).text)
                })
                extra?.let { addView(it) }
            }
            builder.setView(ScrollView(activity).apply { addView(box) })
        }
        when (wanted) {
            is PluginDialog.Confirm -> {
                answer = false
                body(listOf(wanted.title, wanted.message).filter { it.isNotEmpty() }.joinToString("\n\n"))
                builder.setPositiveButton(wanted.ok) { _, _ -> answer = true }.setNegativeButton("Cancel", null)
            }
            is PluginDialog.Prompt -> {
                val field = EditText(activity).apply {
                    setText(wanted.value)
                    hint = wanted.hint
                    setSingleLine()
                    setTextColor(AppTheme.palette(activity).text)
                    setHintTextColor(AppTheme.palette(activity).muted)
                }
                body(wanted.title, field)
                builder.setPositiveButton("OK") { _, _ -> answer = field.text.toString() }.setNegativeButton("Cancel", null)
            }
            is PluginDialog.Pick -> {
                // A list and a message cannot share a dialog, so the plugin's title goes in under its name.
                builder.setTitle("Plugin: $name\n${wanted.title}")
                builder.setItems(wanted.items.toTypedArray()) { _, i -> answer = wanted.items[i] }
                builder.setNegativeButton("Cancel", null)
            }
            is PluginDialog.Toast -> return
        }
        val dialog = builder.create()
        var done = false
        fun finish(result: ApiResult) {
            if (done) return
            done = true
            reply(result)
        }
        dialog.setOnDismissListener {
            open.remove(dialog)
            finish(ApiResult.Ok(answer))
        }
        open[dialog] = { finish(gone()) }
        dialog.show()
        AppTheme.styleDialog(dialog, activity)
    }

    override fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit) {
        activity.runOnUiThread {
            if (activity.isDestroyed || activity.isFinishing) {
                reply(null)
                return@runOnUiThread
            }
            val palette = AppTheme.palette(activity)
            val pad = (20 * activity.resources.displayMetrics.density).toInt()
            val box = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, pad / 2, pad, 0)
                val together = PluginReview.of(plugin).combined
                if (together != null && permission.name == "net.fetch") {
                    addView(PluginUi.warningBanner(activity, palette, "Files and internet together", listOf(together)))
                }
                addView(PluginUi.permissionCard(activity, palette, ReviewLine(permission), false, null))
            }
            var answer: Boolean? = false
            var done = false
            fun finish(value: Boolean?) {
                if (done) return
                done = true
                reply(value)
            }
            val dialog = AppTheme.dialogBuilder(activity)
                .setTitle("Allow ${plugin.name}?")
                .setView(ScrollView(activity).apply { addView(box) })
                .setPositiveButton("Allow") { _, _ -> answer = true }
                .setNegativeButton("Don't allow") { _, _ -> answer = false }
                .create()
            dialog.setOnDismissListener {
                open.remove(dialog)
                finish(answer)
            }
            open[dialog] = { finish(null) }
            dialog.show()
            AppTheme.styleDialog(dialog, activity)
        }
    }

    /** The screen is going away: what was not answered is left unanswered. */
    fun close() {
        for ((dialog, unanswered) in open.entries.toList()) {
            unanswered()
            dialog.dismiss()
        }
        open.clear()
    }

    private companion object {
        const val REQ_NOTIFICATIONS = 4_410
    }
}
