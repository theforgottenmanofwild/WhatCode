package com.whatcode.explorer

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.LinearLayout

/** A row of the list which can draw a thin line under itself, starting where [dividerFrom] starts. */
internal class TreeRow(context: Context, lineColor: Int) : LinearLayout(context) {
    private val line = Paint().apply { color = lineColor }
    private val thickness = context.resources.displayMetrics.density.coerceAtLeast(1f)

    var dividerFrom: View? = null
        set(value) {
            field = value
            invalidate()
        }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val from = dividerFrom ?: return
        canvas.drawRect(from.left.toFloat(), height - thickness, width.toFloat(), height.toFloat(), line)
    }
}

/** The round button that opens a folder in place: it points right when shut and down when open. */
internal class ChevronDrawable(private val open: Boolean, color: Int, backColor: Int, private val sizePx: Int) : Drawable() {
    private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = backColor
        alpha = 110
    }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = sizePx / 11f
        strokeCap = Paint.Cap.ROUND
    }

    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx

    override fun draw(canvas: Canvas) {
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        val u = sizePx / 12f
        canvas.drawCircle(x, y, sizePx / 2f, back)
        canvas.save()
        if (open) canvas.rotate(90f, x, y)
        canvas.drawLine(x - u, y - 2 * u, x + u, y, stroke)
        canvas.drawLine(x + u, y, x - u, y + 2 * u, stroke)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        stroke.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        stroke.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
