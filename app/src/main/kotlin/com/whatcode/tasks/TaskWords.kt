package com.whatcode.tasks

/** What is said about a task. No Android here (unit tested). */
object TaskWords {

    fun problems(n: Int): String = if (n == 1) "1 problem" else "$n problems"

    fun finished(name: String, code: Int?, failure: String?, stopped: Boolean, problems: Int): String {
        val how = when {
            stopped -> "was stopped"
            failure != null -> "did not finish: $failure"
            code == 0 -> "finished"
            else -> "failed with code $code"
        }
        return "Task \"$name\" $how" + if (problems > 0) " (${problems(problems)})" else ""
    }
}
