package com.whatcode.explorer

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import com.whatcode.ui.AppTheme
import com.whatcode.ui.IconPack
import com.whatcode.ui.toPath
import kotlin.math.min

/**
 * ZArchiver's folder in the theme's accent, with a mark for the well-known folders of a phone, or an arrow for the way up.
 * [name] is the folder's name, and null is the way up.
 */
internal class FolderIcon(
    private val name: String?,
    private val sizePx: Int,
    private val palette: AppTheme.Palette,
    private val rounded: Boolean = false,
) : Drawable() {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.onAccent
        strokeWidth = 1.5f
        strokeCap = Paint.Cap.ROUND
    }

    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx

    override fun draw(canvas: Canvas) {
        val s = min(bounds.width(), bounds.height()) / 24f
        canvas.save()
        canvas.translate(bounds.left + (bounds.width() - 24 * s) / 2f, bounds.top + (bounds.height() - 24 * s) / 2f)
        canvas.scale(s, s)
        val replaced = IconPack.find(if (name == null) "folder_up" else "folder_" + name.lowercase(), "folder")
        if (replaced != null) {
            fill.color = palette.accent
            fill.style = if (replaced.stroke) Paint.Style.STROKE else Paint.Style.FILL
            fill.strokeWidth = 1.7f
            canvas.drawPath(replaced.toPath(), fill)
            canvas.restore()
            return
        }
        if (rounded) {
            // The tree style's folder: a tab, a sheet of paper showing, and a softly cornered front.
            fill.color = darker(palette.accent)
            canvas.drawRoundRect(1f, 3f, 11f, 10f, 2f, 2f, fill)
            canvas.drawRoundRect(1f, 5f, 23f, 14f, 2f, 2f, fill)
            canvas.drawRoundRect(2.5f, 6.5f, 21.5f, 12f, 1f, 1f, mark)
            fill.color = palette.accent
            canvas.drawRoundRect(1f, 8f, 23f, 21f, 2f, 2f, fill)
            if (name == null) arrowUp(canvas) else mark(canvas, name.lowercase())
            canvas.restore()
            return
        }
        fill.color = darker(palette.accent)
        canvas.drawRoundRect(1f, 3f, 12f, 12f, 1f, 1f, fill)
        canvas.drawRoundRect(1f, 5f, 23f, 21f, 1f, 1f, fill)
        fill.color = palette.accent
        canvas.drawRoundRect(1f, 8f, 23f, 21f, 1f, 1f, fill)
        canvas.drawRect(2.5f, 6f, 11f, 7.5f, mark)
        if (name == null) arrowUp(canvas) else mark(canvas, name.lowercase())
        canvas.restore()
    }

    private fun darker(color: Int): Int =
        Color.rgb(Color.red(color) * 4 / 5, Color.green(color) * 4 / 5, Color.blue(color) * 4 / 5)

    private fun arrowUp(canvas: Canvas) {
        fill.color = palette.onAccent
        val arrow = Path().apply {
            moveTo(15f, 7f)
            lineTo(21f, 13f)
            lineTo(17f, 13f)
            lineTo(17f, 19f)
            lineTo(13f, 19f)
            lineTo(13f, 13f)
            lineTo(9f, 13f)
            close()
        }
        canvas.drawPath(arrow, fill)
    }

    private fun mark(canvas: Canvas, folder: String) {
        fill.color = palette.accent
        when (folder) {
            "download", "downloads" -> {
                canvas.drawRect(15.5f, 11f, 17.5f, 15f, mark)
                canvas.drawPath(Path().apply { moveTo(13.5f, 14.5f); lineTo(19.5f, 14.5f); lineTo(16.5f, 17.5f); close() }, mark)
                canvas.drawRect(13.5f, 18f, 19.5f, 19f, mark)
            }
            "music" -> {
                canvas.drawCircle(15f, 17.5f, 2f, mark)
                canvas.drawLine(17f, 17.5f, 17f, 11f, mark)
                canvas.drawLine(17f, 11f, 20f, 12f, mark)
            }
            "dcim", "pictures" -> {
                canvas.drawRoundRect(12.5f, 12f, 20.5f, 18.5f, 1f, 1f, mark)
                canvas.drawCircle(16.5f, 15.2f, 2f, fill)
            }
            "documents" -> {
                canvas.drawRoundRect(12.5f, 13f, 20.5f, 19f, 1f, 1f, mark)
                canvas.drawRect(14.5f, 11.5f, 18.5f, 12.5f, mark)
            }
            "movies" -> {
                canvas.drawRect(12.5f, 13f, 20.5f, 19f, mark)
                for (x in 0..2) canvas.drawLine(13.5f + x * 3f, 11.5f, 14.5f + x * 3f, 12.5f, mark)
            }
            "android" -> {
                canvas.drawArc(13f, 11.5f, 20f, 18.5f, 180f, 180f, true, mark)
                canvas.drawRect(13f, 15.5f, 20f, 19f, mark)
            }
            "alarms" -> {
                canvas.drawCircle(16.5f, 15.5f, 4f, mark)
                canvas.drawRect(16f, 13f, 17f, 16f, fill)
            }
            "notifications" -> {
                canvas.drawArc(13.5f, 11.5f, 19.5f, 19.5f, 180f, 180f, true, mark)
                canvas.drawRect(12.5f, 15.5f, 20.5f, 17f, mark)
                canvas.drawCircle(16.5f, 18.5f, 1f, mark)
            }
            "books" -> {
                canvas.drawRoundRect(13.5f, 11.5f, 19.5f, 19f, 1f, 1f, mark)
                canvas.drawRect(16.5f, 11.5f, 18.5f, 15f, fill)
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        mark.alpha = alpha
    }

    /** The icon keeps its own colours. */
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
