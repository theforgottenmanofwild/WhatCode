package com.whatcode.assistant

import com.whatcode.hosting.HostResponse
import com.whatcode.lsp.Json
import java.io.IOException

class ChatMessage(val role: String, val content: String)

/** What the service answered. [cut] is true when it stopped because it ran out of room, so the text may end early. */
class Answer(val text: String, val cut: Boolean)

/** The chat completion format that most services accept: how a request is written and how an answer is read. No Android here (unit tested). */
object Chat {

    /** The body of a request. Only the model and the messages are sent: nothing about the phone, the person or the app. */
    fun body(model: String, messages: List<ChatMessage>): String = Json.write(
        mapOf(
            "model" to model,
            "messages" to messages.map { mapOf("role" to it.role, "content" to it.content) },
            "stream" to false,
        ),
    )

    /** The answer in [response], or an [IOException] with words for the person. */
    fun parse(response: HostResponse): Answer {
        val parsed = try {
            Json.parse(response.body)
        } catch (_: Json.ParseException) {
            null
        }
        if (response.status !in 200..299) throw IOException(explain(response.status, parsed))
        val choice = ((parsed as? Map<*, *>)?.get("choices") as? List<*>)?.firstOrNull() as? Map<*, *>
            ?: throw IOException("The service sent an answer that could not be read.")
        val text = textOf((choice["message"] as? Map<*, *>)?.get("content")).trim()
        if (text.isEmpty()) throw IOException("The service sent an empty answer.")
        return Answer(text, choice["finish_reason"] == "length")
    }

    /** The content is a text, or on some services a list of parts that carry text. */
    private fun textOf(content: Any?): String = when (content) {
        is String -> content
        is List<*> -> content.filterIsInstance<Map<*, *>>().joinToString("") { it["text"] as? String ?: "" }
        else -> ""
    }

    private fun explain(status: Int, body: Any?): String {
        val words = when (status) {
            301, 302, 307, 308 -> "The address has moved. Check it in the assistant's settings."
            400 -> "The service did not accept the request."
            401 -> "The service refused the key."
            403 -> "The service refused this. The key may lack a permission."
            404 -> "Not found. Check the address and the name of the model."
            413 -> "The text was too long for the service. Lower the most text sent in the settings."
            429 -> "Too many requests, or the quota is used up. Try again later."
            in 500..599 -> "The service had a problem (error $status). Try again later."
            else -> "The service answered with error $status."
        }
        val said = said(body)
        return if (said.isEmpty()) words else "$words\n$said"
    }

    /** The service's own words: an `error` that is a text or has a `message`. */
    private fun said(body: Any?): String {
        val map = body as? Map<*, *> ?: return ""
        val error = map["error"]
        val text = when (error) {
            is String -> error
            is Map<*, *> -> error["message"] as? String ?: ""
            else -> map["message"] as? String ?: ""
        }
        return text.trim().take(500)
    }
}
