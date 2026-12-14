package com.whatcode.plugins

import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.ui.SettingsPage

/**
 * The review of a plugin before it is installed or updated: who made it, when it starts, every permission with its
 * warnings, and the choice to switch the slack ones off. Nothing is installed until Install is pressed, and turning
 * the review down throws the unpacked files away. An update shows the whole list again, not only what is new.
 */
class PluginReviewActivity : SettingsPage("Review plugin") {

    private val store by lazy { PluginHub.store(this) }
    private var staged: StagedPlugin? = null
    private var review: PluginReview? = null
    private val slackOff = HashSet<String>()
    private var done = false

    override fun onPrepare() {
        val token = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
        val s = store.staged(token)
        if (s == null) {
            Toast.makeText(this, "This plugin is no longer waiting to be installed.", Toast.LENGTH_LONG).show()
            done = true
            finish()
            return
        }
        staged = s
        review = PluginReview.of(s.manifest, willBuild = false)
    }

    override fun onDestroy() {
        super.onDestroy()
        // Leaving the review any other way than Install turns the plugin down.
        if (isFinishing && !done) staged?.let { store.discard(it.token) }
    }

    override fun render() {
        content.removeAllViews()
        val s = staged ?: return
        val r = review ?: return
        val m = s.manifest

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
        s.replaces?.let {
            content.addView(muted("Replaces version ${it.manifest.version}, which stays on the device. The whole list is shown again, not only what is new.").apply { setPadding(0, dp(8), 0, 0) })
        }

        content.addView(sectionTitle("WHAT IT ASKS FOR"))
        content.addView(muted(r.summary()))
        if (r.strong.isNotEmpty()) {
            content.addView(
                PluginUi.warningBanner(this, palette, "Strong warnings", r.strong.map { it.title + ": " + it.description }),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(8), 0, dp(8)) },
            )
        }

        if (r.required.isNotEmpty()) {
            content.addView(sectionTitle("REQUIRED"))
            content.addView(muted("The plugin cannot run without these.").apply { setPadding(0, 0, 0, dp(8)) })
            r.required.forEach { content.addView(PluginUi.permissionCard(this, palette, it, it.permission.risky, null)) }
        }
        if (r.optional.isNotEmpty()) {
            content.addView(sectionTitle("OPTIONAL"))
            content.addView(muted("Switch one off and the plugin still runs, without what that permission gives it. You can change this later.").apply { setPadding(0, 0, 0, dp(8)) })
            r.optional.forEach { line ->
                val sw = toggle("Allowed", line.name !in slackOff) { on -> if (on) slackOff.remove(line.name) else slackOff.add(line.name) }
                sw.background = null
                sw.setPadding(0, 0, 0, 0)
                content.addView(PluginUi.permissionCard(this, palette, line, line.permission.risky, sw))
            }
        }

        if (r.adds.isNotEmpty()) {
            content.addView(sectionTitle("WHAT IT ADDS"))
            for (line in r.adds) {
                if (line.strong) {
                    content.addView(
                        PluginUi.warningBanner(this, palette, line.title, line.details),
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(4), 0, dp(8)) },
                    )
                } else {
                    content.addView(muted(line.title).apply { setTextColor(colorText) })
                    line.details.forEach { content.addView(muted("• $it")) }
                }
            }
        }

        content.addView(sectionTitle("WHEN IT STARTS"))
        m.whenItStarts().forEach { content.addView(muted("• $it")) }
        if (m.autoUpdate) content.addView(muted("It may update itself. An update that asks for more is held back until you approve it.").apply { setPadding(0, dp(8), 0, 0) })

        val install = button(if (s.isUpdate) "Update" else "Install", true) { install() }
        content.addView(install, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(24), 0, dp(8)) })
        content.addView(button("Cancel") { finish() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
    }

    private fun install() {
        val s = staged ?: return
        val installed = try {
            store.commit(s.token, slackOff)
        } catch (e: Exception) {
            ErrorLog.log(applicationContext, "Install a plugin", e)
            null
        }
        done = true
        if (installed != null) PluginHub.runner(this).sync()
        if (installed == null) {
            Toast.makeText(this, "The plugin could not be installed.", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, "${s.manifest.name} ${s.manifest.version} installed", Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    companion object {
        private const val EXTRA_TOKEN = "token"

        fun intentFor(context: Context, token: String): Intent =
            Intent(context, PluginReviewActivity::class.java).putExtra(EXTRA_TOKEN, token)
    }
}
