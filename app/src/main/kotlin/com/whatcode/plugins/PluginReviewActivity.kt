package com.whatcode.plugins

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.plugins.web.JobBuild
import com.whatcode.plugins.web.SemVer
import com.whatcode.plugins.web.UpdateRules
import com.whatcode.terminal.TerminalHub
import com.whatcode.ui.AppTheme
import com.whatcode.ui.CappedScrollView
import com.whatcode.ui.SettingsPage
import java.io.IOException

/**
 * The review of a plugin before it is installed or updated: who made it, when it starts, every permission with its
 * warnings, and the choice to switch the slack ones off. Nothing is installed until Install is pressed, and turning
 * the review down throws the unpacked files away. An update shows the whole list again, not only what is new.
 *
 * A plugin that is built from source is reviewed before anything runs, with the exact command. If what the build made
 * then asks for something else than was read, the review is shown once more.
 */
class PluginReviewActivity : SettingsPage("Review plugin") {

    private val store by lazy { PluginHub.store(this) }
    private var staged: StagedPlugin? = null
    private var review: PluginReview? = null
    private val slackOff = HashSet<String>()
    private var done = false

    /** The build that is running, and the end of what it printed. */
    private var building: JobBuild? = null
    private val printed = StringBuilder()
    private var printedView: TextView? = null

    /** Why the last step did not work, and what changed since the person read the list. */
    private var problem: String? = null
    private var notice: String? = null

    override fun onPrepare() {
        val token = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
        val s = store.staged(token)
        if (s == null) {
            Toast.makeText(this, "This plugin is no longer waiting to be installed.", Toast.LENGTH_LONG).show()
            done = true
            finish()
            return
        }
        TerminalHub.init(this)
        show(s)
    }

    private fun show(s: StagedPlugin) {
        staged = s
        review = PluginReview.of(s.manifest, willBuild = s.build)
        // What the person had switched off stays off unless they turn it on here.
        slackOff.clear()
        slackOff.addAll(s.replaces?.state?.slackOff.orEmpty())
    }

