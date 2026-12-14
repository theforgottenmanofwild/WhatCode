package com.whatcode.plugins

import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/**
 * One installed plugin: whether it is on, every permission it asked for with the slack ones switchable, when it
 * starts, and removing it. What the person sees here is the same list as at install.
 */
class PluginActivity : SettingsPage("Plugin") {

    private val store by lazy { PluginHub.store(this) }
    private val id get() = intent.getStringExtra(EXTRA_ID).orEmpty()

    override fun onResume() {
        super.onResume()
        if (built) render()
    }

    override fun render() {
        content.removeAllViews()
        val plugin = store.get(id)
        if (plugin == null) {
            content.addView(muted("This plugin is not installed."))
            return
        }
        val m = plugin.manifest
        val review = PluginReview.of(m)

        content.addView(TextView(this).apply {
            text = m.name
            setTextColor(colorText)
            textSize = 22f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        content.addView(muted("Version ${m.version} · ${m.id}"))
        if (m.author.isNotEmpty()) content.addView(muted("By ${m.author}"))
        if (m.description.isNotEmpty()) content.addView(TextView(this).apply {
            text = m.description
            setTextColor(colorText)
            textSize = 14f
            setPadding(0, dp(8), 0, 0)
        })

        content.addView(sectionTitle("STATE"))
        switchRow("On", plugin.state.enabled, "A plugin that is off does not start and cannot use any permission.") { on ->
            store.setEnabled(m.id, on)
            render()
        }

        content.addView(sectionTitle("PERMISSIONS"))
        content.addView(muted(review.summary()))
        if (review.strong.isNotEmpty()) {
            content.addView(
                PluginUi.warningBanner(this, palette, "Strong warnings", review.strong.map { it.title + ": " + it.description }),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(8), 0, dp(8)) },
            )
        }
        if (review.required.isNotEmpty()) {
            content.addView(sectionTitle("REQUIRED"))
            content.addView(muted("The plugin cannot run without these.").apply { setPadding(0, 0, 0, dp(8)) })
            review.required.forEach { content.addView(PluginUi.permissionCard(this, palette, it, waitsForFirstUse(plugin, it), null)) }
        }
        if (review.optional.isNotEmpty()) {
            content.addView(sectionTitle("OPTIONAL"))
            content.addView(muted("Switch one off and the plugin still runs, without what that permission gives it.").apply { setPadding(0, 0, 0, dp(8)) })
            review.optional.forEach { line ->
                val sw = toggle("Allowed", PermissionGate.granted(plugin, line.permission)) { on ->
                    store.setSlack(m.id, line.name, on)
                    render()
                }
                sw.background = null
                sw.setPadding(0, 0, 0, 0)
                content.addView(PluginUi.permissionCard(this, palette, line, waitsForFirstUse(plugin, line), sw))
            }
        }

        content.addView(sectionTitle("WHEN IT STARTS"))
        m.whenItStarts().forEach { content.addView(muted("• $it")) }

        content.addView(sectionTitle("REMOVE"))
        content.addView(muted("Removing a plugin deletes it and everything it saved."))
        content.addView(
            wide("Remove plugin") { confirmRemove(m.name, m.id) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(8), 0, 0) },
        )
    }

    private fun waitsForFirstUse(plugin: InstalledPlugin, line: ReviewLine) =
        line.permission.risky && line.name !in plugin.state.firstUse

    private fun confirmRemove(name: String, id: String) {
        AppTheme.dialogBuilder(this)
            .setTitle("Remove $name?")
            .setMessage("The plugin, its older versions and everything it saved are deleted. This cannot be undone.")
            .setPositiveButton("Remove") { _, _ ->
                store.remove(id)
                Toast.makeText(this, "$name removed", Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton("Cancel", null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    companion object {
        private const val EXTRA_ID = "id"

        fun intentFor(context: Context, id: String): Intent =
            Intent(context, PluginActivity::class.java).putExtra(EXTRA_ID, id)
    }
}
