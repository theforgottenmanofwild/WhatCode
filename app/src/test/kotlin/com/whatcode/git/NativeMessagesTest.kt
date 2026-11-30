package com.whatcode.git

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeMessagesTest {
    @Test
    fun mergeConflictListsEachFileAndIsRecognisedAsAConflict() {
        val text = NativeMessages.mergeConflict(listOf("b.txt", "a.txt"))
        assertEquals(
            "CONFLICT (content): Merge conflict in a.txt\nCONFLICT (content): Merge conflict in b.txt\n" +
                "Automatic merge failed; fix conflicts and then commit the result.",
            text,
        )
        assertTrue(GitUi.stoppedAtConflict(text))
    }

    @Test
    fun rebaseConflictIsRecognisedAsAConflict() {
        assertTrue(GitUi.stoppedAtConflict(NativeMessages.rebaseConflict(listOf("x.kt"))))
    }

    @Test
    fun localChangesNamesTheFiles() {
        val text = NativeMessages.localChanges(listOf("z.kt", "a.kt"))
        assertEquals(
            "error: Your local changes to the following files would be overwritten:\n\ta.kt\n\tz.kt\n" +
                "Commit or stash your changes, then try again.",
            text,
        )
    }

    @Test
    fun loginProblemsAskForALogin() {
        for (raw in listOf(
            "https://github.com/a/b.git: not authorized",
            "Authentication is required but no CredentialsProvider has been registered",
            "https://host/a.git: 401 Unauthorized",
        )) {
            assertTrue(raw, GitUi.needsLogin(NativeMessages.explain(raw)))
        }
    }

    @Test
    fun missingUpstreamIsExplained() {
        val text = NativeMessages.explain("No value for key branch.main.merge found in configuration")
        assertTrue(text.startsWith("There is no tracking information for the current branch."))
    }

    @Test
    fun unfinishedMergeIsExplained() {
        assertTrue(NativeMessages.explain("Cannot pull into a repository with state: MERGING").contains("not finished"))
    }

    @Test
    fun networkProblemsAreNamedAndKeepWhatTheLibrarySaid() {
        assertTrue(NativeMessages.explain("https://x.test/a.git: UnknownHostException: x.test").startsWith("Could not resolve"))
        assertTrue(NativeMessages.explain("connect failed: Connection refused").startsWith("The remote refused"))
        assertTrue(NativeMessages.explain("connect timed out: timeout").startsWith("The remote did not answer"))
    }

    @Test
    fun anythingElseIsLeftAsItWas() {
        assertEquals("something odd", NativeMessages.explain("  something odd "))
        assertEquals("Git error", NativeMessages.explain(null))
    }
}
