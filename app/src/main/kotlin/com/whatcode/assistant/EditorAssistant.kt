package com.whatcode.assistant

import android.app.Activity
import com.whatcode.ErrorLog
import com.whatcode.editor.CodeEditText
import com.whatcode.git.GitUi
import com.whatcode.lsp.Lsp
import com.whatcode.lsp.ProblemAssist
import com.whatcode.lsp.Problems
import com.whatcode.palette.Command
import java.io.File

/**
 * What the assistant does in the editor: explain the selected text, and help with a problem of the Problems list or of
 * the card under a wavy line. Each only builds the question; [AssistantRunner] shows what would be sent and asks
 * after the person presses Send.
 */
class EditorAssistant(
    private val activity: Activity,
    private val runner: AssistantRunner,
    private val host: Host,
) {
    interface Host {
        fun editor(): CodeEditText

        /** The name of the file on screen. */
        fun fileName(): String

        /** Shows the Problems list so that a tap on a problem asks about it. */
        fun pickProblem()
    }

    /** What the problem card and the Problems list use. */
    val problems = object : ProblemAssist {
        override val ready: Boolean get() = runner.enabled()
        override fun fix(problem: Problems.Listed, inThisFile: Boolean) = fixProblem(problem, inThisFile)
    }

    /** The palette's commands: none while the assistant is off. */
    fun commands(): List<Command> {
        if (!runner.enabled()) return emptyList()
        return listOf(
            Command("assistant.explain", "Assistant: explain the selection", needsEditor = true, run = ::explain),
            Command("assistant.fix", "Assistant: fix a problem", needsEditor = true) { host.pickProblem() },
        )
    }

    fun explain() {
        val editor = host.editor()
        val a = minOf(editor.selectionStart, editor.selectionEnd)
        val b = maxOf(editor.selectionStart, editor.selectionEnd)
        if (a < 0 || a == b) return GitUi.toast(activity, "Select some code first")
        runner.run(Prompts.explain(host.fileName(), editor.text.subSequence(a, b).toString(), runner.maxChars()))
    }

    private fun fixProblem(problem: Problems.Listed, inThisFile: Boolean) {
        val text = if (inThisFile) host.editor().text.toString() else readFile(problem.uri)
        if (text == null) return GitUi.toast(activity, "Open that file first, so that the lines around the problem can be read")
        val name = if (inThisFile) host.fileName() else (Lsp.pathOf(problem.uri) ?: problem.uri).substringAfterLast('/')
        runner.run(Prompts.fix(name, problem, text, runner.maxChars()))
    }

    /** The text of a file of this phone, or null when [uri] names no such file or it is too big to read here. */
    private fun readFile(uri: String): String? {
        val path = Lsp.pathOf(uri) ?: return null
        return try {
            File(path).takeIf { it.isFile && it.length() <= MAX_READ }?.readText()
        } catch (e: Exception) {
            ErrorLog.log(activity, "Reading a file for the assistant", e)
            null
        }
    }

    private companion object {
        const val MAX_READ = 2_000_000L
    }
}
