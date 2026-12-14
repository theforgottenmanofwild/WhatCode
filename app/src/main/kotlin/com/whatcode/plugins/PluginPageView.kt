package com.whatcode.plugins

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.whatcode.plugins.runtime.LogKind
import com.whatcode.plugins.runtime.LogLevel
import com.whatcode.plugins.ui.WebPagePolicy
import java.io.ByteArrayInputStream
import java.io.File

/**
 * The web view for a page of a plugin, set up by the rules of [WebPagePolicy]: only the plugin's own files load, every
 * other address is refused, and the page's one way out is a message to its plugin.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class PluginPageView(
    context: Context,
    private val plugin: String,
    private val dir: File,
    path: String,
    private val onMessage: (Any?) -> Unit,
    private val onGone: () -> Unit,
) : WebView(context) {

    private inner class Bridge {
        @JavascriptInterface
        fun post(text: String) {
            val message = WebPagePolicy.fromPage(text) ?: return
            this@PluginPageView.post { onMessage(message.value) }
        }
    }

    init {
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.domStorageEnabled = false
        settings.setGeolocationEnabled(false)
        addJavascriptInterface(Bridge(), WebPagePolicy.BRIDGE)
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                serve(request.url.toString())

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                !WebPagePolicy.allows(request.url.toString(), plugin)

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                log(LogLevel.ERROR, "The page stopped working and was closed.")
                onGone()
                return true
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                val level = if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) LogLevel.ERROR else LogLevel.INFO
                log(level, "Page: ${message.message()}")
                return true
            }

            // A page cannot put up dialogs that look like the app's, or ask for the camera and the like.
            override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean = refuse(result)
            override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean = refuse(result)
            override fun onJsBeforeUnload(view: WebView, url: String, message: String, result: JsResult): Boolean = refuse(result)
            override fun onJsPrompt(view: WebView, url: String, message: String, value: String?, result: JsPromptResult): Boolean = refuse(result)
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()

            private fun refuse(result: JsResult): Boolean {
                result.cancel()
                return true
            }
        }
        loadUrl(WebPagePolicy.urlFor(plugin, path))
    }

    private fun log(level: LogLevel, text: String) = PluginHub.logs.add(plugin, LogKind.CONSOLE, level, text)

    fun deliver(data: Any?) = evaluateJavascript(WebPagePolicy.toPage(data), null)

    private fun serve(url: String): WebResourceResponse {
        val target = WebPagePolicy.parseUrl(url)
        val mime = target?.takeIf { it.plugin == plugin }?.let { WebPagePolicy.mimeFor(it.path) }
        val file = if (mime != null) WebPagePolicy.resolve(dir, target.path) else null
        if (mime == null || file == null) return refused()
        return try {
            val body = if (mime == "text/html") WebPagePolicy.serve(file.readText()).byteInputStream() else file.inputStream()
            WebResourceResponse(mime, "utf-8", 200, "OK", mapOf("Content-Security-Policy" to WebPagePolicy.CSP), body)
        } catch (e: java.io.IOException) {
            refused()
        }
    }

    private fun refused() = WebResourceResponse("text/plain", "utf-8", 403, "Refused", emptyMap(), ByteArrayInputStream(ByteArray(0)))
}
