package com.whatcode.remote

import com.whatcode.files.FolderSource
import com.whatcode.files.TextEncoding

/** What the Remote files screen hands to the editor when it closes: a file to open, a shell to start, or a folder to open. One thing at a time. */
object RemoteHandoff {
    class OpenFile(val ref: RemoteDocument.Ref, val text: String, val spec: TextEncoding.Spec)

    @Volatile var file: OpenFile? = null
    @Volatile var shellFor: String? = null
    @Volatile var folder: FolderSource.Remote? = null

    fun takeFile(): OpenFile? = file.also { file = null }
    fun takeShell(): String? = shellFor.also { shellFor = null }
    fun takeFolder(): FolderSource.Remote? = folder.also { folder = null }
}
