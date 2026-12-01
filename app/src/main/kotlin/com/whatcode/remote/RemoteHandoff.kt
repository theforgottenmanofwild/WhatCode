package com.whatcode.remote

import com.whatcode.files.TextEncoding

/** What the Remote files screen hands to the editor when it closes: a file to open, or a shell to start. One thing at a time. */
object RemoteHandoff {
    class OpenFile(val ref: RemoteDocument.Ref, val text: String, val spec: TextEncoding.Spec)

    @Volatile var file: OpenFile? = null
    @Volatile var shellFor: String? = null

    fun takeFile(): OpenFile? = file.also { file = null }
    fun takeShell(): String? = shellFor.also { shellFor = null }
}
