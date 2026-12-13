package com.whatcode.hosting

internal class GitLabApi(project: HostProject, token: String, http: HostHttp) : HostApi(project, http) {

    override val base = "https://${project.host}/api/v4/projects/${encode(project.path)}"

    override val headers = mapOf("PRIVATE-TOKEN" to token, "User-Agent" to "WhatCode")

    override fun defaultBranch(): String = text(map(get(""))["default_branch"])

    override fun requests(): List<PullRequest> = maps(get("/merge_requests?state=opened&per_page=$PAGE")).map(::read)

    override fun create(title: String, source: String, target: String, description: String): PullRequest {
        val body = mapOf("title" to title, "source_branch" to source, "target_branch" to target, "description" to description)
        return read(map(post("/merge_requests", body)))
    }

    override fun checks(sha: String): List<CiCheck> =
        maps(get("/repository/commits/${encode(sha)}/statuses?per_page=100")).map {
            CiCheck(text(it["name"]), state(text(it["status"]), it["allow_failure"] == true), text(it["target_url"]))
        }

    private fun state(status: String, mayFail: Boolean): CiState = when (status) {
        "success" -> CiState.PASSED
        "failed", "canceled" -> if (mayFail) CiState.SKIPPED else CiState.FAILED
        "skipped", "manual" -> CiState.SKIPPED
        else -> CiState.RUNNING
    }

    private fun read(m: Map<*, *>) = PullRequest(
        number(m["iid"]), text(m["title"]), text(map(m["author"])["username"]), text(m["source_branch"]),
        text(m["target_branch"]), text(m["sha"]), m["draft"] == true, text(m["web_url"]), text(m["description"]),
    )
}
