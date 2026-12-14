package com.whatcode.plugins.ui

import com.whatcode.lsp.Json
import com.whatcode.plugins.PluginManifestFile
import java.io.File

/**
 * The rules for a page that a plugin brings along and the app shows in a web view. The page is not a web site: it has
 * an address of its own that never leaves the app ([HOST] cannot be looked up), it can load only files of its own
 * plugin, it has no network (the content security policy says so, and the glue refuses every other address as well),
 * and the only thing it can do is send a message to its plugin and receive one back. What the plugin does with a
 * message goes through the `whatcode` API and its permission checks like everything else. No Android here (unit tested).
 */
object WebPagePolicy {

    /** A name that no resolver knows (the top-level domain `.invalid` is reserved for that), so nothing here is ever fetched. */
    const val HOST = "plugin.whatcode.invalid"

    const val MAX_FILE_BYTES = 4L * 1024 * 1024
    const val MAX_MESSAGE_CHARS = 64 * 1024
    private const val MAX_PATH = 200

    /** What the page may load, and nothing else: its own files, and data in the page itself. */
    const val CSP = "default-src 'none'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; " +
        "img-src 'self' data:; font-src 'self' data:; media-src 'self' data:; connect-src 'none'; frame-src 'none'; " +
        "object-src 'none'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'"

    /** The file types of a page's own files, with what they are served as. Everything else is refused. */
    private val TYPES = mapOf(
        "html" to "text/html", "htm" to "text/html", "css" to "text/css", "js" to "text/javascript", "mjs" to "text/javascript",
        "json" to "application/json", "txt" to "text/plain", "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg",
        "gif" to "image/gif", "webp" to "image/webp", "svg" to "image/svg+xml", "woff" to "font/woff", "woff2" to "font/woff2",
        "ttf" to "font/ttf",
    )

    /** [raw] as the path of a page inside the plugin (an .html file, written with slashes), or null when it cannot be one. */
    fun pagePath(raw: String): String? {
        val p = safePath(raw) ?: return null
        val ext = p.substringAfterLast('.', "").lowercase()
        return if (ext == "html" || ext == "htm") p else null
    }

    /** [raw] as a path inside the plugin with no way out of it, or null. */
    fun safePath(raw: String): String? {
        val p = raw.removePrefix("./")
        if (p.isEmpty() || p.length > MAX_PATH || p.startsWith("/") || p.any { it == '\\' || it == '%' || it < ' ' || it == '\u007F' }) return null
        if (p.split('/').any { it.isEmpty() || it == "." || it == ".." }) return null
        return p
    }

    fun urlFor(plugin: String, path: String): String = "https://$HOST/$plugin/$path"

    /** A page address, taken apart. */
    class Target(val plugin: String, val path: String)

    /** The plugin and the path of [url], or null when it is not an address of a plugin's page. A query or a fragment is ignored. */
    fun parseUrl(url: String): Target? {
        val rest = url.removePrefix("https://")
        if (rest.length == url.length) return null
        val slash = rest.indexOf('/')
        if (slash < 0 || rest.substring(0, slash) != HOST) return null
        val after = rest.substring(slash + 1).substringBefore('#').substringBefore('?')
        val id = after.substringBefore('/')
        val path = after.substringAfter('/', "")
        if (!PluginManifestFile.validId(id)) return null
        return Target(id, safePath(path) ?: return null)
    }

    /** True when [url] may be loaded by the page of [plugin]: one of its own files, and nothing else. */
    fun allows(url: String, plugin: String): Boolean {
        val t = parseUrl(url) ?: return false
        return t.plugin == plugin && mimeFor(t.path) != null
    }

    /** What a file is served as, or null when pages may not load it. */
    fun mimeFor(path: String): String? = TYPES[path.substringAfterLast('.', "").lowercase()]

    /** The file of the plugin at [path], or null when it is not a file inside [dir] (links are followed, so one that leads out is refused) or is too large. */
    fun resolve(dir: File, path: String): File? {
        val safe = safePath(path) ?: return null
        return try {
            val root = dir.canonicalFile
            val file = File(root, safe).canonicalFile
            if (file.path.startsWith(root.path + File.separator) && file.isFile && file.length() <= MAX_FILE_BYTES) file else null
        } catch (e: java.io.IOException) {
            null
        }
    }

    // ------------------------------------------------------------------ messages

    /** A message from the page, parsed. */
    class PageMessage(val value: Any?)

    /** What the page sent, or null when it is too long or not JSON. */
    fun fromPage(text: String): PageMessage? {
        if (text.length > MAX_MESSAGE_CHARS) return null
        return try {
            PageMessage(Json.parse(text))
        } catch (e: Json.ParseException) {
            null
        }
    }

    /** The script that hands [value] to the page. */
    fun toPage(value: Any?): String {
        val literal = Json.write(Json.write(value)).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        return "window.__wcDeliver&&window.__wcDeliver($literal)"
    }

    /**
     * The script that runs first in the page, and gives it `whatcode.send(data)` and `whatcode.onMessage(fn)`: all the
     * page can reach. [BRIDGE] is the object the app lets the page call; the page loses its own handle on it at once.
     */
    val SHIM: String = """
        (function () {
          // The content security policy does not cover peer connections. Taking them away raises the bar but cannot
          // close that way for certain, which is why showing a page is a permission with a strong warning.
          ['RTCPeerConnection', 'webkitRTCPeerConnection'].forEach(function (name) {
            try { Object.defineProperty(window, name, { value: undefined }); } catch (e) {}
          });
          var bridge = window.$BRIDGE;
          if (!bridge) return;
          try { delete window.$BRIDGE; } catch (e) {}
          var handler = null;
          var queue = [];
          function give(value) { try { handler(value); } catch (e) {} }
          Object.defineProperty(window, '__wcDeliver', { value: function (json) {
            var value;
            try { value = JSON.parse(json); } catch (e) { return; }
            if (handler) give(value); else if (queue.length < 100) queue.push(value);
          } });
          Object.defineProperty(window, 'whatcode', { value: Object.freeze({
            send: function (data) {
              var text = JSON.stringify(data === undefined ? null : data);
              if (text.length > $MAX_MESSAGE_CHARS) throw new RangeError('The message is too long.');
              bridge.post(text);
            },
            onMessage: function (fn) {
              handler = typeof fn === 'function' ? fn : null;
              if (handler) { var q = queue; queue = []; q.forEach(give); }
            }
          }) });
        })();
    """.trimIndent()

    /** The name the app gives the page's bridge object. */
    const val BRIDGE = "__wcBridge"

    /** [html] with the shim in front of everything the page itself runs. */
    fun serve(html: String): String {
        val tag = "<script>$SHIM</script>"
        val head = Regex("<head(\\s[^>]*)?>", RegexOption.IGNORE_CASE).find(html)
        return if (head != null) html.substring(0, head.range.last + 1) + tag + html.substring(head.range.last + 1) else tag + html
    }
}
