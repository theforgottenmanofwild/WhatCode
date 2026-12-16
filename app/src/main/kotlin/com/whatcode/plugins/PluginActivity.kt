package com.whatcode.plugins

import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.plugins.data.PluginData
import com.whatcode.plugins.dev.PluginDevHost
import com.whatcode.plugins.runtime.LimitChoices
import com.whatcode.plugins.runtime.PluginHost
import com.whatcode.plugins.runtime.PluginLimits
import com.whatcode.plugins.web.AboutPage
import com.whatcode.plugins.web.PluginLinks
import com.whatcode.plugins.web.PluginUpdates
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

        content.addView(sectionTitle("ABOUT"))
        val origin = plugin.state.origin
        val repo = origin?.repo?.let(PluginLinks::repo)
        for (page in AboutPage.values()) {
            if (page == AboutPage.CONTRIBUTORS && repo == null) continue
            action(page.title) { startActivity(PluginAboutActivity.intentFor(this, page, m.name, repo?.slug, origin?.ref, m.id)) }
        }

        content.addView(sectionTitle("STATE"))
        switchRow("On", plugin.state.enabled, "A plugin that is off does not start and cannot use any permission.") { on ->
            store.setEnabled(m.id, on)
            PluginHub.runner(this).sync()
            render()
        }

        updates(plugin)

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
                    PluginHub.runner(this).sync()
                    render()
                }
                sw.background = null
                sw.setPadding(0, 0, 0, 0)
                content.addView(PluginUi.permissionCard(this, palette, line, waitsForFirstUse(plugin, line), sw))
            }
        }

        PluginContributions.reload(this)
        val waiting = PluginContributions.current.pending.filter { it.plugin == m.id }
        if (waiting.isNotEmpty()) {
            content.addView(sectionTitle("WAITING FOR YOU"))
            content.addView(muted("What it adds here does not work until you allow it."))
            waiting.forEach { w ->
                content.addView(
                    wide("Allow: ${w.what}") {
                        store.approveFirstUse(m.id, w.permission.name)
                        PluginHub.runner(this).sync()
                        render()
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
                )
            }
        }

        content.addView(sectionTitle("SETTINGS AND DATA"))
        if (m.settings.isNotEmpty()) {
            content.addView(
                wide("Settings of this plugin") { startActivity(PluginSettingsActivity.intentFor(this, m.id)) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
            )
        }
        val data = store.data(m.id)
        content.addView(muted("Saved data: ${data.keyCount()} keys, ${(data.usedBytes() + 1023) / 1024} of ${PluginData.MAX_BYTES / 1024} KB."))

        content.addView(sectionTitle("WHEN IT STARTS"))
        m.whenItStarts().forEach { content.addView(muted("• $it")) }

        running(m.id)
        limits(plugin)

        content.addView(sectionTitle("REMOVE"))
        content.addView(muted("Removing a plugin deletes it and everything it saved."))
        content.addView(
            wide("Remove plugin") { confirmRemove(m.name, m.id) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(8), 0, 0) },
        )
    }

    /** Where it came from, a newer version that waits, staying on a version, and going back. */
    private fun updates(plugin: InstalledPlugin) {
        val id = plugin.manifest.id
        val state = plugin.state
        val origin = state.origin
        val repo = origin?.repo?.let(PluginLinks::repo)
        content.addView(sectionTitle("VERSIONS"))
        content.addView(
            muted(
                when {
                    repo != null -> "From github.com/${repo.slug}" + (origin.ref?.let { " at $it" } ?: "")
                    origin?.url != null -> "From ${origin.url}"
                    origin?.dev != null -> "Developer mode: read from the folder ${origin.dev}. It is read again each time you save a file in it."
                    else -> "Installed from a file. It is updated by installing a newer file."
                },
            ),
        )

        val pending = store.pending(id)
        if (pending != null) {
            content.addView(muted("Version ${pending.version} asks for more than the one that runs. It waits for you.").apply { setTextColor(colorText) })
            action("Review version ${pending.version}") {
                store.openPending(id)?.let { startActivity(PluginReviewActivity.intentFor(this, it)) }
            }
            action("Skip version ${pending.version}") { store.skip(id, pending.version); render() }
        }
        if (origin?.dev != null) {
            action("Read the folder again now") {
                PluginDevHost.reloadNow(this, PluginHub.runner(this), id) { if (!isDestroyed) render() }
            }
            action("Stop reading the folder") {
                store.detach(id)
                render()
            }
            content.addView(muted("Stopping keeps what is installed. A newer version has to be installed again, as from a file."))
        }
        val available = state.available
        if (repo != null && available != null) {
            content.addView(muted("Version $available is available.").apply { setTextColor(colorText) })
            action("Get $available") { startActivity(PluginAddActivity.intentFor(this, repo.url)) }
            action("Skip $available") { store.skip(id, available); render() }
        }

        if (repo != null) {
            switchRow("Stay on this version", state.pinned, "No newer version is looked for while this is on.") { on ->
                store.setPinned(id, on)
                render()
            }
            action("All versions") { startActivity(PluginAddActivity.intentFor(this, repo.url)) }
            if (!state.pinned) {
                content.addView(
                    muted(
                        if (plugin.manifest.autoUpdate) "A newer version is looked for once a day. One that asks for nothing more installs by itself; a plugin built from source never does."
                        else "Its developer turned automatic updates off. You are told when there is a newer version.",
                    ),
                )
                action("Check for updates now") { PluginUpdates.check(this, asked = true) { if (!isDestroyed) render() } }
            }
        }

        for (version in store.kept(id).take(5)) {
            action("Go back to $version") {
                val result = store.stageKept(id, version)
                val token = result.staged?.token
                if (token != null) startActivity(PluginReviewActivity.intentFor(this, token))
                else Toast.makeText(this, result.error, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun action(label: String, onClick: () -> Unit) {
        content.addView(
            wide(label, onClick),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
        )
    }

    /** Whether it runs, why it was stopped, and the way to its log. */
    private fun running(id: String) {
        val runner = PluginHub.runner(this)
        content.addView(sectionTitle("NOW"))
        val status = runner.status(id)
        content.addView(
            muted(
                when (status) {
                    PluginHost.Status.RUNNING -> "Running."
                    PluginHost.Status.STARTING -> "Starting."
                    PluginHost.Status.STOPPED -> runner.stopReason(id) ?: "Stopped."
                    null -> "Not started. It starts when one of the things above happens."
                },
            ),
        )
        if (status == PluginHost.Status.STOPPED) {
            content.addView(
                wide("Start again") { runner.restart(id); render() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
            )
        }
        content.addView(
            wide("Log and errors (${PluginHub.logs.count(id)})") { startActivity(PluginLogActivity.intentFor(this, id)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
        )
    }

    private fun limits(plugin: InstalledPlugin) {
        val id = plugin.manifest.id
        val choices = plugin.state.limits
        val now = choices.resolve()
        fun save(next: LimitChoices) {
            store.setLimits(id, next)
            // A new limit starts the plugin afresh.
            PluginHub.runner(this).sync()
        }
        content.addView(sectionTitle("LIMITS"))
        content.addView(muted("A plugin that goes over a limit is stopped, and its log says why."))
        numberRow(
            "Time for one step", now.timeMs, PluginLimits.TIME_PRESETS,
            PluginLimits.TIME_RANGE.first, PluginLimits.TIME_RANGE.last, { "$it ms" },
        ) { save(choices.copy(timeMs = it)) }
        numberRow(
            "Memory", now.memoryMb, PluginLimits.MEMORY_PRESETS,
            PluginLimits.MEMORY_RANGE.first, PluginLimits.MEMORY_RANGE.last, { "$it MB" },
        ) { save(choices.copy(memoryMb = it)) }
        numberRow(
            "Calls in a second", now.callsPerSecond, PluginLimits.CALLS_PRESETS,
            PluginLimits.CALLS_RANGE.first, PluginLimits.CALLS_RANGE.last,
        ) { save(choices.copy(callsPerSecond = it)) }
        if (!choices.isDefault) {
            content.addView(
                wide("Return to the default limits") { save(LimitChoices()); render() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
            )
        }
    }

    private fun waitsForFirstUse(plugin: InstalledPlugin, line: ReviewLine) =
        line.permission.risky && line.name !in plugin.state.firstUse

    private fun confirmRemove(name: String, id: String) {
        AppTheme.dialogBuilder(this)
            .setTitle("Remove $name?")
            .setMessage("The plugin, its older versions and everything it saved are deleted. This cannot be undone.")
            .setPositiveButton("Remove") { _, _ ->
                store.remove(id)
                PluginHub.runner(this).sync()
                PluginHub.logs.clear(id)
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
