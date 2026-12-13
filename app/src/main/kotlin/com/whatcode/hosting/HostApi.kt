package com.whatcode.hosting

import com.whatcode.lsp.Json
import java.io.IOException
import java.net.URLEncoder

class HostRequest(val method: String, val url: String, val headers: Map<String, String>, val body: String? = null)

class HostResponse(val status: Int, val body: String)

/** Sends one request. The app's own does it over https; the tests answer by hand. */
fun interface HostHttp {
    fun send(request: HostRequest): HostResponse
}

/** [body] is the description; [sha] is the newest commit of the branch to be merged. */
data class PullRequest(
    val number: Long,
    val title: String,
    val author: String,
    val source: String,
    val target: String,
    val sha: String,
    val draft: Boolean,
    val url: String,
    val body: String,
)

enum class CiState(val words: String) { FAILED("failed"), RUNNING("running"), PASSED("passed"), SKIPPED("skipped") }

data class CiCheck(val name: String, val state: CiState, val url: String) {
    companion object {
        /** The state of all of [checks] together; null when there are none. A failure wins, then one still running. */
        fun overall(checks: List<CiCheck>): CiState? = CiState.values().firstOrNull { s -> checks.any { it.state == s } }
    }
}

/**
 * The part of a hosting service's API that the app uses. Every call blocks and throws [IOException] with words for
 * the person. The token is only ever put on requests to the service's own address. No Android here (unit tested).
 */
abstract class HostApi(protected val project: HostProject, private val http: HostHttp) {

    protected abstract val base: String
    protected abstract val headers: Map<String, String>

    abstract fun defaultBranch(): String

    /** The newest open requests, at most [PAGE]. */
    abstract fun requests(): List<PullRequest>

    abstract fun create(title: String, source: String, target: String, description: String): PullRequest

    /** What CI says about the commit [sha]. */
    abstract fun checks(sha: String): List<CiCheck>

    protected fun get(path: String): Any? = call("GET", path, null)

    protected fun post(path: String, body: Map<String, Any?>): Any? = call("POST", path, Json.write(body))

    private fun call(method: String, path: String, body: String?): Any? {
        val all = if (body == null) headers else headers + ("Content-Type" to "application/json")
        val answer = http.send(HostRequest(method, base + path, all, body))
        val parsed = try {
            Json.parse(answer.body)
        } catch (_: Json.ParseException) {
            null
        }
        if (answer.status in 200..299) return parsed ?: throw IOException("${project.provider.label} sent an unreadable answer.")
        throw HostError(answer.status, explain(answer.status, parsed))
    }

    private fun explain(status: Int, body: Any?): String {
        val name = project.provider.label
        val said = said(body)
        val words = when (status) {
            301, 302, 307, 308 -> "The project has moved. Update the address of the remote."
            401 -> "$name refused the token."
            403 -> "$name refused this. The token may lack a permission, or there were too many requests."
            404 -> "Not found, or the token cannot see this project."
            429 -> "Too many requests. Try again later."
            else -> "$name answered with error $status."
        }
        return if (said.isEmpty()) words else "$words\n$said"
    }

    /** The service's own words: GitHub and GitLab each put them in a few shapes. */
    private fun said(body: Any?): String {
        val map = body as? Map<*, *> ?: return ""
        val out = ArrayList<String>()
        fun add(v: Any?) {
            when (v) {
                is String -> out.add(v)
                is List<*> -> v.forEach(::add)
                is Map<*, *> -> {
                    val message = v["message"] as? String
                    if (message != null) out.add(message) else v.values.forEach(::add)
                }
            }
        }
        add(map["message"])
        add(map["errors"])
        add(map["error"])
        return out.distinct().joinToString("\n").take(500)
    }

    protected fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    protected fun map(v: Any?): Map<*, *> = v as? Map<*, *> ?: emptyMap<String, Any?>()

    protected fun maps(v: Any?): List<Map<*, *>> = (v as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()

    protected fun text(v: Any?): String = v as? String ?: ""

    protected fun number(v: Any?): Long = (v as? Number)?.toLong() ?: 0L

    companion object {
        const val PAGE = 50

        fun of(project: HostProject, token: String, http: HostHttp): HostApi = when (project.provider) {
            Provider.GITHUB -> GitHubApi(project, token, http)
            Provider.GITLAB -> GitLabApi(project, token, http)
        }
    }
}

/** An answer that was an error; [status] is the HTTP one. */
class HostError(val status: Int, message: String) : IOException(message)
