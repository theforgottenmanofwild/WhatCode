package com.whatcode.diagnostics

/**
 * Takes the secrets out of text that is about to leave the phone: private keys, tokens of the common services, web
 * addresses with a password in them, values given to a name such as password, token, secret or api key, the names of
 * people in home folder paths and in `user@host`, and any other long run of letters and digits that looks like a key.
 * It leaves more out than it needs to rather than less. No Android here (unit tested).
 */
object DiagnosticsRedactor {
    const val REMOVED = "[removed]"

    private val privateKey = Regex(
        "-----BEGIN [A-Z0-9 ]*PRIVATE KEY(?: BLOCK)?-----.*?(?:-----END [A-Z0-9 ]*PRIVATE KEY(?: BLOCK)?-----|\\z)",
        RegexOption.DOT_MATCHES_ALL,
    )

    private val urlLogin = Regex("""([A-Za-z][A-Za-z0-9+.-]*://)[^/\s]+@""")

    private val knownTokens = Regex(
        listOf(
            """gh[pousr]_[A-Za-z0-9]{20,}""",
            """github_pat_[A-Za-z0-9_]{20,}""",
            """glpat-[A-Za-z0-9_-]{10,}""",
            """(?<![A-Za-z0-9])sk-[A-Za-z0-9_-]{16,}""",
            """xox[abprs]-[A-Za-z0-9-]{10,}""",
            """npm_[A-Za-z0-9]{30,}""",
            """AKIA[0-9A-Z]{16}""",
            """AIza[0-9A-Za-z_-]{30,}""",
            """eyJ[A-Za-z0-9_-]{5,}\.[A-Za-z0-9_-]{5,}\.[A-Za-z0-9_-]*""",
        ).joinToString("|"),
    )

    private val authorization =
        Regex("""(?i)\b((?:proxy-)?authorization)(["']?\s*[:=]\s*["']?)(?:(?:bearer|basic|token)\s+)?[^\s"']+""")

    private val cookie = Regex("""(?i)\b((?:set-)?cookie)(["']?\s*:\s*)[^\r\n]+""")

    private val bearer = Regex("""(?i)\bbearer\s+[A-Za-z0-9._~+/=-]{8,}""")

    private const val SECRET_NAMES =
        "password|passwd|pwd|passphrase|passcode|secret|token|api[_-]?key|access[_-]?key|private[_-]?key|ssh[_-]?key|credential|cookie"

    private val assignment = Regex(
        """(?i)\b([A-Za-z0-9_.-]*(?:$SECRET_NAMES)[A-Za-z0-9_.-]*)(["']?\s*[:=]\s*)("[^"]*"|'[^']*'|[^\s"']+)""",
    )

    /** `SecretBox.kt:40` in a stack trace names a line of a source file, not a secret. */
    private val sourceFile = Regex("""(?i).*\.(?:kt|java|go)$""")
    private val lineNumber = Regex("""\d+\)?[,:]?""")

    private val flag = Regex("""(?i)(--?(?:password|passwd|passphrase|token|secret|api-?key)(?:=|\s+))\S+""")

    private val homePath = Regex("""(?<!/files)(/home/|/Users/)([^/\s:"']+)""")
    private val windowsHome = Regex("""(?i)([A-Z]:\\Users\\)([^\\\r\n"':]+)""")

    private val userAtHost = Regex("""(?<![\w.$@+/-])([A-Za-z0-9_][A-Za-z0-9_.+-]{0,63})@([A-Za-z0-9][A-Za-z0-9.-]*)""")
    private val hashSuffix = Regex("""[0-9a-f]{4,10}""")

    private val opaque = Regex("""(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{40,}(?![A-Za-z0-9_-])""")

    fun clean(text: String): String {
        var s = text
        s = privateKey.replace(s, "[private key removed]")
        s = urlLogin.replace(s) { it.groupValues[1] + "$REMOVED@" }
        s = knownTokens.replace(s, REMOVED)
        s = authorization.replace(s) { it.groupValues[1] + it.groupValues[2] + REMOVED }
        s = bearer.replace(s, "Bearer $REMOVED")
        s = cookie.replace(s) { it.groupValues[1] + it.groupValues[2] + REMOVED }
        s = assignment.replace(s) {
            val (name, separator, value) = it.destructured
            if (sourceFile.matches(name) && lineNumber.matches(value)) it.value else name + separator + REMOVED
        }
        s = flag.replace(s) { it.groupValues[1] + REMOVED }
        s = homePath.replace(s) { it.groupValues[1] + "<user>" }
        s = windowsHome.replace(s) { it.groupValues[1] + "<user>" }
        s = userAtHost.replace(s) { if (hashSuffix.matches(it.groupValues[2])) it.value else "<user>@" + it.groupValues[2] }
        s = opaque.replace(s) { m -> if (m.value.any { it.isDigit() } && m.value.any { it.isLetter() }) REMOVED else m.value }
        return s
    }
}
