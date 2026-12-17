package com.whatcode.plugins.runtime

import com.whatcode.plugins.InstalledPlugin
import com.whatcode.plugins.PermissionCatalog
import com.whatcode.plugins.PermissionGate
import com.whatcode.plugins.api.EditorCalls
import com.whatcode.plugins.api.EditorEvent
import com.whatcode.plugins.api.EditorSurface
import com.whatcode.plugins.api.PluginFile
import com.whatcode.plugins.api.TextSpan

/** The actions a plugin can step into before they happen, and the permission each one needs. */
enum class Hook(val key: String, val permission: String, val label: String, val before: Boolean = true) {
    SAVE("file.save", "editor.intercept", "saves"),
    EDIT("text.edit", "editor.intercept", "edits"),
    COMMAND("command.run", "app.override", "commands"),

    /** Not before an action: asked while the person types, and every answer is used (see [ProviderChain]). */
    COMPLETE("completion.request", "editor.complete", "completions", before = false),

    /** Asked when the person rests on a word; every answer is used. */
    HOVER("hover.request", "editor.complete", "explanations", before = false);

    companion object {
        fun of(key: String?): Hook? = values().firstOrNull { it.key == key }
    }
}

/** What is about to happen. */
sealed class HookSubject {
    abstract val hook: Hook

    /** The file with [file] is about to be saved. [reason] is "manual" or "autosave". */
    class Save(val file: Long, val reason: String) : HookSubject() {
        override val hook get() = Hook.SAVE
    }

    /**
     * The person is about to change [file] with an action ("paste", "cut", "replaceAll", "textTool"). [spans] is what
     * would change, or null when it cannot be told in advance (several cursors); then it can only be cancelled.
     */
    class Edit(val file: Long, val kind: String, val spans: List<TextSpan>?) : HookSubject() {
        override val hook get() = Hook.EDIT
    }

    class Run(val command: String, val title: String) : HookSubject() {
        override val hook get() = Hook.COMMAND
    }
}

/**
 * What came of it. [cancelledBy] is the name of the plugin that stopped the action, with [reason] if it gave one.
 * [spans] is set when an edit is to be made differently, [command] when another command is to run instead. The changes
 * a plugin makes to a file before it is saved are already made when this arrives.
 */
class HookOutcome(
    val cancelledBy: String? = null,
    val reason: String = "",
    val spans: List<TextSpan>? = null,
    val command: String? = null,
)

/** What one plugin's function gave back. [failed] is set when it threw. */
class HookReply(val answer: Any?, val failed: Boolean = false)

/** The screen's thread, for deadlines. Both run their block on the thread that calls the chain. */
interface HookClock {
    /** Runs [block] soon. Safe to call from any thread. */
    fun post(block: () -> Unit)

    /** Runs [block] after [ms] milliseconds; the result calls it off. */
    fun later(ms: Long, block: () -> Unit): () -> Unit
}

/** A plugin that has a function for a hook. [ask] must call its reply at most once, from any thread; null means gone. */
class HookParticipant(
    val plugin: InstalledPlugin,
    val ask: (hook: Hook, event: Map<String, Any?>, reply: (HookReply?) -> Unit) -> Unit,
) {
    val id: String get() = plugin.manifest.id
    val name: String get() = plugin.manifest.name

    /** Whether the plugin may use [permission] on a file now, without anyone having to be asked. */
    fun reaches(permission: String, active: Boolean): Boolean {
        val declared = plugin.manifest.permission(permission) ?: return false
        if (!plugin.state.enabled || !PermissionGate.granted(plugin, declared)) return false
        if (declared.risky && permission !in plugin.state.firstUse) return false
        return active || PermissionCatalog.covers(declared.def, declared.scope, "open")
    }
}

/**
 * Asks the plugins of a hook one after the other, in the order given, each with a deadline. One that does not answer
 * in time, or fails, or answers with something that cannot be understood, is passed over for this action. The first
 * that cancels ends it. A plugin sees the changes of those before it. Use it on the screen's thread. No Android here
 * (unit tested).
 */
