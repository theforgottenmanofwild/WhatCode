package com.whatcode.plugins

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.ErrorLog
import com.whatcode.plugins.web.HttpsWeb
import com.whatcode.plugins.web.PluginFetch
import com.whatcode.plugins.web.PluginLink
import com.whatcode.plugins.web.PluginLinks
import com.whatcode.plugins.web.RepoClient
import com.whatcode.plugins.web.RepoVersion
import com.whatcode.plugins.web.RepoVersions
import com.whatcode.ui.SettingsPage
import java.io.IOException

/**
 * Getting a plugin from a GitHub repository (its versions are listed) or from the address of a zip. Choosing one
 * only downloads it and opens the review; this screen installs nothing.
 */
class PluginAddActivity : SettingsPage("Add plugin") {

    private val store by lazy { PluginHub.store(this) }
    private val client = RepoClient(HttpsWeb)
    private var link: PluginLink? = null
    private var versions: List<RepoVersion>? = null
    private var problem: String? = null
    private var busy: String? = null

    override fun onPrepare() {
        link = PluginLinks.typed(intent.getStringExtra(EXTRA_LINK).orEmpty())
        val repo = (link as? PluginLink.Repo)?.repo ?: return
        val review = intent.getBooleanExtra(EXTRA_REVIEW, false)
        val wanted = intent.getStringExtra(EXTRA_VERSION)
        work("Looking for versions…", then = { if (wanted != null) reviewVersion(wanted) else if (review) reviewNewest() }) { versions = client.versions(repo) }
    }

    override fun onResume() {
        super.onResume()
        if (built) render()
    }

    override fun render() {
        content.removeAllViews()
        val link = link
        if (link == null) {
            content.addView(muted("This is not the address of a plugin. Give a GitHub repository, or an https address that ends in .zip."))
            return
        }
        content.addView(TextView(this).apply {
            text = when (link) {
                is PluginLink.Repo -> link.repo.slug
                is PluginLink.Zip -> link.url
            }
            setTextColor(colorText)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
        })
        content.addView(muted("Nothing is installed until you have read what the plugin asks for and pressed Install."))
        busy?.let { content.addView(muted(it)) }
        problem?.let { content.addView(muted(it).apply { setPadding(0, dp(12), 0, 0); setTextIsSelectable(true) }) }

        when (link) {
            is PluginLink.Zip -> row("Download and review") { fetchZip(link.url) }
            is PluginLink.Repo -> {
                val found = versions
                if (found == null) {
                    if (busy == null) row("Try again") { onPrepare(); render() }
                    return
                }
                content.addView(sectionTitle("VERSIONS"))
                if (found.isEmpty()) {
                    content.addView(muted("The repository has no releases or tags."))
                    row("The default branch") { fetch(link, null, pin = false) }
                    return
                }
                val latest = RepoVersions.latest(found)
                val installed = store.list().filter { it.state.origin?.place == link.repo.slug.lowercase() }.mapNotNull { it.state.origin?.ref }.toSet()
                for (v in found) {
                    val marks = listOfNotNull(
                        "newest".takeIf { v == latest },
                        "pre-release".takeIf { v.prerelease },
                        "tag".takeIf { !v.isRelease },
                        "installed".takeIf { v.tag in installed },
                    )
                    row((listOf(v.tag) + marks).joinToString("  ·  ")) { fetch(link, v, pin = v != latest) }
                }
                content.addView(muted("Choosing an older version keeps the plugin there until you say otherwise on its page."))
            }
        }
    }

    /** Opens the review of the newest version, or of the default branch when there are no versions. */
    private fun reviewNewest() {
        val repo = link as? PluginLink.Repo ?: return
        val found = versions ?: return
        if (found.isEmpty()) fetch(repo, null, pin = false)
        else RepoVersions.latest(found)?.let { fetch(repo, it, pin = false) }
    }

    /** Opens the review of the version tagged [tag], which a plugin list chose; the list of versions stays when it has gone. */
    private fun reviewVersion(tag: String) {
        val repo = link as? PluginLink.Repo ?: return
        val found = versions ?: return
        val chosen = found.firstOrNull { it.tag == tag }
        if (chosen == null) problem = "$tag is no longer one of the versions of ${repo.repo.slug}. Choose another."
        else fetch(repo, chosen, pin = chosen != RepoVersions.latest(found))
    }

    private fun row(label: String, onClick: () -> Unit) {
        content.addView(
            wide(label) { if (busy == null) onClick() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
        )
    }

    private fun fetch(link: PluginLink.Repo, version: RepoVersion?, pin: Boolean) = review {
        PluginFetch.stage(client, store, link.repo, version, pin)
    }

    private fun fetchZip(url: String) = review {
        store.stage(client.download(url, PluginFetch.MAX_ZIP).inputStream(), PluginOrigin(url = url))
    }

    private fun review(get: () -> StageResult) {
        var result: StageResult? = null
        work("Downloading…", then = {
            val token = result?.staged?.token
            if (token != null) startActivity(PluginReviewActivity.intentFor(this, token)) else problem = result?.error
        }) { result = get() }
        render()
    }

    /** Runs [block] away from the screen's thread, one at a time, and shows what went wrong. */
    private fun work(saying: String, then: () -> Unit = {}, block: () -> Unit) {
        busy = saying
        problem = null
        Thread({
            var error: String? = null
            try {
                block()
            } catch (e: IOException) {
                error = e.message ?: e.javaClass.simpleName
            } catch (e: Exception) {
                ErrorLog.log(applicationContext, "Get a plugin", e)
                error = "That did not work (${e.javaClass.simpleName})."
            }
            runOnUiThread {
                busy = null
                if (isDestroyed) return@runOnUiThread
                problem = error
                if (error == null) then()
                if (built) render()
            }
        }, "plugin-fetch").apply { isDaemon = true }.start()
    }

    companion object {
        private const val EXTRA_LINK = "link"

        private const val EXTRA_REVIEW = "review"

        private const val EXTRA_VERSION = "version"

        /**
         * [link] is what [PluginLinks.typed] reads. With [review], the newest version of a repository is opened for
         * review; with [version], the one tagged so.
         */
        fun intentFor(context: Context, link: String, review: Boolean = false, version: String? = null): Intent =
            Intent(context, PluginAddActivity::class.java).putExtra(EXTRA_LINK, link).putExtra(EXTRA_REVIEW, review).putExtra(EXTRA_VERSION, version)
    }
}
