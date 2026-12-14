package com.whatcode.plugins.web

import com.whatcode.plugins.PluginTestData
import java.io.IOException

/** GitHub as far as [RepoClient] reads it, answered by hand. */
class FakeGitHub(val repo: GitHubRepo = GitHubRepo("octo", "todo-lens")) : WebHttp {

    val answers = HashMap<String, WebResponse>()
    val asked = ArrayList<String>()

    /** Set to make every request fail as with no network. */
    var offline = false

    override fun get(url: String, accept: String?, maxBytes: Int): WebResponse {
        asked.add(url)
        if (offline) throw IOException("No network.")
        return answers[url] ?: WebResponse(404, ByteArray(0))
    }

    fun put(url: String, body: ByteArray) {
        answers[url] = WebResponse(200, body)
    }

    fun put(url: String, body: String) = put(url, body.toByteArray())

    /** The lists of releases and tags. A release with a tag in [assets] offers a plugin.zip. */
    fun lists(releases: List<String>, tags: List<String> = releases, assets: Set<String> = emptySet()) {
        val json = releases.joinToString(",", "[", "]") { tag ->
            val offered = if (tag in assets) """[{"name":"plugin.zip","browser_download_url":"${asset(tag)}"}]""" else "[]"
            """{"tag_name":"$tag","name":"Release $tag","draft":false,"prerelease":false,"assets":$offered}"""
        }
        put("https://api.github.com/repos/${repo.slug}/releases?per_page=100&page=1", json)
        put("https://api.github.com/repos/${repo.slug}/tags?per_page=100&page=1", tags.joinToString(",", "[", "]") { """{"name":"$it"}""" })
    }

    fun asset(tag: String) = "${repo.url}/releases/download/$tag/plugin.zip"

    private fun at(ref: String?) = ref?.let { "refs/tags/$it" } ?: "HEAD"

    fun manifestAt(ref: String?, manifest: String) =
        put("https://raw.githubusercontent.com/${repo.slug}/${at(ref)}/plugin.json", manifest)

    fun sourceAt(ref: String?, zip: ByteArray) = put("https://codeload.github.com/${repo.slug}/zip/${at(ref)}", zip)

    /** A release with its manifest and a plugin.zip. */
    fun release(tag: String, manifest: String) {
        manifestAt(tag, manifest)
        put(asset(tag), PluginTestData.pluginZip(manifest))
    }
}
