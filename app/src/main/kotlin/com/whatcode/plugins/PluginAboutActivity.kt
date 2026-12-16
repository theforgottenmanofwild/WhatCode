package com.whatcode.plugins

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.editor.PreviewLogic
import com.whatcode.plugins.web.AboutPage
import com.whatcode.plugins.web.HttpsWeb
import com.whatcode.plugins.web.PluginAbout
import com.whatcode.plugins.web.PluginLinks
import com.whatcode.plugins.web.RepoClient
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import java.io.IOException

/** The readme, changelog or contributors of one plugin. JavaScript is off, and links open outside the app. */
class PluginAboutActivity : Activity() {

    private lateinit var palette: AppTheme.Palette
    private lateinit var web: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        AppTheme.applyActivityTheme(this)
        super.onCreate(savedInstanceState)
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)

        val page = AboutPage.values().firstOrNull { it.name == intent.getStringExtra(EXTRA_PAGE) } ?: AboutPage.README
        val name = intent.getStringExtra(EXTRA_NAME).orEmpty()

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(4), dp(4), dp(12), dp(4))
        }
        bar.addView(Icons.button(this, Icon.PREVIOUS, "Back", palette.text) { finish() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        bar.addView(
            TextView(this).apply {
                text = "${page.title} · $name"
                setTextColor(palette.text)
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
            },
        )
        web = WebView(this).apply {
            setBackgroundColor(palette.editor)
            settings.javaScriptEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url
                    if (url.scheme == "https" || url.scheme == "http") {
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, url)) }
                    }
                    return true
                }
            }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        AppTheme.fitSystemBars(root)
        setContentView(root)

        val repo = intent.getStringExtra(EXTRA_REPO)?.let(PluginLinks::repo)
        val ref = intent.getStringExtra(EXTRA_REF)
        val dir = intent.getStringExtra(EXTRA_ID)?.let { PluginHub.store(this).get(it)?.dir }
        show("Loading…")
        Thread({
            val text = try {
                PluginAbout(RepoClient(HttpsWeb)).markdown(page, repo, ref, dir)
            } catch (e: IOException) {
                e.message ?: "It could not be read."
            }
            runOnUiThread { if (!isDestroyed) show(text) }
        }, "plugin-about").apply { isDaemon = true }.start()
    }

    private fun show(markdown: String) {
        fun hex(color: Int) = String.format("#%06X", color and 0xFFFFFF)
        val html = PreviewLogic.markdownToHtml(
            markdown = markdown,
            bgHex = hex(palette.editor),
            fgHex = hex(palette.text),
            mutedHex = hex(palette.muted),
            accentHex = hex(palette.accent),
            codeBgHex = hex(palette.surface),
        )
        web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_PAGE = "page"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_REPO = "repo"
        private const val EXTRA_REF = "ref"
        private const val EXTRA_ID = "id"

        fun intentFor(context: Context, page: AboutPage, name: String, repo: String?, ref: String?, id: String? = null): Intent =
            Intent(context, PluginAboutActivity::class.java)
                .putExtra(EXTRA_PAGE, page.name)
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_REPO, repo)
                .putExtra(EXTRA_REF, ref)
                .putExtra(EXTRA_ID, id)
    }
}
