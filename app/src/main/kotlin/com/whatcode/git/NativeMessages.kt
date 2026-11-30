package com.whatcode.git

/**
 * Words for what the built-in git reports when a pull, fetch or push does not go through. The library says things like
 * "CONFLICTING" or "No value for key branch.main.merge"; these turn them into the sentences the rest of the app already
 * knows how to recognise (a login is asked for, a conflict is offered to be settled) and that a person can act on.
 */
object NativeMessages {
    /** A merge that stopped on [paths] with conflicts. */
    fun mergeConflict(paths: Collection<String>): String =
        paths.sorted().joinToString("\n") { "CONFLICT (content): Merge conflict in $it" } +
            "\nAutomatic merge failed; fix conflicts and then commit the result."

    /** A rebase that stopped on [paths] with conflicts. */
    fun rebaseConflict(paths: Collection<String>): String =
        paths.sorted().joinToString("\n") { "CONFLICT (content): Merge conflict in $it" } +
            "\nCould not apply a commit; fix conflicts and then continue the rebase."

    /** A merge or checkout that did not start because it would overwrite changes in [paths] that are not committed. */
    fun localChanges(paths: Collection<String>): String {
        val list = paths.sorted().joinToString("\n") { "\t$it" }
        return "error: Your local changes to the following files would be overwritten:\n$list\n" +
            "Commit or stash your changes, then try again."
    }

    /** Turns what the library said into a sentence; [raw] is returned as it was when nothing here knows it. */
    fun explain(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return "Git error"
        val m = text.lowercase()
        return when {
            "not authorized" in m || "authentication is required" in m || "no credentialsprovider" in m ||
                "401" in m && "http" in m || "invalid username or password" in m ->
                "Authentication failed: $text"
            "no value for key" in m && ".merge" in m ->
                "There is no tracking information for the current branch.\n" +
                    "Choose which remote branch it follows (Branches, then set the upstream), or push it once to make it follow one."
            "cannot pull into a repository with state" in m ->
                "A merge, rebase or similar is not finished yet. Finish it or abort it first, then pull again."
            "unknownhost" in m || "unknown host" in m || "nodename nor servname" in m || "unable to resolve" in m ->
                "Could not resolve the host name. Check the connection and the address of the remote.\n$text"
            "connection timed out" in m || "timeout" in m && "connect" in m ->
                "The remote did not answer in time. Check the connection and try again.\n$text"
            "connection refused" in m -> "The remote refused the connection.\n$text"
            else -> text
        }
    }
}
