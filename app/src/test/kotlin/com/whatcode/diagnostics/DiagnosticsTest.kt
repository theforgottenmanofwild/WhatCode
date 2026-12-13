package com.whatcode.diagnostics

import com.whatcode.files.TempFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsTest {

    private fun clean(s: String) = DiagnosticsRedactor.clean(s)

    private fun assertGone(secret: String, text: String) {
        val out = clean(text)
        assertFalse("still has $secret in: $out", out.contains(secret))
    }

    @Test
    fun tokensOfTheCommonServicesGoAnywhereInTheText() {
        assertGone("ghp_abcdefghijklmnopqrstuvwxyz0123456789", "push failed with ghp_abcdefghijklmnopqrstuvwxyz0123456789 today")
        assertGone("github_pat_11ABCDEFG0123456789_abcdefghijklmnop", "token github_pat_11ABCDEFG0123456789_abcdefghijklmnop.")
        assertGone("glpat-AbCdEf1234567890xyz", "glpat-AbCdEf1234567890xyz")
        assertGone("sk-ant-api03-AbCdEfGhIjKlMnOp", "key sk-ant-api03-AbCdEfGhIjKlMnOp rejected")
        // Made up, and put together here so that a secret scanner does not take it for a real one.
        val accessKeyId = "AKIA" + "ABCDEFGHIJKLMNOP"
        assertGone(accessKeyId, accessKeyId)
        assertGone("eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abc123", "jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abc123")
    }

    @Test
    fun aPrivateKeyIsRemovedWholeEvenWhenItIsCutShort() {
        val whole = "before\n-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXk\nAAAAB3NzaC1\n-----END OPENSSH PRIVATE KEY-----\nafter"
        assertEquals("before\n[private key removed]\nafter", clean(whole))
        val cut = "before\n-----BEGIN RSA PRIVATE KEY-----\nMIIEowIBAAKCAQEA"
        assertEquals("before\n[private key removed]", clean(cut))
    }

    @Test
    fun aPasswordInAWebAddressIsRemoved() {
        assertEquals("https://[removed]@github.com/a/b.git", clean("https://user:hunter2@github.com/a/b.git"))
        assertEquals("https://[removed]@github.com/a/b.git", clean("https://ghx@github.com/a/b.git"))
        assertEquals("https://github.com/a/b@v1", clean("https://github.com/a/b@v1"))
    }

    @Test
    fun valuesGivenToSecretNamesAreRemoved() {
        assertEquals("password=[removed]", clean("password=hunter2"))
        assertEquals("\"password\": [removed]", clean("\"password\": \"hunter2\""))
        assertEquals("API_KEY: [removed]", clean("API_KEY: abc123"))
        assertEquals("export GITHUB_TOKEN=[removed]", clean("export GITHUB_TOKEN=abc"))
        assertEquals("Authorization: [removed]", clean("Authorization: Bearer abcdefgh12345678"))
        assertEquals("sent Bearer [removed] to host", clean("sent Bearer abcdefgh12345678 to host"))
        assertEquals("run --password [removed] now", clean("run --password hunter2 now"))
        assertEquals("--token=[removed]", clean("--token=abc"))
    }

    @Test
    fun peopleNamesInPathsAndAddressesAreRemoved() {
        assertEquals("/home/<user>/proj", clean("/home/alice/proj"))
        assertEquals("/Users/<user>/Library", clean("/Users/bob/Library"))
        assertEquals("C:\\Users\\<user>\\Desktop", clean("C:\\Users\\Carol\\Desktop"))
        assertEquals("connect <user>@example.com failed", clean("connect alice@example.com failed"))
        assertEquals("<user>@192.168.1.5", clean("pi@192.168.1.5"))
    }

    @Test
    fun aLongRunOfLettersAndDigitsIsRemoved() {
        val key = "a1B2c3D4e5".repeat(4)
        assertGone(key, "found $key here")
    }

    @Test
    fun awkwardFormsAreRemovedToo() {
        assertEquals("https://[removed]@host/a", clean("https://user:p@ss@host/a"))
        assertGone("dXNlcjpwYXNz", "\"Authorization\": \"Basic dXNlcjpwYXNz\"")
        assertEquals("Cookie: [removed]", clean("Cookie: a=1; session=zzz"))
        assertGone("tail", "password=head,tail;more")
        assertGone("first", "mail first+tag@example.com")
        assertGone("Smith", "C:\\Users\\John Smith\\x")
    }

    @Test
    fun aPrivateKeyCannotSurviveByBeingCutOffFromItsFirstLine() {
        val key = "-----BEGIN PRIVATE KEY-----\n" + "keyline+abc/def\n".repeat(5000) + "-----END PRIVATE KEY-----\n"
        val report = DiagnosticsReport.build("now", emptyList(), null, null, key + "after")
        assertFalse(report.contains("keyline"))
        assertTrue(report.contains("after"))
    }

    @Test
    fun ordinaryTextAndTracesAreLeftAlone() {
        val keep = listOf(
            "java.lang.IllegalStateException: broken at MainActivity.kt:42",
            "at com.whatcode.files.Workspace.open(Workspace.kt:77)",
            "at com.whatcode.remote.SecretBox.open(SecretBox.kt:40)",
            "at com.whatcode.lsp.SemanticTokens.apply(SemanticTokens.kt:12)",
            "task-abcdefghijklmnopqrstu finished",
            "Object@1a2b3c4d was null",
            "/data/data/com.termux/files/home/projects/WhatCode",
            "/data/user/0/com.whatcode/files/error_log.txt",
            "/storage/emulated/0/Documents/a.txt",
            "keyboardType=1 monkey",
            "the token expired yesterday",
            "Alpine: 3.20.3",
            "https://example.com/path/to/page",
        )
        for (line in keep) assertEquals(line, clean(line))
    }

    @Test
    fun cleaningTwiceChangesNothingMore() {
        val text = "password=x /home/al/x https://u:p@h/ ghp_abcdefghijklmnopqrstuvwxyz0123 pi@host sk-abcdefghijklmnopqrstu"
        assertEquals(clean(text), clean(clean(text)))
    }

    @Test
    fun theReportHoldsThePhoneTheEnvironmentCheckAndTheErrorLogWithoutSecrets() {
        val report = DiagnosticsReport.build(
            madeAt = "2026-12-13 10:00",
            facts = listOf("Device" to "Acme Phone", "App" to "0.0.9"),
            environmentCheck = "[PASS] proot starts\n[FAIL] apk update\n       token=abc123 in /home/alice/x",
            environmentCheckAt = "2026-12-12 09:00",
            errorLog = "[Sharing] java.io.IOException at /home/alice/y\nAuthorization: Bearer abcdefgh12345678",
        )
        assertTrue(report.contains("Device: Acme Phone"))
        assertTrue(report.contains("[FAIL] apk update"))
        assertTrue(report.contains("Run 2026-12-12 09:00"))
        assertTrue(report.contains("java.io.IOException"))
        for (secret in listOf("abc123", "alice", "abcdefgh12345678")) assertFalse(secret, report.contains(secret))
    }

    @Test
    fun theReportSaysWhenThereIsNothingToShow() {
        val report = DiagnosticsReport.build("now", emptyList(), null, null, "  ")
        assertTrue(report.contains("Not run yet"))
        assertTrue(report.contains("Nothing was written down."))
    }

    @Test
    fun aLongErrorLogKeepsItsEndFromTheStartOfALine() {
        val line = "[x] failure number %05d ".padEnd(60, '.') + "\n"
        val log = (0 until 2000).joinToString("") { line.format(it) }
        val part = DiagnosticsReport.lastPart(log)
        assertTrue(part.startsWith("(earlier entries left out)\n[x] failure number "))
        assertTrue(part.length <= DiagnosticsReport.ERROR_LOG_LIMIT + 40)
        assertTrue(part.contains("failure number 01999"))
        assertEquals(log.take(100), DiagnosticsReport.lastPart(log.take(100)))
    }

    @Test
    fun theLastEnvironmentCheckIsKeptInAFile() {
        val temp = TempFolder()
        val dir = temp.root
        val store = LastEnvCheck(java.io.File(dir, "env/last.txt"))
        assertNull(store.read())
        store.save("[PASS] a\n[FAIL] b", 1234L)
        assertEquals(1234L to "[PASS] a\n[FAIL] b", store.read())
        temp.delete()
    }
}
