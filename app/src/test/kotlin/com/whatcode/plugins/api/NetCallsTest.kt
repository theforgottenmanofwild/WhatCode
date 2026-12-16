package com.whatcode.plugins.api

import com.whatcode.plugins.PermissionCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetCallsTest {

    private val sent = ArrayList<NetRequest>()
    private var answers: (NetRequest) -> NetResponse = { NetResponse(200, emptyMap(), "ok".toByteArray()) }

    private fun fetch(args: Map<String, Any?>, listed: List<String> = listOf("a.com", "b.com"), still: () -> Boolean = { true }) =
        NetCalls.run(
            args,
            { PermissionCatalog.covers(PermissionCatalog.find("net.fetch")!!, listed, it) },
            still,
            { request, _ -> sent.add(request); answers(request) },
        )

    private fun code(r: ApiResult) = (r as ApiResult.Err).code

    private fun move(status: Int, to: String) = NetResponse(status, mapOf("location" to to), ByteArray(0))

    @Test
    fun aListedSiteAnswers() {
        val value = (fetch(mapOf("url" to "https://A.com/x")) as ApiResult.Ok).value as Map<*, *>
        assertEquals(200L, value["status"])
        assertEquals("ok", value["text"])
    }

    @Test
    fun otherSitesAndOtherSchemesAreNeverReached() {
        for (url in listOf("https://evil.com/", "https://a.com.evil.com/", "https://sub.a.com/")) {
            assertEquals(url, ApiError.PERMISSION_DENIED, code(fetch(mapOf("url" to url))))
        }
        for (url in listOf("http://a.com/", "file:///etc/hosts", "https://a.com@evil.com/", "https://evil.com\\@a.com/", "https:a.com", "/x")) {
            assertEquals(url, ApiError.INVALID_ARGUMENT, code(fetch(mapOf("url" to url))))
        }
        assertEquals(0, sent.size)
    }

    @Test
    fun everyRedirectIsChecked() {
        for (to in listOf("https://evil.com/", "//evil.com/x")) {
            sent.clear()
            answers = { if (it.url.endsWith("/start")) move(302, "https://b.com/next") else move(302, to) }
            assertEquals(ApiError.PERMISSION_DENIED, code(fetch(mapOf("url" to "https://a.com/start"))))
            assertEquals(listOf("https://a.com/start", "https://b.com/next"), sent.map { it.url })
        }
        answers = { move(302, "http://a.com/") }
        assertEquals(ApiError.INVALID_ARGUMENT, code(fetch(mapOf("url" to "https://a.com/"))))
        sent.clear()
        answers = { move(302, "/again") }
        assertEquals(ApiError.UNAVAILABLE, code(fetch(mapOf("url" to "https://a.com/"))))
        assertEquals(6, sent.size)
    }

    @Test
    fun headersAndBodiesDoNotFollowToAnotherSite() {
        val args = mapOf("url" to "https://a.com/", "method" to "post", "body" to "data", "headers" to mapOf("X-Key" to "k"))
        answers = { if (it.url == "https://a.com/") move(303, "https://b.com/") else NetResponse(200, emptyMap(), ByteArray(0)) }
        fetch(args)
        assertEquals("GET", sent[1].method)
        assertNull(sent[1].body)
        assertEquals(emptyMap<String, String>(), sent[1].headers)
        sent.clear()
        answers = { move(307, "https://b.com/") }
        assertEquals(ApiError.PERMISSION_DENIED, code(fetch(args)))
        assertEquals(1, sent.size)
    }

    @Test
    fun aPermissionSwitchedOffStopsTheNextHop() {
        var on = true
        answers = { on = false; move(302, "/next") }
        assertEquals(ApiError.PERMISSION_DENIED, code(fetch(mapOf("url" to "https://a.com/"), still = { on })))
        assertEquals(1, sent.size)
    }

    @Test
    fun badRequestsAndHugeAnswersAreRefused() {
        val url = "https://a.com/"
        for (bad in listOf(
            mapOf("url" to url, "method" to "CONNECT"),
            mapOf("url" to url, "headers" to mapOf("Host" to "evil.com")),
            mapOf("url" to url, "headers" to mapOf("X" to "a\r\nHost: evil.com")),
            mapOf("url" to url, "body" to "no body with GET"),
        )) {
            assertEquals(ApiError.INVALID_ARGUMENT, code(fetch(bad)))
        }
        answers = { NetResponse(200, emptyMap(), ByteArray(NetCalls.MAX_RESPONSE + 1)) }
        assertEquals(ApiError.UNAVAILABLE, code(fetch(mapOf("url" to url))))
    }
}
