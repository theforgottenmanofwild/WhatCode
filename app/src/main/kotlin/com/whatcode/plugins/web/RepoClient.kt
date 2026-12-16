package com.whatcode.plugins.web

import com.whatcode.lsp.Json
import com.whatcode.plugins.PluginManifest
import com.whatcode.plugins.PluginManifestFile
import java.io.IOException
import java.net.URI
import java.net.URLEncoder

/**
 * One answer: [location] is where a redirect points. [retryAt] is when a refusal for too many requests is lifted
 * (epoch milliseconds), or 0 when the server did not say.
 */
class WebResponse(val status: Int, val body: ByteArray, val location: String? = null, val retryAt: Long = 0L)

/** GitHub (or its file servers) refused because of too many requests. [retryAt] is when to try again, or 0 if unknown. */
class RateLimitedException(val retryAt: Long) :
    IOException("Too many requests for now, or access was refused. Try again in an hour.")

/**
 * Fetches one https address without following redirects, and throws [IOException] when the answer is longer than
 * [maxBytes]. The app's own does it over the network; the tests answer by hand.
 */
fun interface WebHttp {
    fun get(url: String, accept: String?, maxBytes: Int): WebResponse
}

class ReleaseNote(val tag: String, val body: String)

class Contributor(val name: String, val commits: Int)

/**
 * What the app reads from GitHub for plugins, and downloading a zip. No token or password is ever sent. Every answer
 * is from outside the app, so sizes are capped and names are checked. Calls block and throw [IOException] with words
 * for the person. No Android here (unit tested).
 */
class RepoClient(private val http: WebHttp) {

    /** The releases and tags of [repo], newest first. */
    fun versions(repo: GitHubRepo): List<RepoVersion> {
        val releases = pages("$API/repos/${repo.slug}/releases").mapNotNull { m ->
            val tag = tag(m["tag_name"]) ?: return@mapNotNull null
            if (m["draft"] == true) return@mapNotNull null
            val title = (m["name"] as? String)?.trim()?.take(100).orEmpty().filter { it >= ' ' }.ifEmpty { tag }
            RepoVersion(tag, title, isRelease = true, prerelease = m["prerelease"] == true, assetUrl = asset(repo, m["assets"]))
        }
        val tags = pages("$API/repos/${repo.slug}/tags").mapNotNull { tag(it["name"]) }
        return RepoVersions.merge(releases, tags)
    }

    /** The `plugin.json` of [repo] at the tag [ref], or on its default branch when [ref] is null. */
    fun manifest(repo: GitHubRepo, ref: String?): PluginManifest {
        val url = "$RAW/${repo.slug}/${ref?.let { "refs/tags/" + path(it) } ?: "HEAD"}/${PluginManifestFile.NAME}"
        val bytes = try {
            fetch(url, null, PluginManifestFile.MAX_BYTES)
        } catch (e: NotThere) {
            throw IOException("${repo.slug} has no ${PluginManifestFile.NAME}" + (ref?.let { " at $it" } ?: "") + ".")
        }
        val parsed = PluginManifestFile.parse(String(bytes, Charsets.UTF_8))
        return parsed.manifest ?: throw IOException("${PluginManifestFile.NAME}: ${parsed.error}")
    }

    /** The text of [name] in [repo] at the tag [ref] (or the default branch), or null when there is no such file. */
    fun textFile(repo: GitHubRepo, ref: String?, name: String, maxBytes: Int): String? = try {
        String(fetch("$RAW/${repo.slug}/${ref?.let { "refs/tags/" + path(it) } ?: "HEAD"}/${path(name)}", null, maxBytes), Charsets.UTF_8)
    } catch (e: NotThere) {
        null
    }

    /** What the newest releases of [repo] say about themselves, newest first. */
    fun releaseNotes(repo: GitHubRepo): List<ReleaseNote> = list("$API/repos/${repo.slug}/releases?per_page=30").mapNotNull { m ->
        val tag = tag(m["tag_name"]) ?: return@mapNotNull null
        val body = (m["body"] as? String)?.trim().orEmpty()
        if (m["draft"] == true || body.isEmpty()) null else ReleaseNote(tag, body)
    }

    /** The people who committed to [repo], most commits first. Bots are left out. */
    fun contributors(repo: GitHubRepo): List<Contributor> = list("$API/repos/${repo.slug}/contributors?per_page=$PAGE").mapNotNull { m ->
        val name = (m["login"] as? String)?.takeIf { LOGIN.matches(it) } ?: return@mapNotNull null
        if (m["type"] == "Bot") null else Contributor(name, (m["contributions"] as? Number)?.toInt() ?: 0)
    }