    override fun onDestroy() {
        super.onDestroy()
        // Leaving the review any other way than Install turns the plugin down.
        if (isFinishing && !done) {
            building?.cancel()
            staged?.let { store.discard(it.token) }
        }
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
        content.addView(muted(from(s.origin)))
        notice?.let { content.addView(muted(it).apply { setTextColor(PluginUi.danger(palette)) }) }
        if (s.replaces != null && s.replaces.state.origin?.place != s.origin?.place) {
            content.addView(
                PluginUi.warningBanner(
                    this, palette, "From somewhere else",
                    listOf(
                        "The installed version: " + from(s.replaces.state.origin),
                        "This one comes from another place, so it may be by someone else. It would get everything the installed plugin saved.",
                    ),
                ),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(8), 0, dp(8)) },
            )
        }
        if (m.author.isNotEmpty()) content.addView(muted("By ${m.author}"))
        if (m.description.isNotEmpty()) content.addView(TextView(this).apply {
            text = m.description
            setTextColor(colorText)
            textSize = 14f
            setPadding(0, dp(8), 0, 0)
        })
        s.replaces?.let {
            val back = SemVer.newer(it.manifest.version, m.version)
            val words = if (back) "Goes back from version ${it.manifest.version}" else "Replaces version ${it.manifest.version}"
            content.addView(muted("$words, which stays on the device. The whole list is shown again, not only what is new.").apply { setPadding(0, dp(8), 0, 0) })
        }
        if (s.pin) content.addView(muted("The plugin stays on this version until you let it update again on its page."))

        r.buildCommand?.let { command ->
            content.addView(
                PluginUi.warningBanner(
                    this, palette, "Runs this command to build the plugin",
                    listOf(command, "It runs in the terminal environment, which can do whatever you can do there. The plugin is taken from the dist folder it leaves."),
                ),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(12), 0, 0) },
            )
        }

        content.addView(sectionTitle("WHAT IT ASKS FOR"))
        content.addView(muted(r.summary()))
        if (r.strong.isNotEmpty()) {
            content.addView(
                PluginUi.warningBanner(this, palette, "Strong warnings", r.strongItems),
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

        problem?.let { content.addView(muted(it).apply { setPadding(0, dp(16), 0, 0); setTextColor(PluginUi.danger(palette)) }) }
        printedView = null
        if (printed.isNotEmpty() || building != null) {
            content.addView(sectionTitle(if (building != null) "BUILDING…" else "WHAT THE BUILD PRINTED"))
            if (building != null) {
                content.addView(
                    ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                        isIndeterminate = true
                        indeterminateTintList = ColorStateList.valueOf(colorAccent)
                        contentDescription = "Building"
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }
            val text = muted(printed.toString()).apply {
                typeface = android.graphics.Typeface.MONOSPACE
                setTextColor(colorText)
                setTextIsSelectable(true)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            printedView = text
            val box = CappedScrollView(this, dp(260)).apply {
                background = AppTheme.rounded(this@PluginReviewActivity, palette.code, 12f)
                clipToOutline = true
                addView(text)
            }
            content.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            box.post { box.fullScroll(View.FOCUS_DOWN) }
        }
        if (building == null) {
            val label = when {
                s.build -> "Build and install"
                s.isUpdate -> "Update"
                else -> "Install"
            }
            val install = button(label, true) { if (s.build) build() else install() }
            content.addView(install, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(24), 0, dp(8)) })
        }
        content.addView(button("Cancel") { finish() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(8) })
    }

    private fun from(origin: PluginOrigin?): String = when {
        origin?.repo != null -> "From github.com/${origin.repo}" + (origin.ref?.let { " at $it" } ?: "")
        origin?.url != null -> "From ${origin.url}"
        else -> "From a file"
    }

    private fun build() {
        val s = staged ?: return
        val command = review?.buildCommand ?: return
        val source = store.source(s.token) ?: return
        val job = JobBuild(applicationContext)
        building = job
        problem = null
        printed.setLength(0)
        render()
        Thread({
            var zip: ByteArray? = null
            var error: String? = null
            try {
                zip = job.build(source, command) { chunk -> runOnUiThread { print(chunk) } }
            } catch (e: IOException) {
                error = e.message ?: e.javaClass.simpleName
            } catch (e: Exception) {
                ErrorLog.log(applicationContext, "Build a plugin", e)
                error = "The build did not work (${e.javaClass.simpleName})."
            }
            runOnUiThread { built(job, s, zip, error) }
        }, "plugin-build").apply { isDaemon = true }.start()
    }

    private fun print(chunk: String) {
        printed.append(chunk)
        if (printed.length > MAX_PRINTED) printed.delete(0, printed.length - MAX_PRINTED)
        printedView?.let { view ->
            view.text = printed.toString()
            val box = view.parent as? ScrollView
            box?.post { box.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun built(job: JobBuild, source: StagedPlugin, zip: ByteArray?, error: String?) {
        if (job.cancelled || isDestroyed) return
        building = null
        val result = zip?.let { store.stage(it.inputStream(), source.origin, source.pin) }
        val made = result?.staged
        if (made == null) {
            problem = error ?: result?.error ?: "The build left nothing to install."
            render()
            return
        }
        val read = source.manifest
        if (made.manifest.id != read.id) {
            store.discard(made.token)
            problem = "The build made ${made.manifest.id}, but the repository says it is ${read.id}."
            render()
            return
        }
        val asRead = made.manifest.version == read.version && made.manifest.activation == read.activation &&
            !UpdateRules.asksForMore(read, made.manifest) && !UpdateRules.asksForMore(made.manifest, read)
        store.discard(source.token)
        if (asRead) {
            staged = made
            install()
        } else {
            val off = HashSet(slackOff)
            show(made)
            slackOff.addAll(off)
            notice = "What was built does not match the source you read. This is what it asks for; read it again."
            scroll.scrollTo(0, 0)
            render()
        }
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
        private const val MAX_PRINTED = 20_000

        fun intentFor(context: Context, token: String): Intent =
            Intent(context, PluginReviewActivity::class.java).putExtra(EXTRA_TOKEN, token)
    }
}
