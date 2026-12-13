package com.whatcode.accessibility

import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import com.whatcode.R
import com.whatcode.editor.BreakpointGutter
import com.whatcode.editor.CodeEditText

/**
 * Tells a screen reader where the cursor is, and offers what a tap in the gutter does as actions, since the line
 * numbers are drawn and cannot be focused on their own. The editor's own text is read as for any text box.
 */
internal object EditorAccessibility {

    fun install(editor: CodeEditText) {
        editor.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                val line = line(editor)
                info.hintText = AccessibilityText.editor(
                    "", line, line in editor.breakpoints.lines, line == editor.breakpoints.stopped,
                )
                if (editor.breakpoints.onTap != null) add(info, R.id.accessibility_breakpoint, "Set or remove a breakpoint on this line")
                add(info, R.id.accessibility_bookmark, "Set or remove a bookmark on this line")
                add(info, R.id.accessibility_fold, "Fold or unfold this block")
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                when (action) {
                    R.id.accessibility_breakpoint -> {
                        val tap = editor.breakpoints.onTap ?: return false
                        val line = line(editor)
                        val had = line in editor.breakpoints.lines
                        tap(line)
                        host.announceForAccessibility(if (had) "Breakpoint removed" else "Breakpoint set")
                    }
                    R.id.accessibility_bookmark -> {
                        val added = editor.toggleBookmark() ?: return false
                        host.announceForAccessibility(if (added) "Bookmark set" else "Bookmark removed")
                    }
                    R.id.accessibility_fold -> return editor.toggleFoldAtCursor()
                    else -> return super.performAccessibilityAction(host, action, args)
                }
                return true
            }
        }
    }

    private fun line(editor: CodeEditText) = BreakpointGutter.lineAt(editor.text, editor.selectionEnd.coerceAtLeast(0))

    private fun add(info: AccessibilityNodeInfo, id: Int, label: String) =
        info.addAction(AccessibilityNodeInfo.AccessibilityAction(id, label))
}
