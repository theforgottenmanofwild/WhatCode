package com.whatcode.plugins.web

import com.whatcode.plugins.api.NetRequest
import com.whatcode.plugins.api.NetResponse
import com.whatcode.plugins.api.NetTransport
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The requests of `whatcode.net.fetch` over the network. Redirects are left to the caller, and no cookies are kept. */
object HttpsNet : NetTransport {

    private const val TOTAL_MS = 60_000L

    override fun send(request: NetRequest, maxBytes: Int): NetResponse {
        if (!request.url.startsWith("https://", ignoreCase = true)) throw IOException("Only https addresses are used.")
        val started = System.currentTimeMillis()
        val c = URL(request.url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.requestMethod = request.method
            c.setRequestProperty("User-Agent", "WhatCode-plugins")
            for ((name, value) in request.headers) c.setRequestProperty(name, value)
            request.body?.let { body ->
                c.doOutput = true
                c.outputStream.use { it.write(body) }
            }
            val status = c.responseCode
            val headers = c.headerFields.entries
                .filter { it.key != null }
                .associate { it.key.lowercase() to it.value.joinToString(", ") }
            val out = ByteArrayOutputStream()
            val stream = if (status >= 400) c.errorStream else c.inputStream
            stream?.use { input ->
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    if (out.size() + n > maxBytes) throw IOException("The answer is too large.")
                    if (System.currentTimeMillis() - started > TOTAL_MS) throw IOException("The answer took too long.")
                    out.write(chunk, 0, n)
                }
            }
            return NetResponse(status, headers, out.toByteArray())
        } finally {
            c.disconnect()
        }
    }
}
