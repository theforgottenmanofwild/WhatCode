package com.whatcode.run

/** Quoting for the shell that runs in the terminal. No Android here (unit tested). */
object ShellQuote {
    /** [text] as one word for bash: inside single quotes, with each single quote written as '\''. */
    fun word(text: String): String = "'" + text.replace("'", "'\\''") + "'"

    /** A path that is safe to put after a command: a name that starts with a dash gets "./" in front. */
    fun relative(name: String): String = word(if (name.startsWith("-")) "./$name" else name)

    /** The command as one line to type: line breaks become spaces, so one Enter runs it. */
    fun oneLine(command: String): String = command.replace(Regex("[\r\n]+"), " ").trim()
}
