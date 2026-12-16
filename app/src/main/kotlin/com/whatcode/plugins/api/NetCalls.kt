package com.whatcode.plugins.api

import java.io.IOException
import java.net.URI
import java.net.URL

class NetRequest(val url: String, val method: String, val headers: Map<String, String>, val body: ByteArray?)

class NetResponse(val status: Int, val headers: Map<String, String>, val body: ByteArray)

/** Makes one request without following redirects. Header names of the answer are in lower case. */
fun interface NetTransport {
    fun send(request: NetRequest, maxBytes: Int): NetResponse
}

/**
 * `whatcode.net.fetch`: https only, and only to the sites the manifest lists. Redirects are followed here, one at a
 * time, and each new address is checked like the first. No Android here (unit tested).
 */
object NetCalls {

    const val MAX_RESPONSE = 1024 * 1024
    const val MAX_BODY = 900_000
    private const val MAX_URL = 4_000
    private const val MAX_HEADERS = 30
    private const val MAX_HEADER = 4_000
    private const val MAX_REDIRECTS = 5

    private val METHODS = setOf("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE")
    private val REDIRECTS = setOf(301, 302, 303, 307, 308)
    private val TOKEN = Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]{1,80}")

    /** Headers that say where a request goes or how it is carried, which are the app's to set. */
    private val OURS = setOf("host", "content-length", "connection", "transfer-encoding", "upgrade", "accept-encoding", "te", "trailer", "expect")

    private class Bad(message: String) : Exception(message)
    private class Denied(message: String) : Exception(message)

    /** [allowed] says whether a host is listed; [stillAllowed] whether the permission is in force, asked before each request. */
    fun run(args: Any?, allowed: (String) -> Boolean, stillAllowed: () -> Boolean, transport: NetTransport): ApiResult = try {
        val map = args as? Map<*, *> ?: emptyMap<Any, Any?>()
        var at = address(map["url"] as? String ?: throw Bad("\"url\" must be text."))
        var method = ((map["method"] ?: "GET") as? String)?.uppercase()
        if (method == null || method !in METHODS) throw Bad("\"method\" is one of ${METHODS.joinToString(", ")}.")
        var headers = headers(map["headers"])
        var body = map["body"]?.let {
            val text = it as? String ?: throw Bad("\"body\" must be text.")
            if (text.length > MAX_BODY) throw Bad("\"body\" is limited to $MAX_BODY characters.")
            if (method == "GET" || method == "HEAD") throw Bad("A $method request has no body.")
            text.toByteArray(Charsets.UTF_8)
        }
        var redirects = 0
        var result: ApiResult? = null
        while (result == null) {
            val host = at.host.lowercase()
            if (!allowed(host)) throw Denied("The plugin did not ask to connect to $host.")
            if (!stillAllowed()) throw Denied("The permission \"net.fetch\" is no longer in force.")
            val response = transport.send(NetRequest(at.toASCIIString(), method!!, headers, body), MAX_RESPONSE)
            val location = response.headers["location"]
            if (response.status in REDIRECTS && location != null) {
                if (++redirects > MAX_REDIRECTS) throw IOException("The address moved too many times.")
                val next = address(runCatching { at.resolve(location).toString() }.getOrElse { throw Bad("The address moved somewhere unreadable.") })
                val elsewhere = !next.host.equals(at.host, ignoreCase = true) || port(next) != port(at)
                if (response.status == 303 && method != "HEAD" || response.status in 301..302 && method == "POST") {
                    method = "GET"
                    body = null
                    headers = headers.filterKeys { !it.equals("content-type", ignoreCase = true) }
                }
                if (elsewhere) {
                    // What was meant for one site, keys included, is not handed to another.
                    if (body != null) throw Denied("The address moved to another site, and the body is not sent there.")
                    headers = emptyMap()
                }
                at = next
            } else {
                if (response.body.size > MAX_RESPONSE) throw IOException("The answer is too large.")
                result = ApiResult.Ok(
                    mapOf(
                        "status" to response.status.toLong(),
                        "headers" to response.headers,
                        "text" to String(response.body, Charsets.UTF_8),
                        "url" to at.toASCIIString(),
                    ),
                )
            }
        }
        result
    } catch (e: Bad) {
        ApiResult.invalid(e.message.orEmpty())
    } catch (e: Denied) {
        ApiResult.denied("net.fetch", e.message.orEmpty())
    } catch (e: IOException) {
        ApiResult.Err(ApiError.UNAVAILABLE, "The request failed: ${e.message ?: e.javaClass.simpleName}")
    } catch (e: RuntimeException) {
        ApiResult.Err(ApiError.INTERNAL, "WhatCode could not do that (${e.javaClass.simpleName}).")
    }

    private fun port(uri: URI) = if (uri.port == -1) 443 else uri.port

    /** An https address whose host is read the same way by the check and by the connection. */
    private fun address(url: String): URI {
        if (url.length > MAX_URL) throw Bad("The address is too long.")
        val uri = runCatching { URI(url) }.getOrNull()
        val host = uri?.host
        if (uri == null || host.isNullOrEmpty() || !uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null) {
            throw Bad("Only plain https addresses are used.")
        }
        val connects = runCatching { URL(uri.toASCIIString()).host }.getOrNull()
        if (!host.equals(connects, ignoreCase = true)) throw Bad("The address is not understood.")
        return uri
    }

    private fun headers(value: Any?): Map<String, String> {
        if (value == null) return emptyMap()
        val map = value as? Map<*, *> ?: throw Bad("\"headers\" must be an object of texts.")
        if (map.size > MAX_HEADERS) throw Bad("At most $MAX_HEADERS headers are sent.")
        return map.entries.associate { (k, v) ->
            val name = (k as? String)?.takeIf { TOKEN.matches(it) } ?: throw Bad("A header's name is not understood.")
            if (name.lowercase() in OURS || name.lowercase().startsWith("proxy-")) throw Bad("The header \"$name\" cannot be set.")
            val text = v as? String ?: throw Bad("The header \"$name\" must be text.")
            if (text.length > MAX_HEADER || text.any { it < ' ' && it != '\t' || it == '\u007F' }) throw Bad("The header \"$name\" cannot be sent.")
            name to text
        }
    }
}
