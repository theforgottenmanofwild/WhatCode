package com.whatcode.hosting

/** The two hosting services, with what each calls a request to merge a branch. */
enum class Provider(val label: String, val request: String, val requests: String) {
    GITHUB("GitHub", "pull request", "Pull requests"),
    GITLAB("GitLab", "merge request", "Merge requests"),
}

/**
 * A project on a hosting service: [host] is where its API is (for GitLab, with the port when it has one) and [path]
 * is `owner/name`, with GitLab's subgroups. No Android here (unit tested).
 */
data class HostProject(val provider: Provider, val host: String, val path: String) {

    companion object {
        const val GITLAB_DEFAULT = "gitlab.com"

        private val HOST = Regex("""[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?(?::\d{1,5})?""")
        private val SEGMENT = Regex("""[A-Za-z0-9_.-]+""")
        private val SCP = Regex("""(?:[^@/:]+@)?([^/:]+):(.+)""")

        fun isHost(text: String): Boolean = HOST.matches(text)

        /**
         * The project a git remote's address points at, or null when it is not on GitHub or on [gitlabHost]. An SSH
         * address has its own port, so only the name of the host is compared for those.
         */
        fun parse(url: String, gitlabHost: String): HostProject? {
            val text = url.trim()
            val web = text.startsWith("https://") || text.startsWith("http://")
            val authority: String
            val path: String
            when {
                web || text.startsWith("ssh://") -> {
                    val rest = text.substringAfter("://")
                    authority = rest.substringBefore('/').substringAfterLast('@')
                    path = rest.substringAfter('/', "")
                }
                "://" in text -> return null
                else -> {
                    val scp = SCP.matchEntire(text) ?: return null
                    authority = scp.groupValues[1]
                    path = scp.groupValues[2]
                }
            }
            val parts = path.trim('/').removeSuffix(".git").split('/')
            if (parts.size < 2 || parts.any { !SEGMENT.matches(it) || it == "." || it == ".." }) return null
            val name = authority.substringBefore(':').lowercase()
            if (name == "github.com" || name == "ssh.github.com") {
                return if (parts.size == 2) HostProject(Provider.GITHUB, "github.com", parts.joinToString("/")) else null
            }
            val wanted = gitlabHost.lowercase()
            val same = if (web) authority.lowercase() == wanted else name == wanted.substringBefore(':')
            return if (same) HostProject(Provider.GITLAB, wanted, parts.joinToString("/")) else null
        }
    }
}
