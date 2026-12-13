package com.whatcode.remote

import com.whatcode.run.ShellQuote

/**
 * The words sent to a server over SSH: the command that starts a language server in a project folder, the check that
 * its program is there, and what a terminal tab on the server types to go to the open folder. The server's own login
 * shell runs them, so the path set in its profile (a Node, Go or Python installed for the user) is the one that counts.
 * No Android here (unit tested).
 */
object RemoteLaunch {

    /** What to run for a server: the typed [override] when there is one, else the usual [launch] command. */
    fun program(launch: List<String>, override: String): String =
        override.trim().ifEmpty { launch.joinToString(" ") { ShellQuote.word(it) } }

    /**
     * The command of an exec channel that goes to [root] and runs [program] there, speaking on standard input and
     * output. A plain program replaces the shell ([replace]), so closing the channel ends the server itself; a command
     * with shell words in it cannot (`exec NAME=value program` is an error) and runs under the shell.
     */
    fun execCommand(root: String, program: String, replace: Boolean = true): String =
        loginShell(ShellQuote.word("cd " + ShellQuote.word(root) + " && " + (if (replace) "exec " else "") + program))

    /** The command that says whether [word] can be found on the login path of the server (it ends with 0 when it can). */
    fun lookupCommand(word: String): String = loginShell(ShellQuote.word("command -v " + ShellQuote.word(word)))

    private fun loginShell(script: String) = "exec \"\${SHELL:-/bin/sh}\" -lc $script"

    /**
     * The program a [program] starts, to look for before starting it; null when the command is more than a program and
     * its arguments (it has a variable, a pipe, quotes or the like), where looking would mean guessing.
     */
    fun programWord(launch: List<String>, override: String): String? {
        val t = override.trim()
        if (t.isEmpty()) return launch.firstOrNull()
        if (t.any { it in ";&|<>()`\$" }) return null
        val word = t.split(Regex("\\s+")).first()
        return word.takeIf { w -> w.isNotEmpty() && w.none { it in "\"'\\{}*?!#~=" } }
    }

    /** The sentence for a program that is not on the server. */
    fun missing(word: String, connectionName: String): String =
        "$word is not installed on $connectionName, or is not on its login path. Install it there, " +
            "or type its command in Settings > Tools > Remote connections > Language servers on a server."

    /** What a terminal tab on the server types, after the shell has started, to go to [folder]; null when the path cannot be typed safely. */
    fun enterFolder(folder: String): ByteArray? {
        if (folder.isEmpty() || folder.any { it < ' ' || it == '\u007f' }) return null
        return ("cd " + ShellQuote.word(folder) + "\r").toByteArray(Charsets.UTF_8)
    }
}
