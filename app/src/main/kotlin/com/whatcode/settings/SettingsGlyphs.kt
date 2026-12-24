package com.whatcode.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/** The small pictures shown at the start of each row on the Settings screen. */
enum class SettingsGlyph { APPEARANCE, KEYS, TYPING, TABS, AUTOSAVE, BACKUP, UPDATE, ABOUT, EXPLORER, VIEW, SORT, START, TAPS, SAFETY, ROW_MENU, APK, LARGE_FILES, NAVIGATION, TEXT_TOOLS, SNIPPETS, COMPLETION, MULTI_CURSOR, TERMINAL, CODE_EDITOR, LSP, REMOTE, PROCESSES, PLUGINS, LAYOUT, RECOVERY, PREVIEW, BARS, GIT, ASSISTANT, HOSTING, DEBUGGER, ENV_CHECK, SYNC, DIAGNOSTICS, ADVANCED }

/** A rounded tile with one [SettingsGlyph] drawn in [tint] on top of it. */
class SettingsGlyphView(
    context: Context,
    private val glyph: SettingsGlyph,
    private val tint: Int,
    private val tile: Int,
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f

        paint.style = Paint.Style.FILL
        paint.color = tile
        canvas.drawRoundRect(RectF(0f, 0f, w, h), 12f * d, 12f * d, paint)

        paint.color = tint
        paint.strokeWidth = 2f * d
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        when (glyph) {
            // A speech bubble with three dots.
            SettingsGlyph.ASSISTANT -> {
                paint.style = Paint.Style.STROKE
                canvas.drawRoundRect(RectF(cx - 9f * d, cy - 8f * d, cx + 9f * d, cy + 5f * d), 4f * d, 4f * d, paint)
                canvas.drawLine(cx - 4f * d, cy + 5f * d, cx - 6f * d, cy + 9f * d, paint)
                paint.style = Paint.Style.FILL
                for (x in listOf(-4f, 0f, 4f)) canvas.drawCircle(cx + x * d, cy - 1.5f * d, 1.3f * d, paint)
            }
            // Two branches that join: a pull request.
            SettingsGlyph.HOSTING -> {
                paint.style = Paint.Style.STROKE
                canvas.drawCircle(cx - 5f * d, cy - 6f * d, 2.5f * d, paint)
                canvas.drawCircle(cx - 5f * d, cy + 6f * d, 2.5f * d, paint)
                canvas.drawCircle(cx + 5f * d, cy + 6f * d, 2.5f * d, paint)
                canvas.drawLine(cx - 5f * d, cy - 3.5f * d, cx - 5f * d, cy + 3.5f * d, paint)
                canvas.drawLine(cx + 5f * d, cy + 3.5f * d, cx + 5f * d, cy - 6f * d, paint)
                canvas.drawLine(cx + 5f * d, cy - 6f * d, cx, cy - 6f * d, paint)
            }
            // A bug: a body with three legs on each side.
            SettingsGlyph.DEBUGGER -> {
                paint.style = Paint.Style.STROKE
                canvas.drawOval(RectF(cx - 4.5f * d, cy - 6f * d, cx + 4.5f * d, cy + 8f * d), paint)
                for (y in listOf(-2f, 2f, 6f)) {
                    canvas.drawLine(cx - 4.5f * d, cy + y * d, cx - 9f * d, cy + y * d, paint)
                    canvas.drawLine(cx + 4.5f * d, cy + y * d, cx + 9f * d, cy + y * d, paint)
                }
                canvas.drawLine(cx - 2f * d, cy - 6f * d, cx - 4f * d, cy - 9f * d, paint)
                canvas.drawLine(cx + 2f * d, cy - 6f * d, cx + 4f * d, cy - 9f * d, paint)
            }
            // A circle with a tick.
            SettingsGlyph.ENV_CHECK -> {
                paint.style = Paint.Style.STROKE
                canvas.drawCircle(cx, cy, 9f * d, paint)
                canvas.drawLine(cx - 4f * d, cy, cx - 1f * d, cy + 3.5f * d, paint)
                canvas.drawLine(cx - 1f * d, cy + 3.5f * d, cx + 4.5f * d, cy - 3f * d, paint)
            }
            // Two arrows going opposite ways.
            SettingsGlyph.SYNC -> {
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - 8f * d, cy - 4f * d, cx + 8f * d, cy - 4f * d, paint)
                canvas.drawLine(cx + 4f * d, cy - 8f * d, cx + 8f * d, cy - 4f * d, paint)
                canvas.drawLine(cx - 8f * d, cy + 4f * d, cx + 8f * d, cy + 4f * d, paint)
                canvas.drawLine(cx - 4f * d, cy + 8f * d, cx - 8f * d, cy + 4f * d, paint)
            }
            // A heartbeat line.
            SettingsGlyph.DIAGNOSTICS -> {
                paint.style = Paint.Style.STROKE
                val points = listOf(-10f to 0f, -5f to 0f, -2f to -7f, 2f to 7f, 5f to 0f, 10f to 0f)
                for ((a, b) in points.zipWithNext()) {
                    canvas.drawLine(cx + a.first * d, cy + a.second * d, cx + b.first * d, cy + b.second * d, paint)
                }
            }
            // A plug: a block with two prongs on top.
            SettingsGlyph.PLUGINS -> {
                paint.style = Paint.Style.STROKE
                canvas.drawRoundRect(RectF(cx - 8f * d, cy - 3f * d, cx + 8f * d, cy + 8f * d), 2f * d, 2f * d, paint)
                canvas.drawLine(cx - 3.5f * d, cy - 3f * d, cx - 3.5f * d, cy - 8f * d, paint)
                canvas.drawLine(cx + 3.5f * d, cy - 3f * d, cx + 3.5f * d, cy - 8f * d, paint)
            }
            // Three bars of a monitor, each with its dot.
            SettingsGlyph.PROCESSES -> {
                paint.style = Paint.Style.FILL
                for ((row, length) in listOf(11f, 7f, 9f).withIndex()) {
                    val y = cy + (row - 1) * 6.5f * d
                    canvas.drawCircle(cx - 8f * d, y, 2f * d, paint)
                    canvas.drawRoundRect(RectF(cx - 3.5f * d, y - 1.5f * d, cx - 3.5f * d + length * d, y + 1.5f * d), 1.5f * d, 1.5f * d, paint)
                }
            }
            // A screen with a bar across the top and one across the bottom.
            SettingsGlyph.BARS -> {
                paint.style = Paint.Style.STROKE
                canvas.drawRoundRect(RectF(cx - 8f * d, cy - 10f * d, cx + 8f * d, cy + 10f * d), 2f * d, 2f * d, paint)
                canvas.drawLine(cx - 8f * d, cy - 5f * d, cx + 8f * d, cy - 5f * d, paint)
                canvas.drawLine(cx - 8f * d, cy + 5f * d, cx + 8f * d, cy + 5f * d, paint)
            }
            // A branch: a line with two commits, and a third one joining from the side.
            SettingsGlyph.GIT -> {
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - 4f * d, cy - 5f * d, cx - 4f * d, cy + 5f * d, paint)
                canvas.drawLine(cx + 5f * d, cy - 2f * d, cx - 4f * d, cy + 4f * d, paint)
                canvas.drawCircle(cx - 4f * d, cy - 7.5f * d, 2.5f * d, paint)
                canvas.drawCircle(cx - 4f * d, cy + 7.5f * d, 2.5f * d, paint)
                canvas.drawCircle(cx + 5f * d, cy - 4.5f * d, 2.5f * d, paint)
            }
            SettingsGlyph.APPEARANCE -> {
                val r = 8f * d
                paint.style = Paint.Style.STROKE
                canvas.drawCircle(cx, cy, r, paint)
                paint.style = Paint.Style.FILL
                canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 90f, 180f, true, paint)
            }
            SettingsGlyph.KEYS -> {
                paint.style = Paint.Style.FILL
                for (row in 0..1) {
                    for (col in 0..2) {
                        val x = cx + (col - 1) * 6.5f * d
                        val y = cy + (row - 0.5f) * 7f * d
                        canvas.drawRoundRect(RectF(x - 2.6f * d, y - 2.6f * d, x + 2.6f * d, y + 2.6f * d), d, d, paint)
                    }
                }
            }
            SettingsGlyph.TYPING -> {
                paint.style = Paint.Style.FILL
                paint.textSize = 17f * d
                paint.textAlign = Paint.Align.CENTER
                paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                canvas.drawText("{}", cx, cy + 5.5f * d, paint)
                paint.textAlign = Paint.Align.LEFT
                paint.typeface = Typeface.DEFAULT
            }
            SettingsGlyph.LAYOUT -> {
                // A window with a sidebar.
                paint.style = Paint.Style.STROKE
                canvas.drawRoundRect(RectF(cx - 9f * d, cy - 8f * d, cx + 9f * d, cy + 8f * d), 3f * d, 3f * d, paint)
                canvas.drawLine(cx - 3f * d, cy - 8f * d, cx - 3f * d, cy + 8f * d, paint)
            }
            SettingsGlyph.RECOVERY -> {
                // A clock.
                paint.style = Paint.Style.STROKE
                canvas.drawCircle(cx, cy, 9f * d, paint)
                canvas.drawLine(cx, cy, cx, cy - 5f * d, paint)
                canvas.drawLine(cx, cy, cx + 4f * d, cy + 2f * d, paint)
            }
            SettingsGlyph.PREVIEW -> {
                // An eye.
                paint.style = Paint.Style.STROKE
                canvas.drawOval(RectF(cx - 10f * d, cy - 6f * d, cx + 10f * d, cy + 6f * d), paint)
                canvas.drawCircle(cx, cy, 3f * d, paint)
            }
            SettingsGlyph.TABS -> {
                paint.style = Paint.Style.STROKE
                canvas.drawRoundRect(RectF(cx - 9f * d, cy - 4f * d, cx + 9f * d, cy + 8f * d), 3f * d, 3f * d, paint)
                paint.style = Paint.Style.FILL
                canvas.drawRoundRect(RectF(cx - 9f * d, cy - 8.5f * d, cx - 0.5f * d, cy - 2f * d), 2f * d, 2f * d, paint)
            }
            SettingsGlyph.AUTOSAVE -> {
                paint.style = Paint.Style.STROKE
                canvas.drawRoundRect(RectF(cx - 8f * d, cy - 8f * d, cx + 8f * d, cy + 8f * d), 3f * d, 3f * d, paint)
                paint.style = Paint.Style.FILL
                canvas.drawRect(RectF(cx - 4f * d, cy - 8f * d, cx + 3f * d, cy - 3f * d), paint)
                canvas.drawRoundRect(RectF(cx - 4.5f * d, cy + 1f * d, cx + 4.5f * d, cy + 8f * d), d, d, paint)
            }
            SettingsGlyph.TERMINAL -> {
                // A window with a prompt and a line for the cursor.
                paint.style = Paint.Style.STROKE
                canvas.drawRoundRect(RectF(cx - 8.5f * d, cy - 7f * d, cx + 8.5f * d, cy + 7f * d), 2 * d, 2 * d, paint)
                canvas.drawLine(cx - 5f * d, cy - 3f * d, cx - 2f * d, cy, paint)
                canvas.drawLine(cx - 2f * d, cy, cx - 5f * d, cy + 3f * d, paint)
                canvas.drawLine(cx + d, cy + 3f * d, cx + 5f * d, cy + 3f * d, paint)
            }
            SettingsGlyph.CODE_EDITOR -> {
                // Two angle brackets with a slash between them.
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - 4f * d, cy - 5f * d, cx - 9f * d, cy, paint)
                canvas.drawLine(cx - 9f * d, cy, cx - 4f * d, cy + 5f * d, paint)
                canvas.drawLine(cx + 4f * d, cy - 5f * d, cx + 9f * d, cy, paint)
                canvas.drawLine(cx + 9f * d, cy, cx + 4f * d, cy + 5f * d, paint)
                canvas.drawLine(cx + 1.5f * d, cy - 6f * d, cx - 1.5f * d, cy + 6f * d, paint)
            }
            SettingsGlyph.LSP -> {
                // Two nodes joined by a line: the editor and a server.
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - 4f * d, cy, cx + 4f * d, cy, paint)
                canvas.drawCircle(cx - 7f * d, cy, 3f * d, paint)
                canvas.drawCircle(cx + 7f * d, cy, 3f * d, paint)
                canvas.drawLine(cx, cy - 6f * d, cx, cy + 6f * d, paint)
            }
            SettingsGlyph.REMOTE -> {
                // Two stacked boxes with a light on each: a server.
                paint.style = Paint.Style.STROKE
                canvas.drawRoundRect(RectF(cx - 8f * d, cy - 8f * d, cx + 8f * d, cy - 1f * d), 2f * d, 2f * d, paint)
                canvas.drawRoundRect(RectF(cx - 8f * d, cy + 1f * d, cx + 8f * d, cy + 8f * d), 2f * d, 2f * d, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx - 4.5f * d, cy - 4.5f * d, 1.2f * d, paint)
                canvas.drawCircle(cx - 4.5f * d, cy + 4.5f * d, 1.2f * d, paint)
            }
            SettingsGlyph.BACKUP -> {
                // Two arrows going opposite ways: one out, one in.
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - 4.5f * d, cy - 7f * d, cx - 4.5f * d, cy + 7f * d, paint)
                canvas.drawLine(cx - 8.5f * d, cy + 3f * d, cx - 4.5f * d, cy + 7f * d, paint)
                canvas.drawLine(cx - 0.5f * d, cy + 3f * d, cx - 4.5f * d, cy + 7f * d, paint)
                canvas.drawLine(cx + 4.5f * d, cy + 7f * d, cx + 4.5f * d, cy - 7f * d, paint)
                canvas.drawLine(cx + 0.5f * d, cy - 3f * d, cx + 4.5f * d, cy - 7f * d, paint)
                canvas.drawLine(cx + 8.5f * d, cy - 3f * d, cx + 4.5f * d, cy - 7f * d, paint)
            }
            SettingsGlyph.UPDATE -> {
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx, cy - 7f * d, cx, cy + 3f * d, paint)
                canvas.drawLine(cx - 5f * d, cy - 2f * d, cx, cy + 3f * d, paint)
                canvas.drawLine(cx + 5f * d, cy - 2f * d, cx, cy + 3f * d, paint)
                canvas.drawLine(cx - 7f * d, cy + 8f * d, cx + 7f * d, cy + 8f * d, paint)
            }
            SettingsGlyph.ABOUT -> {
                paint.style = Paint.Style.STROKE
                canvas.drawCircle(cx, cy, 8.5f * d, paint)
                canvas.drawLine(cx, cy - 0.5f * d, cx, cy + 4.5f * d, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy - 4f * d, 1.4f * d, paint)
            }
            SettingsGlyph.EXPLORER -> {
                // A folder: a tab on the top left, then the body.
                paint.style = Paint.Style.STROKE
                val path = android.graphics.Path().apply {
                    moveTo(cx - 9f * d, cy + 7f * d)
                    lineTo(cx - 9f * d, cy - 7f * d)
                    lineTo(cx - 2.5f * d, cy - 7f * d)
                    lineTo(cx, cy - 4f * d)
                    lineTo(cx + 9f * d, cy - 4f * d)
                    lineTo(cx + 9f * d, cy + 7f * d)
                    close()
                }
                canvas.drawPath(path, paint)
            }
            SettingsGlyph.VIEW -> {
                // Four tiles.
                paint.style = Paint.Style.STROKE
                for (x in listOf(-1, 1)) for (y in listOf(-1, 1)) {
                    val l = cx + x * 4.5f * d
                    val t = cy + y * 4.5f * d
                    canvas.drawRoundRect(RectF(l - 3.5f * d, t - 3.5f * d, l + 3.5f * d, t + 3.5f * d), d, d, paint)
                }
            }
            SettingsGlyph.SORT -> {
                // Three lines, longest first, and an arrow going down.
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - 9f * d, cy - 6f * d, cx + 1f * d, cy - 6f * d, paint)
                canvas.drawLine(cx - 9f * d, cy, cx - 2f * d, cy, paint)
                canvas.drawLine(cx - 9f * d, cy + 6f * d, cx - 5f * d, cy + 6f * d, paint)
                canvas.drawLine(cx + 6f * d, cy - 7f * d, cx + 6f * d, cy + 7f * d, paint)
                canvas.drawLine(cx + 3f * d, cy + 4f * d, cx + 6f * d, cy + 7f * d, paint)
                canvas.drawLine(cx + 9f * d, cy + 4f * d, cx + 6f * d, cy + 7f * d, paint)
            }
            SettingsGlyph.START -> {
                // A house.
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - 9f * d, cy - 1f * d, cx, cy - 8.5f * d, paint)
                canvas.drawLine(cx + 9f * d, cy - 1f * d, cx, cy - 8.5f * d, paint)
                canvas.drawRect(RectF(cx - 6f * d, cy - 2f * d, cx + 6f * d, cy + 8f * d), paint)
                canvas.drawRect(RectF(cx - 2f * d, cy + 3f * d, cx + 2f * d, cy + 8f * d), paint)
            }
            SettingsGlyph.TAPS -> {
                // A dot with two rings round it: a tap.
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, cy, 2.5f * d, paint)
                paint.style = Paint.Style.STROKE
                canvas.drawCircle(cx, cy, 5.5f * d, paint)
                paint.alpha = 120
                canvas.drawCircle(cx, cy, 9f * d, paint)
                paint.alpha = 255
            }
            SettingsGlyph.SAFETY -> {
                // A shield.
                paint.style = Paint.Style.STROKE
                val path = android.graphics.Path().apply {
                    moveTo(cx, cy - 9f * d)
                    lineTo(cx + 8f * d, cy - 6f * d)
                    lineTo(cx + 8f * d, cy + 1f * d)
                    cubicTo(cx + 8f * d, cy + 6f * d, cx + 4f * d, cy + 8.5f * d, cx, cy + 10f * d)
                    cubicTo(cx - 4f * d, cy + 8.5f * d, cx - 8f * d, cy + 6f * d, cx - 8f * d, cy + 1f * d)
                    lineTo(cx - 8f * d, cy - 6f * d)
                    close()
                }
                canvas.drawPath(path, paint)
            }
            SettingsGlyph.ROW_MENU -> {
                // Three dots one above the other, each with a short line: a menu.
                paint.style = Paint.Style.FILL
                for (y in listOf(-6f, 0f, 6f)) {
                    canvas.drawCircle(cx - 7f * d, cy + y * d, 1.5f * d, paint)
                }
                paint.style = Paint.Style.STROKE
                for (y in listOf(-6f, 0f, 6f)) {
                    canvas.drawLine(cx - 2.5f * d, cy + y * d, cx + 8f * d, cy + y * d, paint)
                }
            }
            SettingsGlyph.APK -> {
                // A package box with a top flap.
                paint.style = Paint.Style.STROKE
                canvas.drawRoundRect(RectF(cx - 8f * d, cy - 6.5f * d, cx + 8f * d, cy + 8.5f * d), 2f * d, 2f * d, paint)
                canvas.drawLine(cx - 8f * d, cy - 1.5f * d, cx + 8f * d, cy - 1.5f * d, paint)
                canvas.drawLine(cx, cy - 6.5f * d, cx, cy - 1.5f * d, paint)
            }
            SettingsGlyph.NAVIGATION -> {
                // A list with a mark at its second line, as the outline has one at the place you are.
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - 2f * d, cy - 7f * d, cx + 9f * d, cy - 7f * d, paint)
                canvas.drawLine(cx - 2f * d, cy, cx + 9f * d, cy, paint)
                canvas.drawLine(cx - 2f * d, cy + 7f * d, cx + 9f * d, cy + 7f * d, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx - 8f * d, cy, 2.2f * d, paint)
            }
            SettingsGlyph.TEXT_TOOLS -> {
                // Lines that grow longer, with an arrow down beside them, as in a sorted list.
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - 9f * d, cy - 7f * d, cx - 5f * d, cy - 7f * d, paint)
                canvas.drawLine(cx - 9f * d, cy, cx - 2f * d, cy, paint)
                canvas.drawLine(cx - 9f * d, cy + 7f * d, cx + d, cy + 7f * d, paint)
                canvas.drawLine(cx + 7f * d, cy - 8f * d, cx + 7f * d, cy + 8f * d, paint)
                canvas.drawLine(cx + 7f * d, cy + 8f * d, cx + 4f * d, cy + 5f * d, paint)
                canvas.drawLine(cx + 7f * d, cy + 8f * d, cx + 10f * d, cy + 5f * d, paint)
            }
            SettingsGlyph.SNIPPETS -> {
                // A box of the kind a tab stop selects, with the cursor in it.
                paint.style = Paint.Style.STROKE
                canvas.drawRoundRect(RectF(cx - 10f * d, cy - 7f * d, cx + 10f * d, cy + 7f * d), 2f * d, 2f * d, paint)
                canvas.drawLine(cx - 3f * d, cy - 3.5f * d, cx - 3f * d, cy + 3.5f * d, paint)
                canvas.drawLine(cx + 1f * d, cy + 3.5f * d, cx + 6f * d, cy + 3.5f * d, paint)
            }
            SettingsGlyph.COMPLETION -> {
                // A word being typed, with the list of suggestions under it.
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - 9f * d, cy - 5f * d, cx + 1f * d, cy - 5f * d, paint)
                canvas.drawRoundRect(RectF(cx - 9f * d, cy - 1f * d, cx + 9f * d, cy + 9f * d), 2f * d, 2f * d, paint)
                canvas.drawLine(cx - 6f * d, cy + 2.5f * d, cx + 3f * d, cy + 2.5f * d, paint)
                canvas.drawLine(cx - 6f * d, cy + 6f * d, cx + 6f * d, cy + 6f * d, paint)
            }
            SettingsGlyph.MULTI_CURSOR -> {
                // Three lines of text, each with a cursor bar at its end.
                paint.style = Paint.Style.STROKE
                for (i in -1..1) {
                    val y = cy + i * 6f * d
                    canvas.drawLine(cx - 9f * d, y, cx + 3f * d, y, paint)
                    canvas.drawLine(cx + 6f * d, y - 2.5f * d, cx + 6f * d, y + 2.5f * d, paint)
                }
            }
            SettingsGlyph.ADVANCED -> {
                // Three sliders, each with its knob at a different place.
                paint.style = Paint.Style.STROKE
                for ((row, knob) in listOf(-6f to 3f, 0f to -4f, 6f to 1f)) {
                    canvas.drawLine(cx - 9f * d, cy + row * d, cx + 9f * d, cy + row * d, paint)
                    canvas.drawCircle(cx + knob * d, cy + row * d, 2.2f * d, paint)
                }
            }
            SettingsGlyph.LARGE_FILES -> {
                // One long line with an arrowhead at each end, between two short lines.
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - 9f * d, cy, cx + 9f * d, cy, paint)
                canvas.drawLine(cx - 9f * d, cy, cx - 6f * d, cy - 3f * d, paint)
                canvas.drawLine(cx - 9f * d, cy, cx - 6f * d, cy + 3f * d, paint)
                canvas.drawLine(cx + 9f * d, cy, cx + 6f * d, cy - 3f * d, paint)
                canvas.drawLine(cx + 9f * d, cy, cx + 6f * d, cy + 3f * d, paint)
                canvas.drawLine(cx - 9f * d, cy - 7f * d, cx - 2f * d, cy - 7f * d, paint)
                canvas.drawLine(cx - 9f * d, cy + 7f * d, cx - 4f * d, cy + 7f * d, paint)
            }
        }
    }
}