class HookChain(
    private val clock: HookClock,
    private val logs: PluginLogs,
    private val deadlineMs: Long = DEADLINE_MS,
) {
    fun run(participants: List<HookParticipant>, subject: HookSubject, surface: EditorSurface?, done: (HookOutcome) -> Unit) {
        step(participants, 0, subject, surface, false, done)
    }

    private fun step(
        all: List<HookParticipant>,
        index: Int,
        subject: HookSubject,
        surface: EditorSurface?,
        changed: Boolean,
        done: (HookOutcome) -> Unit,
    ) {
        val who = all.getOrNull(index)
        if (who == null) {
            done(
                HookOutcome(
                    spans = if (changed) (subject as? HookSubject.Edit)?.spans else null,
                    command = if (changed) (subject as? HookSubject.Run)?.command else null,
                ),
            )
            return
        }
        val file = fileOf(subject)
        val info = file?.let { id -> surface?.files()?.firstOrNull { it.id == id } }
        val version = file?.let { surface?.version(it) }
        var over = false
        var cancelTimer: () -> Unit = {}

        fun next(now: HookSubject, different: Boolean) = step(all, index + 1, now, surface, different, done)

        cancelTimer = clock.later(deadlineMs) {
            if (over) return@later
            over = true
            log(who, LogKind.HOOK, "Passed over for this time: it did not answer the \"${subject.hook.key}\" hook in $deadlineMs ms.")
            next(subject, changed)
        }
        who.ask(subject.hook, event(who, subject, info, surface)) { reply ->
            clock.post {
                if (over) return@post
                over = true
                cancelTimer()
                val answer = if (reply == null || reply.failed) null else reply.answer as? Map<*, *>
                if (reply != null && !reply.failed && reply.answer != null && answer == null) misunderstood(who, subject.hook)
                if (answer == null || answer.isEmpty()) {
                    next(subject, changed)
                    return@post
                }
                if (answer["cancel"] == true) {
                    val reason = (answer["reason"] as? String).orEmpty().take(MAX_REASON)
                    log(who, LogKind.HOOK, "Cancelled a \"${subject.hook.key}\"" + if (reason.isEmpty()) "." else ": $reason")
                    done(HookOutcome(cancelledBy = who.name, reason = reason))
                    return@post
                }
                val other = apply(who, subject, answer, surface, version)
                if (other == null) next(subject, changed) else next(other, true)
            }
        }
    }

    private fun fileOf(subject: HookSubject): Long? = when (subject) {
        is HookSubject.Save -> subject.file
        is HookSubject.Edit -> subject.file
        is HookSubject.Run -> null
    }

    /** What the plugin is told: the text only as far as its own permission to read reaches. */
    private fun event(who: HookParticipant, subject: HookSubject, file: PluginFile?, surface: EditorSurface?): Map<String, Any?> {
        if (subject is HookSubject.Run) return mapOf("command" to subject.command, "title" to subject.title)
        if (file == null || surface == null) return emptyMap()
        val reads = who.reaches("editor.read", file.id == surface.activeId())
        val text = surface.text(file.id)
        val event = linkedMapOf<String, Any?>(
            "file" to file.ref(),
            "active" to (file.id == surface.activeId()),
            "version" to surface.version(file.id),
            "length" to (text?.length ?: 0),
        )
        if (subject is HookSubject.Save) {
            event["reason"] = subject.reason
            if (reads && text != null && text.length <= MAX_SAVE_TEXT) event["text"] = text.toString()
        } else if (subject is HookSubject.Edit) {
            event["kind"] = subject.kind
            event["edits"] = subject.spans?.map { s ->
                val span = linkedMapOf<String, Any?>("start" to s.start, "end" to s.end, "added" to s.text.length)
                if (reads && s.text.length <= EditorEvent.MAX_CHANGE_CHARS) span["text"] = s.text
                span
            }
        }
        return event
    }

    /** The subject as the answer changes it, or null when it changes nothing. */
    private fun apply(
        who: HookParticipant,
        subject: HookSubject,
        answer: Map<*, *>,
        surface: EditorSurface?,
        version: Long?,
    ): HookSubject? {
        if (subject is HookSubject.Run) {
            val command = answer["command"] as? String
            if (command == null || command.length > MAX_COMMAND) {
                misunderstood(who, subject.hook)
                return null
            }
            return HookSubject.Run(command, subject.title)
        }
        val id = fileOf(subject) ?: return null
        if (answer["edits"] == null) {
            misunderstood(who, subject.hook)
            return null
        }
        // A cut also copies, and several cursors make several changes: neither can be rewritten, only stopped.
        if (subject is HookSubject.Edit && (subject.spans == null || subject.kind == "cut")) {
            log(who, LogKind.HOOK, "Its change was left out: a cut, or an edit with several cursors, can only be cancelled.")
            return null
        }
        if (surface == null) return null
        val file = surface.files().firstOrNull { it.id == id } ?: return null
        if (file.readOnly || !who.reaches("editor.edit", id == surface.activeId())) {
            val why = if (file.readOnly) "the file is read-only" else "it does not have \"editor.edit\" for this file"
            log(who, LogKind.DENIED, "Its change before a \"${subject.hook.key}\" was left out: $why.")
            return null
        }
        if (surface.version(id) != version) {
            log(who, LogKind.HOOK, "Its change before a \"${subject.hook.key}\" was left out: the text changed while it worked.")
            return null
        }
        val length = surface.text(id)?.length ?: return null
        val spans = try {
            EditorCalls.spans(answer["edits"], length)
        } catch (e: EditorCalls.Refused) {
            log(who, LogKind.ERROR, "Its change before a \"${subject.hook.key}\" was left out: ${e.error.message}")
            return null
        }
        return when (subject) {
            is HookSubject.Save -> {
                val (anchor, head) = surface.selection(id) ?: (0 to 0)
                surface.edit(id, spans, EditorCalls.map(anchor, spans), EditorCalls.map(head, spans), who.id)
                subject
            }
            is HookSubject.Edit -> HookSubject.Edit(id, subject.kind, spans)
            is HookSubject.Run -> null
        }
    }

    private fun misunderstood(who: HookParticipant, hook: Hook) =
        log(who, LogKind.ERROR, "Its answer to the \"${hook.key}\" hook was not understood and was ignored.")

    private fun log(who: HookParticipant, kind: LogKind, text: String) =
        logs.add(who.id, kind, if (kind == LogKind.HOOK) LogLevel.INFO else LogLevel.WARN, text)

    companion object {
        /** How long each plugin has to answer. */
        const val DEADLINE_MS = 1_000L

        /** The longest text of a file that goes with a save. A longer file is saved without it. */
        const val MAX_SAVE_TEXT = 500_000

        private const val MAX_REASON = 200
        private const val MAX_COMMAND = 200
    }
}
