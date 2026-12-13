package com.whatcode.explorer

import android.app.Activity
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.BackgroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.files.Workspace
import com.whatcode.search.FileHits
import com.whatcode.ui.AppTheme

/** A file's name with its matching lines under it. Tapping the name folds or unfolds the lines. */
internal fun searchResultView(
    activity: Activity,
    palette: AppTheme.Palette,
    workspace: Workspace,
    host: SidebarHost,
    hit: FileHits,
    close: () -> Unit,
): View? {
    fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()
    val uri = workspace.uriFor(hit.id) ?: return null
    val group = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    val lines = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    val name = hit.path.substringAfterLast('/')
    val parent = hit.path.substringBeforeLast('/', "")
    val header = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(6), dp(12), dp(6))
        setBackgroundColor(palette.surface)
    }
    header.addView(
        ImageView(activity).apply { setImageDrawable(FileIcons.drawable(name, dp(22), palette.muted)) },
        LinearLayout.LayoutParams(dp(22), dp(22)).apply { setMargins(0, 0, dp(8), 0) }
    )
    header.addView(
        TextView(activity).apply {
            text = if (parent.isEmpty()) name else "$name   $parent"
            val s = SpannableString(text)
            s.setSpan(android.text.style.ForegroundColorSpan(palette.muted), name.length, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text = s
            setTextColor(palette.text)
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        },
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    )
    header.addView(TextView(activity).apply {
        text = when {
            hit.matches.isEmpty() -> "name"
            hit.nameMatch -> "name · ${hit.matches.size}"
            else -> hit.matches.size.toString()
        }
        setTextColor(palette.accent)
        textSize = 12f
        setPadding(dp(8), 0, 0, 0)
    })
    header.setOnClickListener {
        lines.visibility = if (lines.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }
    group.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(2), 0, 0) })

    if (hit.nameMatch) {
        // The name matched: a row that opens the file from its start.
        lines.addView(
            TextView(activity).apply {
                text = "File name matches"
                setTextColor(palette.muted)
                textSize = 13f
                setPadding(dp(14), dp(7), dp(12), dp(7))
                setOnClickListener {
                    close()
                    host.openFile(uri)
                }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    for (m in hit.matches) {
        val label = "${m.line}  "
        val s = SpannableString(label + m.text)
        s.setSpan(android.text.style.ForegroundColorSpan(palette.muted), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (m.textLen > 0) {
            s.setSpan(
                BackgroundColorSpan(palette.hit),
                label.length + m.textCol,
                label.length + m.textCol + m.textLen,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        lines.addView(
            TextView(activity).apply {
                text = s
                setTextColor(palette.text)
                textSize = 13f
                typeface = Typeface.MONOSPACE
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(14), dp(7), dp(12), dp(7))
                setOnClickListener {
                    close()
                    host.openFileAt(uri, m.line, m.col, m.length)
                }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }
    group.addView(lines)
    return group
}
