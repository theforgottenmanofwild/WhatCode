package com.whatcode.plugins.web

import java.io.File
import java.io.IOException

enum class AboutPage(val title: String) { README("Readme"), CHANGELOG("Changelog"), CONTRIBUTORS("Contributors") }

/**
 * What can be read about one plugin, as Markdown: its readme, its changelog and who wrote it. A file that came with the
 * installed plugin is used first, then the same file in its repository, which does not count against GitHub's request
 * limit. A repository without a changelog file gives the notes of its releases. No Android here (unit tested).
 */
class PluginAbout(private val client: RepoClient) {

    /** [dir] is the installed plugin's folder, [ref] the tag to read in [repo]. Blocks, and throws [IOException]. */
    fun markdown(page: AboutPage, repo: GitHubRepo?, ref: String?, dir: File?): String {
        val text = when (page) {
            AboutPage.README -> file("README.md", repo, ref, dir)
            AboutPage.CHANGELOG -> file("CHANGELOG.md", repo, ref, dir) ?: repo?.let(::releaseNotes)
            AboutPage.CONTRIBUTORS -> repo?.let(::contributors)
        }
        val shown = text?.let { clean(it, repo, ref) }
        if (!shown.isNullOrBlank()) return shown
        return when (page) {
            AboutPage.README -> "This plugin has no readme."
            AboutPage.CHANGELOG -> "This plugin has no changelog or release notes."
            AboutPage.CONTRIBUTORS -> if (repo == null) "This plugin did not come from a repository." else "No contributors are listed."
        }
    }

    private fun file(name: String, repo: GitHubRepo?, ref: String?, dir: File?): String? {
        val local = dir?.listFiles()?.firstOrNull { it.isFile && it.name.equals(name, ignoreCase = true) }
        if (local != null && local.length() <= MAX_FILE) return local.readText()
        if (repo == null) return null
        return client.textFile(repo, ref, name, MAX_FILE) ?: client.textFile(repo, ref, name.lowercase(), MAX_FILE)
    }

    private fun releaseNotes(repo: GitHubRepo): String =
        client.releaseNotes(repo).joinToString("\n\n") { "## ${it.tag}\n\n${it.body}" }

    private fun contributors(repo: GitHubRepo): String =
        client.contributors(repo).joinToString("\n") { c ->
            "- [${c.name}](https://github.com/${c.name}) · ${c.commits} " + if (c.commits == 1) "commit" else "commits"
        }

    /**
     * Makes a repository's Markdown readable by the app's preview, which shows no pictures and no raw HTML: pictures
     * become their description, tags are dropped and links within the repository point to GitHub. Code is left alone.
     */
    private fun clean(markdown: String, repo: GitHubRepo?, ref: String?): String {
        var fenced = false
        return markdown.replace("\r\n", "\n").replace(COMMENT, "").split('\n').joinToString("\n") { line ->
            if (line.trimStart().startsWith("```")) {
                fenced = !fenced
                line
            } else if (fenced) {
                line
            } else {
                // Every second piece is inside backticks.
                line.split('`').mapIndexed { i, part -> if (i % 2 == 1) part else prose(part, repo, ref) }.joinToString("`")
            }
        }
    }

    private fun prose(text: String, repo: GitHubRepo?, ref: String?): String {
        val plain = text.replace(IMAGE) { it.groupValues[1] }.replace(TAG, "")
        return plain.replace(LINK) { m ->
            val (label, target) = m.destructured
            when {
                label.isBlank() -> ""
                target.startsWith("https://") || target.startsWith("http://") -> m.value
                repo == null || target.startsWith("#") || ':' in target -> label
                else -> "[$label](${repo.url}/blob/${ref ?: "HEAD"}/${target.removePrefix("./").removePrefix("/")})"
            }
        }
    }

    private companion object {
        const val MAX_FILE = 500_000
        val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
        val IMAGE = Regex("""!\[([^\]]*)]\([^)]*\)""")
        val TAG = Regex("""</?[A-Za-z][A-Za-z0-9-]*(\s[^<>]*)?/?>""")
        val LINK = Regex("""\[([^\[\]]*)]\(([^)\s]+)(?:\s+"[^"]*")?\)""")
    }
}
