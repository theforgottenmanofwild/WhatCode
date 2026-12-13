package com.whatcode.assistant

import com.whatcode.hosting.HostHttp
import com.whatcode.hosting.HostRequest
import java.io.IOException

/**
 * Sends one prepared request to the service the person chose and reads the answer. It does nothing at all, and sends
 * nothing, while the assistant is off or not set up. The key is put only on the request to the saved address. No
 * Android here (unit tested).
 */
class AssistantClient(private val settings: AssistantSettings, private val http: HostHttp) {

    /** Blocks until the answer comes. Throws [IOException] with words for the person. */
    fun ask(prepared: Prepared): Answer {
        settings.missing()?.let { throw IOException(it) }
        val endpoint = settings.endpoint ?: throw IOException("The address is not set.")
        val key = settings.key() ?: throw IOException("The key is not set.")
        val headers = mapOf(
            "Authorization" to "Bearer $key",
            "Content-Type" to "application/json",
            "Accept" to "application/json",
            "User-Agent" to "WhatCode",
        )
        val body = Chat.body(settings.model, prepared.messages)
        return Chat.parse(http.send(HostRequest("POST", endpoint.chatUrl, headers, body)))
    }
}
