package com.whatcode.plugins.web

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder

/** A repository on GitHub. */
data class GitHubRepo(val owner: String, val name: String) {
    val slug: String get() = "$owner/$name"
    val url: String get() = "https://github.com/$slug"
}

/** Where a plugin can be installed from. */
sealed class PluginLink {
    data class Repo(val repo: GitHubRepo) : PluginLink()

    /** A zip file at an https address. */
    data class Zip(val url: String) : PluginLink()
}

/**
 * Reads the addresses a plugin can come from: what a person types, and the link that opens the app from a web page,
 * `whatcode://plugin/install?repo=owner/name`. Both come from outside, so only these exact shapes are taken.
 * No Android here (unit tested).
 */
object PluginLinks {

    const val SCHEME = "whatcode"
    private const val HOST = "plugin"
    private const val PATH = "/install"
    private const val MAX_LINK = 500

    private val OWNER = Regex("""[A-Za-z0-9][A-Za-z0-9-]{0,38}""")
    private val NAME = Regex("""[A-Za-z0-9._-]{1,100}""")

    /** A repository written as `owner/name`, or null. */
    fun repo(slug: String): GitHubRepo? {
        val parts = slug.split('/')
        if (parts.size != 2) return null
        val owner = parts[0]
        val name = parts[1].removeSuffix(".git")
        if (!OWNER.matches(owner) || !NAME.matches(name) || name == "." || name == "..") return null
        return GitHubRepo(owner, name)
    }

    /** What a person typed or pasted: a GitHub repository, or the https address of a zip file. */
    fun typed(text: String): PluginLink? {
        val s = text.trim()
        if (s.isEmpty() || s.length > MAX_LINK || s.any { it <= ' ' }) return null
        val rest = listOf("https://github.com/", "https://www.github.com/", "github.com/")
            .firstOrNull { s.startsWith(it, ignoreCase = true) }
            ?.let { s.substring(it.length) }
        if (rest != null) repo(rest.removeSuffix("/"))?.let { return PluginLink.Repo(it) }
        if (!s.contains(':')) return repo(s.removeSuffix("/"))?.let { PluginLink.Repo(it) }
        val uri = uri(s) ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrEmpty() || uri.userInfo != null) return null
        return if (uri.path.orEmpty().endsWith(".zip", ignoreCase = true)) PluginLink.Zip(s) else null
    }

    /** The repository an install link names; null for anything else. A link can never name a file to download. */
    fun fromLink(link: String): GitHubRepo? {
        if (link.length > MAX_LINK) return null
        val uri = uri(link) ?: return null
        if (uri.scheme != SCHEME || uri.rawAuthority != HOST || uri.path != PATH || uri.rawFragment != null) return null
        val query = uri.rawQuery ?: return null
        if (!query.startsWith("repo=") || query.contains('&')) return null
        val value = try {
            URLDecoder.decode(query.removePrefix("repo="), "UTF-8")
        } catch (e: IllegalArgumentException) {
            return null
        }
        return (typed(value) as? PluginLink.Repo)?.repo
    }

    fun linkFor(repo: GitHubRepo): String = "$SCHEME://$HOST$PATH?repo=" + URLEncoder.encode(repo.slug, "UTF-8")

    private fun uri(text: String): URI? = try {
        URI(text)
    } catch (e: URISyntaxException) {
        null
    }
}
