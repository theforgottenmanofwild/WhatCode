package com.whatcode.plugins.web

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RepoClientTest {

    private val github = FakeGitHub()
    private val client = RepoClient(github)
    private val repo = github.repo

    private fun failure(block: () -> Unit): String = assertThrows(IOException::class.java) { block() }.message.orEmpty()

    @Test
    fun releasesAndTagsAreRead() {
        github.lists(listOf("v1.0.0", "v1.1.0"), tags = listOf("v1.1.0", "v1.0.0", "v0.9.0", "bad tag", "../x"), assets = setOf("v1.1.0"))
        val versions = client.versions(repo)
        assertEquals(listOf("v1.1.0", "v1.0.0", "v0.9.0"), versions.map { it.tag })
        assertEquals("Release v1.1.0", versions[0].title)
        assertEquals(github.asset("v1.1.0"), versions[0].assetUrl)
        assertNull(versions[1].assetUrl)
    }

    @Test
    fun draftsAndFilesFromElsewhereAreLeftOut() {
        github.put(
            "https://api.github.com/repos/${repo.slug}/releases?per_page=100&page=1",
            """[{"tag_name":"v2.0.0","draft":true,"assets":[]},
                {"tag_name":"v1.0.0","assets":[{"name":"plugin.zip","browser_download_url":"https://example.com/plugin.zip"}]}]""",
        )
        github.put("https://api.github.com/repos/${repo.slug}/tags?per_page=100&page=1", "[]")
        val versions = client.versions(repo)
        assertEquals(listOf("v1.0.0"), versions.map { it.tag })
        assertNull(versions[0].assetUrl)
    }

    @Test
    fun aLongListIsReadPageByPage() {
        fun page(n: Int, tags: List<String>) = github.put(
            "https://api.github.com/repos/${repo.slug}/tags?per_page=100&page=$n", tags.joinToString(",", "[", "]") { """{"name":"$it"}""" },
        )
        github.put("https://api.github.com/repos/${repo.slug}/releases?per_page=100&page=1", "[]")
        page(1, (0 until 100).map { "v1.0.$it" })
        page(2, listOf("v2.0.0"))
        val versions = client.versions(repo)
        assertEquals(101, versions.size)
        assertEquals("v2.0.0", versions.first().tag)
    }

    @Test
    fun theManifestIsReadAtATagOrOnTheDefaultBranch() {
        github.manifestAt(null, com.whatcode.plugins.PluginTestData.manifest(version = "2.0.0"))
        github.manifestAt("v1.0.0", com.whatcode.plugins.PluginTestData.manifest(version = "1.0.0"))
        assertEquals("2.0.0", client.manifest(repo, null).version)
        assertEquals("1.0.0", client.manifest(repo, "v1.0.0").version)
        assertTrue(failure { client.manifest(repo, "v3.0.0") }.contains("has no plugin.json at v3.0.0"))
        github.manifestAt("v4.0.0", "{}")
        assertTrue(failure { client.manifest(repo, "v4.0.0") }.startsWith("plugin.json:"))
    }

    @Test
    fun redirectsAreFollowedOnlyOverHttpsAndFromGitHubOnlyToGitHub() {
        val url = github.asset("v1.0.0")
        github.answers[url] = WebResponse(302, ByteArray(0), "https://objects.githubusercontent.com/file")
        github.put("https://objects.githubusercontent.com/file", "zip")
        assertEquals("zip", String(client.download(url, 100)))

        github.answers[url] = WebResponse(302, ByteArray(0), "https://example.com/file")
        assertTrue(failure { client.download(url, 100) }.contains("another site"))
        github.answers[url] = WebResponse(302, ByteArray(0), "http://objects.githubusercontent.com/file")
        assertTrue(failure { client.download(url, 100) }.contains("https"))
        github.answers[url] = WebResponse(302, ByteArray(0), url)
        assertTrue(failure { client.download(url, 100) }.contains("too many times"))

        github.answers["https://a.example/p.zip"] = WebResponse(301, ByteArray(0), "/q.zip")
        github.put("https://a.example/q.zip", "moved")
        assertEquals("moved", String(client.download("https://a.example/p.zip", 100)))
    }

    @Test
    fun theRequestLimitSaysWhenItIsLifted() {
        github.answers["https://a.example/p.zip"] = WebResponse(429, ByteArray(0), null, 1_700_000_000_000L)
        val e = assertThrows(RateLimitedException::class.java) { client.download("https://a.example/p.zip", 10) }
        assertEquals(1_700_000_000_000L, e.retryAt)
        github.answers["https://a.example/p.zip"] = WebResponse(403, ByteArray(0))
        assertEquals(0L, assertThrows(RateLimitedException::class.java) { client.download("https://a.example/p.zip", 10) }.retryAt)
    }

    @Test
    fun whatGoesWrongIsSaidInWords() {
        assertTrue(failure { client.download("http://example.com/p.zip", 10) }.contains("https"))
        assertTrue(github.asked.isEmpty())
        assertTrue(failure { client.versions(repo) }.contains("Not found"))
        github.answers["https://a.example/p.zip"] = WebResponse(403, ByteArray(0))
        assertTrue(failure { client.download("https://a.example/p.zip", 10) }.contains("Too many requests"))
        github.put("https://a.example/big.zip", ByteArray(11))
        assertTrue(failure { client.download("https://a.example/big.zip", 10) }.contains("too large"))
        github.put("https://api.github.com/repos/${repo.slug}/releases?per_page=100&page=1", "<html>")
        assertTrue(failure { client.versions(repo) }.contains("unreadable"))
    }
}
