package com.whatcode.hosting

internal class GitHubApi(project: HostProject, token: String, http: HostHttp) : HostApi(project, http) {

    override val base = "https://api.github.com/repos/${project.path}"

    override val headers = mapOf(
        "Authorization" to "Bearer $token",
        "Accept" to "application/vnd.github+json",
        "X-GitHub-Api-Version" to "2022-11-28",
        "User-Agent" to "WhatCode",
    )

    override fun defaultBranch(): String = text(map(get(""))["default_branch"])

    override fun requests(): List<PullRequest> = maps(get("/pulls?state=open&per_page=$PAGE")).map(::read)

    override fun create(title: String, source: String, target: String, description: String): PullRequest =
        read(map(post("/pulls", mapOf("title" to title, "head" to source, "base" to target, "body" to description))))

    /** GitHub has two kinds: check runs (Actions and apps) and the older commit statuses. */
    override fun checks(sha: String): List<CiCheck> {
        val at = "/commits/${encode(sha)}"
        // Some tokens may not read check runs; the statuses can still be shown.
        var refused: HostError? = null
        val runs = try {
            maps(map(get("$at/check-runs?per_page=100"))["check_runs"]).map {
                CiCheck(text(it["name"]), runState(text(it["status"]), text(it["conclusion"])), text(it["html_url"]))
            }
        } catch (e: HostError) {
            if (e.status != 403) throw e
            refused = e
            emptyList()
        }
        val statuses = maps(map(get("$at/status?per_page=100"))["statuses"]).map {
            CiCheck(text(it["context"]), statusState(text(it["state"])), text(it["target_url"]))
        }
        if (runs.isEmpty() && statuses.isEmpty()) refused?.let { throw it }
        return runs + statuses
    }

    private fun runState(status: String, conclusion: String): CiState = when {
        status != "completed" -> CiState.RUNNING
        conclusion == "success" -> CiState.PASSED
        conclusion == "skipped" || conclusion == "neutral" -> CiState.SKIPPED
        else -> CiState.FAILED
    }

    private fun statusState(state: String): CiState = when (state) {
        "success" -> CiState.PASSED
        "pending" -> CiState.RUNNING
        else -> CiState.FAILED
    }

    private fun read(m: Map<*, *>) = PullRequest(
        number(m["number"]), text(m["title"]), text(map(m["user"])["login"]), text(map(m["head"])["ref"]),
        text(map(m["base"])["ref"]), text(map(m["head"])["sha"]), m["draft"] == true, text(m["html_url"]), text(m["body"]),
    )
}