    /** The files of [repo] at the tag [ref] (or the default branch), as GitHub zips them. */
    fun sourceZip(repo: GitHubRepo, ref: String?, maxBytes: Int): ByteArray =
        fetch("$CODE/${repo.slug}/zip/${ref?.let { "refs/tags/" + path(it) } ?: "HEAD"}", null, maxBytes)

    /** A zip at [url]: a release's file, or an address the person gave. */
    fun download(url: String, maxBytes: Int): ByteArray = fetch(url, "application/octet-stream", maxBytes)

    /** The zip a release offers: the one called `plugin.zip`, or else the only zip there is. */
    private fun asset(repo: GitHubRepo, assets: Any?): String? {
        val zips = (assets as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().mapNotNull { a ->
            val name = a["name"] as? String ?: return@mapNotNull null
            val url = a["browser_download_url"] as? String ?: return@mapNotNull null
            if (!name.endsWith(".zip", ignoreCase = true)) return@mapNotNull null
            if (!url.startsWith("${repo.url}/", ignoreCase = true)) return@mapNotNull null
            name to url
        }
        return (zips.firstOrNull { it.first == "plugin.zip" } ?: zips.singleOrNull())?.second
    }

    private fun tag(v: Any?): String? = (v as? String)?.takeIf { t ->
        t.isNotEmpty() && t.length <= 100 && t.none { it <= ' ' || it == '\u007F' } && t.split('/').none { it.isEmpty() || it == "." || it == ".." }
    }

    private fun path(ref: String): String = ref.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    private fun list(url: String): List<Map<*, *>> {
        val body = fetch(url, "application/vnd.github+json", MAX_LIST)
        val parsed = try {
            Json.parse(String(body, Charsets.UTF_8))
        } catch (e: Json.ParseException) {
            null
        }
        return (parsed as? List<*>)?.filterIsInstance<Map<*, *>>() ?: throw IOException("GitHub sent an unreadable answer.")
    }

    /** Every page of a list, up to [MAX_PAGES] of them. */
    private fun pages(url: String): List<Map<*, *>> {
        val all = ArrayList<Map<*, *>>()
        for (page in 1..MAX_PAGES) {
            val found = list("$url?per_page=$PAGE&page=$page")
            all += found
            if (found.size < PAGE) break
        }
        return all
    }

    private class NotThere(message: String) : IOException(message)

    private fun fetch(url: String, accept: String?, maxBytes: Int): ByteArray {
        var at = secure(url)
        val fromGitHub = at.host.lowercase() in GITHUB_HOSTS
        repeat(MAX_REDIRECTS) {
            val r = http.get(at.toString(), accept, maxBytes)
            when (r.status) {
                200 -> {
                    if (r.body.size > maxBytes) throw IOException("The file is too large.")
                    return r.body
                }
                301, 302, 303, 307, 308 -> {
                    val next = r.location ?: throw IOException("The address moved without saying where.")
                    at = secure(runCatching { at.resolve(next).toString() }.getOrDefault(next))
                    // What starts on GitHub stays on GitHub's own servers.
                    if (fromGitHub && at.host.lowercase() !in GITHUB_HOSTS) throw IOException("GitHub sent the download to another site.")
                }
                404 -> throw NotThere("Not found. Check the address, and that the repository is public.")
                403, 429 -> throw RateLimitedException(r.retryAt)
                else -> throw IOException("The server answered with error ${r.status}.")
            }
        }
        throw IOException("The address moved too many times.")
    }

    private fun secure(url: String): URI {
        val uri = runCatching { URI(url) }.getOrNull()
        if (uri == null || !uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrEmpty() || uri.userInfo != null) {
            throw IOException("Only https addresses are used.")
        }
        return uri
    }

    private companion object {
        const val API = "https://api.github.com"
        const val RAW = "https://raw.githubusercontent.com"
        const val CODE = "https://codeload.github.com"
        const val PAGE = 100
        const val MAX_PAGES = 5
        const val MAX_LIST = 2_000_000
        const val MAX_REDIRECTS = 5
        val LOGIN = Regex("[A-Za-z0-9-]{1,39}")
        val GITHUB_HOSTS = setOf(
            "github.com", "api.github.com", "codeload.github.com", "raw.githubusercontent.com",
            "objects.githubusercontent.com", "release-assets.githubusercontent.com",
        )
    }
}
