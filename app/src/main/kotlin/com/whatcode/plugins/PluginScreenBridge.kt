package com.whatcode.plugins

import android.app.Activity
import android.app.AlertDialog
import android.widget.FrameLayout
import android.widget.ScrollView
import com.whatcode.ErrorLog
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.EditorSurface
import com.whatcode.plugins.api.PluginApp
import com.whatcode.ui.AppTheme

/** What the running plugins ask of the screen with the editor. Plugin threads call it; it works on the screen's thread. */
class PluginScreenBridge(
    private val activity: Activity,
    private val fileNow: () -> ActiveFile?,
    private val surfaceNow: () -> EditorSurface?,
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

    override fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit) {
        activity.runOnUiThread {
            if (activity.isDestroyed || activity.isFinishing) {
                reply(null)
                return@runOnUiThread
            }
            val palette = AppTheme.palette(activity)
            val pad = (20 * activity.resources.displayMetrics.density).toInt()
            val box = FrameLayout(activity).apply {
                setPadding(pad, pad / 2, pad, 0)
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
}
