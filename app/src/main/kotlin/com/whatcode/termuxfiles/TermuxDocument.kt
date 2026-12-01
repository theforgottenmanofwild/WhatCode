package com.whatcode.termuxfiles

import com.whatcode.files.TextEncoding
import com.whatcode.terminal.FsFailure
import com.whatcode.terminal.FsFileBytes

/**
 * How a file read from Termux is turned into text for a tab, and back into bytes when it is saved. No Android here
 * (unit tested). The rule behind all of it: a file is only offered for editing when saving it again would write back
 * exactly what was read, so nothing is lost without the person knowing.
 */
object TermuxDocument {

    /**
     * Where a tab's text came from: the file at [path] in Termux, which had been last changed at [modified] when it was
     * read or last saved. A save checks the file against that time before it replaces it.
     */
    open class Ref(val path: String, val modified: Long)

    /** What a file read from Termux becomes. */
    sealed class Opened {
        /** Text that can be edited and saved back; [spec] is the encoding it was read in and is written in again. */
        class Editable(val text: String, val spec: TextEncoding.Spec, val invalidUtf8: Boolean) : Opened()

        /** Text that is only shown: [shown] of [size] bytes were read, or the file would not come back the same. */
        class ReadOnly(val text: String, val reason: Reason, val shown: Long, val size: Long) : Opened()

        /** Not text. */
        object Binary : Opened()
    }

    enum class Reason {
        /** Only the start of the file was read; saving would cut the rest off. */
        PARTIAL,

        /** Some bytes have no character in the encoding that was found, so saving would change them. */
        NOT_EXACT,
    }

    fun open(file: FsFileBytes): Opened {
        val data = file.data
        if (TermuxPaths.looksBinary(data)) return Opened.Binary
        if (!file.complete) {
            return Opened.ReadOnly(TermuxPaths.text(data, false), Reason.PARTIAL, data.size.toLong(), file.size)
        }
        val decoded = TextEncoding.detectAndDecode(data)
        val back = encode(decoded.text, decoded.spec)
        if (back == null || !back.contentEquals(data)) {
            return Opened.ReadOnly(decoded.text, Reason.NOT_EXACT, data.size.toLong(), file.size)
        }
        return Opened.Editable(decoded.text, decoded.spec, decoded.invalidUtf8)
    }

    /** [text] as the bytes to save in [spec], or null when a character of it has no place in that encoding. */
    fun encode(text: String, spec: TextEncoding.Spec): ByteArray? =
        if (TextEncoding.canEncodeExactly(text, spec)) TextEncoding.encode(text, spec) else null

    /** What a failed save asks of the person. */
    enum class SaveAdvice {
        /** The file is different now: keep what is in Termux, replace it, or save somewhere else. */
        CHANGED,

        /** The connection dropped at the end, so the file may or may not have been replaced. */
        UNSURE,

        /** Nothing was written; the words of the failure are enough. */
        PLAIN,
    }

    fun advice(failure: FsFailure): SaveAdvice = when (failure.code) {
        "changed" -> SaveAdvice.CHANGED
        "unsure" -> SaveAdvice.UNSURE
        else -> SaveAdvice.PLAIN
    }

    /** The file name of [path], for a tab. */
    fun nameOf(path: String): String = path.trimEnd('/').substringAfterLast('/').ifEmpty { path }
}
