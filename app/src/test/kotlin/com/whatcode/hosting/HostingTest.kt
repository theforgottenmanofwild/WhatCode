package com.whatcode.hosting

import com.whatcode.remote.SecretLock
import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostingTest {

    private fun parse(url: String, gitlab: String = "gitlab.com") = HostProject.parse(url, gitlab)

    @Test
    fun remoteAddressesOfBothServicesAreRead() {
        val hub = HostProject(Provider.GITHUB, "github.com", "me/app")
        for (url in listOf(
            "https://github.com/me/app.git", "https://me@github.com/me/app", "git@github.com:me/app.git",
            "ssh://git@ssh.github.com:443/me/app.git",
        )) assertEquals(url, hub, parse(url))
        assertEquals(HostProject(Provider.GITLAB, "gitlab.com", "group/sub/app"), parse("git@gitlab.com:group/sub/app.git"))
        assertEquals("git.example.org:8443", parse("https://git.example.org:8443/a/b.git", "git.example.org:8443")?.host)
        assertEquals("a/b", parse("ssh://git@git.example.org:2222/a/b.git", "git.example.org:8443")?.path)
    }

    @Test
    fun otherAddressesAreNotTaken() {
        for (url in listOf(
            "https://example.org/me/app.git", "https://github.com.evil.test/me/app", "https://github.com/me",
            "https://gitlab.com/a/../b", "/sdcard/repo", "file:///sdcard/repo", "https://github.com/a/b/c",
        )) assertNull(url, parse(url))
    }

    /** Answers by the start of the address, and keeps what was asked. */
    private class Fake(val answers: Map<String, Pair<Int, String>>) : HostHttp {
        val asked = ArrayList<HostRequest>()
        override fun send(request: HostRequest): HostResponse {
            asked.add(request)
            val answer = answers.entries.firstOrNull { request.url.contains(it.key) }?.value ?: (404 to "{}")
            return HostResponse(answer.first, answer.second)
        }
    }

    private val hub = HostProject(Provider.GITHUB, "github.com", "me/app")
    private val lab = HostProject(Provider.GITLAB, "gitlab.com", "group/app")

    @Test
    fun gitHubRequestsAndChecks() {
        val fake = Fake(
            mapOf(
                "/pulls?" to (200 to """[{"number":7,"title":"Fix","user":{"login":"ann"},"head":{"ref":"fix","sha":"abc"},
                    "base":{"ref":"main"},"draft":true,"html_url":"https://github.com/me/app/pull/7","body":null}]"""),
                "/check-runs" to (200 to """{"check_runs":[{"name":"build","status":"completed","conclusion":"success"},
                    {"name":"lint","status":"in_progress","conclusion":null}]}"""),
                "/status?" to (200 to """{"statuses":[{"context":"deploy","state":"error"}]}"""),
            ),
        )
        val api = HostApi.of(hub, "secret", fake)
        val request = api.requests().single()
        assertEquals(7L, request.number)
        assertEquals("fix" to "main", request.source to request.target)
        assertTrue(request.draft)
        val checks = api.checks("abc")
        assertEquals(listOf(CiState.PASSED, CiState.RUNNING, CiState.FAILED), checks.map { it.state })
        assertEquals(CiState.FAILED, CiCheck.overall(checks))
        assertTrue(fake.asked.all { it.url.startsWith("https://api.github.com/repos/me/app/") })
        assertEquals("Bearer secret", fake.asked.first().headers["Authorization"])
    }

    @Test
    fun gitHubStatusesAreShownWhenCheckRunsAreRefused() {
        val fake = Fake(
            mapOf("/check-runs" to (403 to "{}"), "/status?" to (200 to """{"statuses":[{"context":"ci","state":"success"}]}""")),
        )
        assertEquals("ci", HostApi.of(hub, "t", fake).checks("abc").single().name)
    }

    @Test
    fun gitLabCreatesAndReadsChecks() {
        val fake = Fake(
            mapOf(
                "/merge_requests" to (201 to """{"iid":3,"title":"New","author":{"username":"bo"},"source_branch":"f",
                    "target_branch":"main","sha":"d1","web_url":"https://gitlab.com/group/app/-/merge_requests/3"}"""),
                "/statuses" to (200 to """[{"name":"test","status":"failed","allow_failure":true},{"name":"b","status":"success"}]"""),
            ),
        )
        val api = HostApi.of(lab, "tok", fake)
        assertEquals(3L, api.create("New", "f", "main", "Why").number)
        val sent = fake.asked.single()
        assertEquals("POST", sent.method)
        assertEquals("https://gitlab.com/api/v4/projects/group%2Fapp/merge_requests", sent.url)
        assertEquals("tok", sent.headers["PRIVATE-TOKEN"])
        assertTrue(sent.body!!.contains("\"source_branch\":\"f\""))
        assertEquals(CiState.PASSED, CiCheck.overall(api.checks("d1")))
    }

    @Test
    fun errorsCarryTheServicesWords() {
        val fake = Fake(mapOf("/pulls" to (422 to """{"message":"Validation Failed","errors":[{"message":"A pull request already exists"}]}""")))
        val error = runCatching { HostApi.of(hub, "t", fake).create("a", "b", "c", "") }.exceptionOrNull() as HostError
        assertEquals(422, error.status)
        assertTrue(error.message!!.contains("A pull request already exists"))
    }

    private class Values : ValueStore {
        val map = HashMap<String, Any>()
        override fun get(key: String): Any? = map[key]
        override fun put(key: String, value: Any?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    private object Backwards : SecretLock {
        override fun lock(plain: ByteArray) = String(plain, Charsets.UTF_8).reversed()
        override fun open(locked: String) = locked.reversed().toByteArray(Charsets.UTF_8)
    }

    @Test
    fun aTokenIsOnlyGivenBackForTheHostItWasTypedFor() {
        val values = Values()
        val secrets = Values()
        val settings = HostSettings(values, secrets, Backwards)
        assertEquals(false, settings.enabled)
        settings.setToken(Provider.GITLAB, " abc ")
        assertEquals("abc", settings.token(Provider.GITLAB))
        assertNull(settings.token(Provider.GITHUB))
        assertTrue(values.map.values.none { it.toString().contains("abc") })
        settings.gitlabHost = "other.example.org"
        assertNull(settings.token(Provider.GITLAB))
        settings.setToken(Provider.GITLAB, "")
        assertTrue(secrets.map.isEmpty())
    }
}
